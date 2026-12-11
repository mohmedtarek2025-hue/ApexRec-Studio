package com.apexrec.studio.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.MediaStore
import android.view.Surface
import androidx.core.content.ContextCompat
import com.apexrec.studio.data.ApexSettings
import com.apexrec.studio.data.AudioMode
import com.apexrec.studio.data.ResolutionOption
import com.apexrec.studio.data.VideoCodecOption
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

object AudioRoutingHelper {
    fun isHeadsetConnected(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { dev ->
            when (dev.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                else -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    } else {
                        false
                    }
                }
            }
        }
    }
}

class ProCaptureEngine(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val settings: ApexSettings,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val screenDensity: Int,
    private val maxDisplayRefreshRate: Int,
    private val onError: (String) -> Unit
) {
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var inputSurface: Surface? = null
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null

    private var internalAudioRecord: AudioRecord? = null
    private var micAudioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    // Actual initialized audio hardware format (handles Mono Mic -> Stereo Mix fallback cleanly!)
    private var outputSampleRate = 48000
    private var outputChannelCount = 2
    private var internalChannels = 2
    private var micChannels = 1

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val muxerStarted = AtomicBoolean(false)
    private val muxerLock = Any()

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectAudio = false
    private var usingHeadsetAtStart = false

    private val totalBytesWritten = AtomicLong(0L)
    private var pauseStartUs = 0L
    private var totalPausedUs = 0L
    private var firstVideoPtsUs = -1L

    private var videoThread: Thread? = null
    private var internalReaderThread: Thread? = null
    private var micReaderThread: Thread? = null
    private var audioMixThread: Thread? = null
    private var audioDrainThread: Thread? = null

    // Independent non-blocking queues so neither internal silence nor mic stall ever breaks audio!
    private val internalQueue = ArrayBlockingQueue<ShortArray>(6)
    private val micQueue = ArrayBlockingQueue<ShortArray>(6)

    var activeWidth: Int = 1080
        private set
    var activeHeight: Int = 1920
        private set
    var activeFps: Int = 60
        private set
    var activeAudioLabel: String = "صامت"
        private set

    fun getBytesWritten(): Long = totalBytesWritten.get()

    fun start(): Boolean {
        return try {
            val (w, h) = computeTargetDimensions()
            activeWidth = w
            activeHeight = h

            val hasAudioPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            expectAudio = settings.audioMode != AudioMode.MUTE && hasAudioPerm
            usingHeadsetAtStart = AudioRoutingHelper.isHeadsetConnected(context)

            // 1. Create MediaStore output file
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val tag = if (settings.overdriveMode) "OVERDRIVE" else "${min(activeWidth, activeHeight)}p"
            val fileName = "APEX_${tag}_$timestamp.mp4"

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ApexRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("فشل إنشاء ملف الفيديو في MediaStore")
            outputUri = uri

            val pfd = context.contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("تعذر فتح ملف الفيديو للكتابة")
            outputPfd = pfd
            muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            // 2. Configure Video MediaCodec with Smart Refresh-Rate & Hardware Fallback
            configureVideoEncoderWithFallback(w, h)

            // 3. Configure Bulletproof Multi-Fallback Audio Pipeline
            if (expectAudio) {
                val audioOk = configureAudioPipeline()
                if (!audioOk) {
                    expectAudio = false
                    activeAudioLabel = "صامت (تعذر تهيئة الصوت)"
                }
            } else {
                activeAudioLabel = "صامت"
            }

            // 4. Create VirtualDisplay bound to encoder Surface
            virtualDisplay = mediaProjection.createVirtualDisplay(
                "ApexRecDisplay",
                activeWidth,
                activeHeight,
                screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                inputSurface,
                null,
                null
            )

            running.set(true)
            paused.set(false)

            // 5. Launch Background Worker Threads (Normal/Audio priorities — NEVER choke system UI)
            videoThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                drainVideoLoop()
            }, "ApexVideoDrain").apply { start() }

            if (expectAudio) {
                if (internalAudioRecord != null) {
                    internalReaderThread = Thread({
                        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                        readAudioSourceLoop(internalAudioRecord, internalChannels, internalQueue)
                    }, "ApexIntAudioRead").apply { start() }
                }
                if (micAudioRecord != null) {
                    micReaderThread = Thread({
                        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                        readAudioSourceLoop(micAudioRecord, micChannels, micQueue)
                    }, "ApexMicAudioRead").apply { start() }
                }
                audioMixThread = Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                    pacedAudioMixLoop()
                }, "ApexAudioMix").apply { start() }
                audioDrainThread = Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    drainAudioLoop()
                }, "ApexAudioDrain").apply { start() }
            }
            true
        } catch (e: Exception) {
            onError("خطأ في محرك التسجيل: ${e.message}")
            stop()
            false
        }
    }

    private fun computeTargetDimensions(): Pair<Int, Int> {
        val res = settings.effectiveResolution()
        val isPortrait = screenHeight >= screenWidth
        val shortSide = min(screenWidth, screenHeight)
        val longSide = max(screenWidth, screenHeight)

        val targetShort = when (res) {
            ResolutionOption.NATIVE -> shortSide
            ResolutionOption.FHD_1080 -> min(1080, shortSide)
            ResolutionOption.HD_720 -> min(720, shortSide)
        }

        val scale = targetShort.toFloat() / shortSide.toFloat()
        var outShort = targetShort
        var outLong = (longSide * scale).roundToInt()

        // Align to multiples of 16 for universal MediaCodec compatibility
        outShort = (outShort / 16) * 16
        outLong = (outLong / 16) * 16
        outShort = max(320, outShort)
        outLong = max(320, outLong)

        return if (isPortrait) Pair(outShort, outLong) else Pair(outLong, outShort)
    }

    private fun configureVideoEncoderWithFallback(width: Int, height: Int) {
        val displayCap = maxDisplayRefreshRate.coerceIn(60, 120)
        // Respect device display refresh cap unless Overdrive explicitly requests higher
        val targetFps = if (settings.overdriveMode) {
            min(settings.effectiveFps(), displayCap)
        } else {
            min(settings.effectiveFps(), displayCap)
        }
        val requestedMime = settings.codec.mimeType
        val requestedBitrate = settings.effectiveBitrateMbps() * 1_000_000

        // Attempt 1: Requested Codec + FPS + Bitrate
        try {
            setupVideoCodec(requestedMime, width, height, targetFps, requestedBitrate)
            activeFps = targetFps
            return
        } catch (_: Exception) {
            releaseVideoCodecOnly()
        }

        // Attempt 2: Universal Safe H.264 + <=60 FPS + <=14 Mbps
        val safeFps = min(60, targetFps)
        val safeBitrate = min(14_000_000, requestedBitrate)
        setupVideoCodec(VideoCodecOption.H264.mimeType, width, height, safeFps, safeBitrate)
        activeFps = safeFps
    }

    private fun setupVideoCodec(
        mime: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int
    ) {
        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            // Crucial: Forces frame emission on static screens so Muxer starts immediately & A/V stays synced!
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            // VBR reduces CPU/GPU/storage load during low-motion frames!
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        videoEncoder = codec
    }

    private fun releaseVideoCodecOnly() {
        runCatching { inputSurface?.release() }
        inputSurface = null
        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null
    }

    @SuppressLint("MissingPermission")
    private fun createInternalRecord(sampleRate: Int, wantStereo: Boolean): Pair<AudioRecord?, Int> {
        val candidates = if (wantStereo) listOf(2, 1) else listOf(1)
        for (ch in candidates) {
            val mask = if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) continue
            val bufSize = max(minBuf * 2, 8192)
            val rec = runCatching {
                val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(mask)
                    .build()
                AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufSize)
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .build()
            }.getOrNull()

            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return Pair(rec, ch)
            } else {
                runCatching { rec?.release() }
            }
        }
        return Pair(null, 1)
    }

    @SuppressLint("MissingPermission")
    private fun createMicRecord(sampleRate: Int, wantStereo: Boolean, useAecSource: Boolean): Pair<AudioRecord?, Int> {
        val sources = if (useAecSource) {
            listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)
        } else {
            listOf(MediaRecorder.AudioSource.MIC)
        }
        // Most Android phones only support MONO on VOICE_COMMUNICATION or budget MIC HALs — try stereo then mono fallback!
        val channelsOrder = if (wantStereo && !useAecSource) listOf(2, 1) else listOf(1)

        for (src in sources) {
            for (ch in channelsOrder) {
                val mask = if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
                val minBuf = AudioRecord.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
                if (minBuf <= 0) continue
                val bufSize = max(minBuf * 2, 8192)
                val rec = runCatching {
                    val fmt = AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(mask)
                        .build()
                    AudioRecord.Builder()
                        .setAudioSource(src)
                        .setAudioFormat(fmt)
                        .setBufferSizeInBytes(bufSize)
                        .build()
                }.getOrNull()

                if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                    return Pair(rec, ch)
                } else {
                    runCatching { rec?.release() }
                }
            }
        }
        return Pair(null, 1)
    }

    @SuppressLint("MissingPermission")
    private fun configureAudioPipeline(): Boolean {
        val sampleRates = listOf(48000, 44100)
        val wantStereo = settings.stereoAudio

        for (sr in sampleRates) {
            try {
                var intRec: AudioRecord? = null
                var intCh = 1
                var mRec: AudioRecord? = null
                var mCh = 1

                if (settings.audioMode == AudioMode.INTERNAL || settings.audioMode == AudioMode.BOTH) {
                    val (r, c) = createInternalRecord(sr, wantStereo)
                    intRec = r
                    intCh = c
                }

                if (settings.audioMode == AudioMode.MIC || settings.audioMode == AudioMode.BOTH) {
                    val useAec = settings.audioMode == AudioMode.BOTH &&
                        settings.echoCancellation &&
                        !usingHeadsetAtStart
                    val (r, c) = createMicRecord(sr, wantStereo, useAec)
                    mRec = r
                    mCh = c

                    mRec?.audioSessionId?.let { sessionId ->
                        if (useAec && AcousticEchoCanceler.isAvailable()) {
                            runCatching {
                                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                            }
                        }
                        if (settings.noiseReduction && NoiseSuppressor.isAvailable()) {
                            runCatching {
                                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                            }
                        }
                    }
                }

                // Ensure at least one requested audio record actually initialized!
                if (intRec == null && mRec == null) {
                    continue
                }

                outputSampleRate = sr
                outputChannelCount = if (wantStereo && (intCh == 2 || mCh == 2)) 2 else 1
                internalChannels = intCh
                micChannels = mCh
                internalAudioRecord = intRec
                micAudioRecord = mRec

                val audioBitrate = if (settings.overdriveMode) 256_000 else 192_000
                val audioFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    outputSampleRate,
                    outputChannelCount
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, audioBitrate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }

                val aEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                aEncoder.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                aEncoder.start()
                audioEncoder = aEncoder

                internalAudioRecord?.startRecording()
                micAudioRecord?.startRecording()

                activeAudioLabel = when {
                    intRec != null && mRec != null -> "داخلي + مايك"
                    intRec != null -> "الصوت الداخلي"
                    else -> "الميكروفون"
                }
                return true
            } catch (_: Exception) {
                releaseAudioOnly()
            }
        }
        return false
    }

    private fun stopAudioRecordsNow() {
        runCatching { internalAudioRecord?.stop() }
        runCatching { micAudioRecord?.stop() }
    }

    private fun releaseAudioOnly() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { internalAudioRecord?.stop() }
        runCatching { internalAudioRecord?.release() }
        internalAudioRecord = null
        runCatching { micAudioRecord?.stop() }
        runCatching { micAudioRecord?.release() }
        micAudioRecord = null
        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null
        internalQueue.clear()
        micQueue.clear()
    }

    fun setPaused(shouldPause: Boolean) {
        if (!running.get()) return
        if (shouldPause && !paused.get()) {
            paused.set(true)
            pauseStartUs = System.nanoTime() / 1000L
        } else if (!shouldPause && paused.get()) {
            val delta = (System.nanoTime() / 1000L) - pauseStartUs
            if (delta > 0) totalPausedUs += delta
            paused.set(false)
        }
    }

    private fun tryStartMuxer() {
        synchronized(muxerLock) {
            if (muxerStarted.get()) return
            val videoReady = videoTrackIndex >= 0
            val audioReady = !expectAudio || audioTrackIndex >= 0
            if (videoReady && audioReady) {
                muxer?.start()
                muxerStarted.set(true)
            }
        }
    }

    private fun drainVideoLoop() {
        val encoder = videoEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (true) {
            val outIndex = try {
                encoder.dequeueOutputBuffer(bufferInfo, 10_000)
            } catch (_: Exception) {
                break
            }

            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = muxer?.addTrack(encoder.outputFormat) ?: -1
                            tryStartMuxer()
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex)
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (encodedData != null) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted.get() && !paused.get()) {
                            if (firstVideoPtsUs < 0) {
                                firstVideoPtsUs = bufferInfo.presentationTimeUs
                            }
                            val adjustedPts = (bufferInfo.presentationTimeUs - firstVideoPtsUs - totalPausedUs).coerceAtLeast(0L)
                            bufferInfo.presentationTimeUs = adjustedPts
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            synchronized(muxerLock) {
                                runCatching {
                                    muxer?.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                                }
                            }
                            totalBytesWritten.addAndGet(bufferInfo.size.toLong())
                        }
                    }
                    runCatching { encoder.releaseOutputBuffer(outIndex, false) }
                    if (isEos) break
                }
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!running.get()) break
                }
            }
        }
    }

    // Reads audio hardware continuously and converts to outputChannelCount (Mono -> Stereo upmix if needed)
    private fun readAudioSourceLoop(
        record: AudioRecord?,
        srcChannels: Int,
        queue: ArrayBlockingQueue<ShortArray>
    ) {
        if (record == null) return
        val framesPerChunk = 1024
        val rawSamples = framesPerChunk * srcChannels
        val rawBuf = ShortArray(rawSamples)

        while (running.get()) {
            val read = try {
                record.read(rawBuf, 0, rawSamples)
            } catch (_: Exception) {
                break
            }
            if (read <= 0) {
                if (!running.get()) break
                runCatching { Thread.sleep(5) }
                continue
            }

            // Convert into exact outputChannelCount array of size framesPerChunk * outputChannelCount
            val outArr = ShortArray(framesPerChunk * outputChannelCount)
            val framesRead = min(read / srcChannels, framesPerChunk)
            if (srcChannels == outputChannelCount) {
                System.arraycopy(rawBuf, 0, outArr, 0, framesRead * outputChannelCount)
            } else if (srcChannels == 1 && outputChannelCount == 2) {
                // Clean Mono -> Stereo upmix
                for (f in 0 until framesRead) {
                    val s = rawBuf[f]
                    outArr[f * 2] = s
                    outArr[f * 2 + 1] = s
                }
            } else if (srcChannels == 2 && outputChannelCount == 1) {
                // Clean Stereo -> Mono downmix
                for (f in 0 until framesRead) {
                    outArr[f] = ((rawBuf[f * 2].toInt() + rawBuf[f * 2 + 1].toInt()) / 2).toShort()
                }
            }

            if (!queue.offer(outArr)) {
                queue.poll()
                queue.offer(outArr)
            }
        }
    }

    private fun computeRms(samples: ShortArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSq = 0.0
        for (s in samples) {
            val d = s.toDouble()
            sumSq += d * d
        }
        return sqrt(sumSq / samples.size).toFloat()
    }

    // Master real-time paced audio mixer: NEVER stalls if internal audio is silent!
    private fun pacedAudioMixLoop() {
        val encoder = audioEncoder ?: return
        val framesPerChunk = 1024
        val outSamples = framesPerChunk * outputChannelCount
        val mixedBytes = ByteArray(outSamples * 2)
        val zeroChunk = ShortArray(outSamples)

        val baseInternalGain = settings.internalVolume / 100f
        val baseMicGain = settings.micVolume / 100f
        val chunkDurationUs = (framesPerChunk * 1_000_000L) / outputSampleRate
        val chunkDurationNs = chunkDurationUs * 1000L

        var audioPtsUs = 0L
        var nextTickNs = System.nanoTime()

        // Anti-Echo DSP & Smart Ducking state
        var internalEnvelope = 0f
        var smoothMicGate = 1.0f
        var smoothInternalDuck = 1.0f
        var voiceHoldChunks = 0
        var adaptiveBleedRatio = 0.34f
        val hpfPrevIn = FloatArray(outputChannelCount)
        val hpfPrevOut = FloatArray(outputChannelCount)
        val hpfAlpha = 0.985f

        var headsetCheckCounter = 0
        var isHeadsetNow = usingHeadsetAtStart
        val hasBothSources = internalAudioRecord != null && micAudioRecord != null

        while (running.get()) {
            // Pace strictly to real-time audio clock so audio stays locked to video PTS
            val nowNs = System.nanoTime()
            val sleepNs = nextTickNs - nowNs
            if (sleepNs > 1_000_000L) {
                runCatching { Thread.sleep(sleepNs / 1_000_000L) }
            } else if (sleepNs < -chunkDurationNs * 4) {
                nextTickNs = nowNs
            }
            nextTickNs += chunkDurationNs

            val intChunk = if (internalAudioRecord != null) internalQueue.poll() ?: zeroChunk else zeroChunk
            val micChunk = if (micAudioRecord != null) micQueue.poll() ?: zeroChunk else zeroChunk

            if (paused.get()) continue

            headsetCheckCounter++
            if (headsetCheckCounter >= 95) {
                headsetCheckCounter = 0
                isHeadsetNow = AudioRoutingHelper.isHeadsetConnected(context)
            }

            var effectiveMicMult = baseMicGain
            var effectiveIntMult = baseInternalGain
            val applySpeakerAntiEcho = hasBothSources && settings.echoCancellation && !isHeadsetNow

            if (hasBothSources) {
                val intRms = computeRms(intChunk)
                val micRms = computeRms(micChunk)

                internalEnvelope = if (intRms > internalEnvelope) {
                    internalEnvelope * 0.25f + intRms * 0.75f
                } else {
                    internalEnvelope * 0.87f + intRms * 0.13f
                }

                val estBleed = if (applySpeakerAntiEcho) internalEnvelope * adaptiveBleedRatio else 0f
                val voiceFloor = max(320f, estBleed * 1.48f + 220f)
                val isVoiceActive = micRms > voiceFloor

                if (applySpeakerAntiEcho && internalEnvelope > 600f && !isVoiceActive) {
                    val observed = (micRms / internalEnvelope).coerceIn(0.12f, 0.78f)
                    adaptiveBleedRatio = adaptiveBleedRatio * 0.96f + observed * 0.04f
                }

                if (isVoiceActive) {
                    voiceHoldChunks = 14
                } else if (voiceHoldChunks > 0) {
                    voiceHoldChunks--
                }
                val speaking = voiceHoldChunks > 0

                val targetGate = when {
                    !applySpeakerAntiEcho -> 1.0f
                    speaking -> 1.0f
                    internalEnvelope > 250f -> 0.015f
                    else -> 0.22f
                }
                val gateCoeff = if (targetGate > smoothMicGate) 0.65f else 0.22f
                smoothMicGate += (targetGate - smoothMicGate) * gateCoeff

                val targetDuck = if (settings.smartAudioDucking && speaking) {
                    if (applySpeakerAntiEcho) 0.36f else 0.52f
                } else {
                    1.0f
                }
                val duckCoeff = if (targetDuck < smoothInternalDuck) 0.40f else 0.09f
                smoothInternalDuck += (targetDuck - smoothInternalDuck) * duckCoeff

                effectiveMicMult = baseMicGain * smoothMicGate
                effectiveIntMult = baseInternalGain * smoothInternalDuck
            }

            val bb = ByteBuffer.wrap(mixedBytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.clear()

            for (i in 0 until outSamples) {
                var sample = 0f
                if (internalAudioRecord != null) {
                    sample += intChunk[i] * effectiveIntMult
                }
                if (micAudioRecord != null) {
                    var micS = micChunk[i].toFloat()
                    if (applySpeakerAntiEcho) {
                        val ch = i % outputChannelCount
                        val hpfOut = hpfAlpha * (hpfPrevOut[ch] + micS - hpfPrevIn[ch])
                        hpfPrevIn[ch] = micS
                        hpfPrevOut[ch] = hpfOut
                        micS = hpfOut
                    }
                    sample += micS * effectiveMicMult
                }
                val norm = sample / 32767.0
                val limited = if (norm > 0.85 || norm < -0.85) tanh(norm) * 32767.0 else sample.toDouble()
                bb.putShort(limited.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }

            val inIndex = try {
                encoder.dequeueInputBuffer(10_000)
            } catch (_: Exception) {
                break
            }
            if (inIndex >= 0) {
                val inputBuf = encoder.getInputBuffer(inIndex)
                if (inputBuf != null) {
                    inputBuf.clear()
                    val byteCount = min(mixedBytes.size, inputBuf.capacity())
                    inputBuf.put(mixedBytes, 0, byteCount)
                    runCatching {
                        encoder.queueInputBuffer(inIndex, 0, byteCount, audioPtsUs, 0)
                    }
                    audioPtsUs += chunkDurationUs
                }
            }
        }

        // Send clean END_OF_STREAM signal to AAC encoder so last audio frames flush into MP4!
        runCatching {
            val eosIndex = encoder.dequeueInputBuffer(15_000)
            if (eosIndex >= 0) {
                encoder.queueInputBuffer(eosIndex, 0, 0, audioPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
        }
    }

    private fun drainAudioLoop() {
        val encoder = audioEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (true) {
            val outIndex = try {
                encoder.dequeueOutputBuffer(bufferInfo, 10_000)
            } catch (_: Exception) {
                break
            }

            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex < 0) {
                            audioTrackIndex = muxer?.addTrack(encoder.outputFormat) ?: -1
                            tryStartMuxer()
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex)
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (encodedData != null) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted.get() && !paused.get()) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            synchronized(muxerLock) {
                                runCatching {
                                    muxer?.writeSampleData(audioTrackIndex, encodedData, bufferInfo)
                                }
                            }
                            totalBytesWritten.addAndGet(bufferInfo.size.toLong())
                        }
                    }
                    runCatching { encoder.releaseOutputBuffer(outIndex, false) }
                    if (isEos) break
                }
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!running.get()) break
                }
            }
        }
    }

    fun stop(): Uri? {
        running.set(false)
        paused.set(false)

        // 1. Stop AudioRecord hardware FIRST so reader threads unblock immediately
        stopAudioRecordsNow()
        runCatching { videoEncoder?.signalEndOfInputStream() }

        // 2. Join threads cleanly so EOS flushes all tracks into MP4
        runCatching { internalReaderThread?.join(500) }
        runCatching { micReaderThread?.join(500) }
        runCatching { audioMixThread?.join(800) }
        runCatching { audioDrainThread?.join(800) }
        runCatching { videoThread?.join(1500) }

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        releaseVideoCodecOnly()
        releaseAudioOnly()

        synchronized(muxerLock) {
            if (muxerStarted.get()) {
                runCatching { muxer?.stop() }
                muxerStarted.set(false)
            }
            runCatching { muxer?.release() }
            muxer = null
        }

        runCatching { outputPfd?.close() }
        outputPfd = null

        val savedUri = outputUri
        if (savedUri != null) {
            if (totalBytesWritten.get() > 1024L) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                runCatching { context.contentResolver.update(savedUri, doneValues, null, null) }
            } else {
                runCatching { context.contentResolver.delete(savedUri, null, null) }
                outputUri = null
                return null
            }
        }
        return savedUri
    }
}
