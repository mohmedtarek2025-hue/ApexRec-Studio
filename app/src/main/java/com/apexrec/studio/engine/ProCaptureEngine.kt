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
import java.util.concurrent.TimeUnit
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
    private val onStatsUpdate: (bytesWritten: Long) -> Unit,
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
    private var micReaderThread: Thread? = null
    private var audioMixThread: Thread? = null
    private var audioDrainThread: Thread? = null

    // Lock-bounded queue so Mic and Internal audio stay phase-aligned with zero blocking drift
    private val micChunkQueue = ArrayBlockingQueue<ShortArray>(4)

    var activeWidth: Int = 1080
        private set
    var activeHeight: Int = 1920
        private set
    var activeFps: Int = 60
        private set

    fun start(): Boolean {
        return try {
            val (w, h) = computeTargetDimensions()
            activeWidth = w
            activeHeight = h
            activeFps = settings.effectiveFps()

            val hasAudioPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            expectAudio = settings.audioMode != AudioMode.MUTE && hasAudioPerm
            usingHeadsetAtStart = AudioRoutingHelper.isHeadsetConnected(context)

            // 1. Create MediaStore output file
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val tag = if (settings.overdriveMode) "OVERDRIVE" else "${activeHeight}p"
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

            // 2. Configure Video MediaCodec with automatic hardware fallback
            configureVideoEncoderWithFallback(w, h)

            // 3. Configure Audio MediaCodec + AudioRecord(s) + Hardware AEC/NS
            if (expectAudio) {
                val audioOk = configureAudioPipeline()
                if (!audioOk) {
                    expectAudio = false
                }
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

            // 5. Launch Threads
            videoThread = Thread({ drainVideoLoop() }, "ApexVideoDrain").apply { start() }
            if (expectAudio) {
                if (settings.audioMode == AudioMode.BOTH) {
                    micReaderThread = Thread({ readMicAsyncLoop() }, "ApexMicAsync").apply { start() }
                }
                audioMixThread = Thread({ captureAndMixAudioLoop() }, "ApexAudioMix").apply { start() }
                audioDrainThread = Thread({ drainAudioLoop() }, "ApexAudioDrain").apply { start() }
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

        outShort = (outShort / 16) * 16
        outLong = (outLong / 16) * 16
        outShort = max(320, outShort)
        outLong = max(320, outLong)

        return if (isPortrait) Pair(outShort, outLong) else Pair(outLong, outShort)
    }

    private fun configureVideoEncoderWithFallback(width: Int, height: Int) {
        val requestedMime = settings.codec.mimeType
        val requestedFps = settings.effectiveFps()
        val requestedBitrate = settings.effectiveBitrateMbps() * 1_000_000

        try {
            setupVideoCodec(requestedMime, width, height, requestedFps, requestedBitrate, settings.overdriveMode)
            activeFps = requestedFps
            return
        } catch (_: Exception) {
            releaseVideoCodecOnly()
        }

        val safeFps = min(60, requestedFps)
        val safeBitrate = min(16_000_000, requestedBitrate)
        setupVideoCodec(VideoCodecOption.H264.mimeType, width, height, safeFps, safeBitrate, false)
        activeFps = safeFps
    }

    private fun setupVideoCodec(
        mime: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        realTimePriority: Boolean
    ) {
        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (realTimePriority) {
                setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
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
    private fun configureAudioPipeline(): Boolean {
        return try {
            val sampleRate = 48000
            val channelCount = if (settings.stereoAudio) 2 else 1
            val channelMask = if (settings.stereoAudio) {
                AudioFormat.CHANNEL_IN_STEREO
            } else {
                AudioFormat.CHANNEL_IN_MONO
            }
            val audioBitrate = if (settings.overdriveMode) 320_000 else 192_000

            val audioFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channelCount
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, audioBitrate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }

            val aEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aEncoder.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aEncoder.start()
            audioEncoder = aEncoder

            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val bufSize = minBuf * 2

            val pcmFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(channelMask)
                .build()

            if (settings.audioMode == AudioMode.INTERNAL || settings.audioMode == AudioMode.BOTH) {
                val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                internalAudioRecord = AudioRecord.Builder()
                    .setAudioFormat(pcmFormat)
                    .setBufferSizeInBytes(bufSize)
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .build()
            }

            if (settings.audioMode == AudioMode.MIC || settings.audioMode == AudioMode.BOTH) {
                // On phone speaker in BOTH mode, VOICE_COMMUNICATION engages the chip's built-in HAL Echo Canceler
                val shouldUseHardwareAecSource = settings.audioMode == AudioMode.BOTH &&
                    settings.echoCancellation &&
                    !usingHeadsetAtStart

                val preferredSource = if (shouldUseHardwareAecSource) {
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION
                } else {
                    MediaRecorder.AudioSource.MIC
                }

                micAudioRecord = runCatching {
                    AudioRecord.Builder()
                        .setAudioSource(preferredSource)
                        .setAudioFormat(pcmFormat)
                        .setBufferSizeInBytes(bufSize)
                        .build()
                }.getOrElse {
                    AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(pcmFormat)
                        .setBufferSizeInBytes(bufSize)
                        .build()
                }

                micAudioRecord?.audioSessionId?.let { sessionId ->
                    if (shouldUseHardwareAecSource && AcousticEchoCanceler.isAvailable()) {
                        runCatching {
                            echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply {
                                enabled = true
                            }
                        }
                    }
                    if (settings.noiseReduction && NoiseSuppressor.isAvailable()) {
                        runCatching {
                            noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply {
                                enabled = true
                            }
                        }
                    }
                }
            }

            internalAudioRecord?.startRecording()
            micAudioRecord?.startRecording()
            true
        } catch (_: Exception) {
            releaseAudioOnly()
            false
        }
    }

    private fun releaseAudioOnly() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { internalAudioRecord?.stop(); internalAudioRecord?.release() }
        internalAudioRecord = null
        runCatching { micAudioRecord?.stop(); micAudioRecord?.release() }
        micAudioRecord = null
        runCatching { audioEncoder?.stop(); audioEncoder?.release() }
        audioEncoder = null
        micChunkQueue.clear()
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

        while (running.get()) {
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
                            val written = totalBytesWritten.addAndGet(bufferInfo.size.toLong())
                            onStatsUpdate(written)
                        }
                    }
                    runCatching { encoder.releaseOutputBuffer(outIndex, false) }
                }
            }
        }
    }

    // Dedicated Mic Thread for BOTH mode so Mic & Internal never stall each other
    private fun readMicAsyncLoop() {
        val mic = micAudioRecord ?: return
        val channelCount = if (settings.stereoAudio) 2 else 1
        val samplesPerChunk = 1024 * channelCount

        while (running.get()) {
            val buf = ShortArray(samplesPerChunk)
            val read = try {
                mic.read(buf, 0, samplesPerChunk)
            } catch (_: Exception) {
                break
            }
            if (read > 0) {
                val chunk = if (read == samplesPerChunk) buf else buf.copyOf(read)
                // Always keep freshest audio if queue is full to maintain near-zero latency
                if (!micChunkQueue.offer(chunk)) {
                    micChunkQueue.poll()
                    micChunkQueue.offer(chunk)
                }
            }
        }
    }

    private fun computeRms(samples: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sumSq += s * s
        }
        return sqrt(sumSq / count).toFloat()
    }

    private fun captureAndMixAudioLoop() {
        val encoder = audioEncoder ?: return
        val channelCount = if (settings.stereoAudio) 2 else 1
        val samplesPerChunk = 1024 * channelCount
        val internalBuf = ShortArray(samplesPerChunk)
        val micBuf = ShortArray(samplesPerChunk)
        val mixedBytes = ByteArray(samplesPerChunk * 2)

        val baseInternalGain = settings.internalVolume / 100f
        val baseMicGain = settings.micVolume / 100f
        var audioPtsUs = 0L
        val chunkDurationUs = (1024L * 1_000_000L) / 48000L // ~21.3ms per chunk

        // Real-Time Anti-Echo & Smart Ducking DSP States
        var internalEnvelope = 0f     // Tracks internal playback + 150ms acoustic tail
        var smoothMicGate = 1.0f      // Smoothly suppresses mic during speaker-only playback
        var smoothInternalDuck = 1.0f // Smoothly ducks game audio when user speaks
        var voiceHoldChunks = 0       // Prevents choppy voice cutting between syllables
        var adaptiveBleedRatio = 0.34f // Learns actual speaker-to-mic acoustic coupling ratio

        // 110Hz 1st-order High-Pass Filter state per channel (removes speaker bass rumble from mic)
        val hpfPrevIn = FloatArray(channelCount)
        val hpfPrevOut = FloatArray(channelCount)
        val hpfAlpha = 0.985f // ~115Hz cutoff at 48kHz

        var headsetCheckCounter = 0
        var isHeadsetNow = usingHeadsetAtStart

        while (running.get()) {
            var readInt = 0
            var readMic = 0

            when (settings.audioMode) {
                AudioMode.INTERNAL -> {
                    readInt = internalAudioRecord?.read(internalBuf, 0, samplesPerChunk) ?: 0
                }
                AudioMode.MIC -> {
                    readMic = micAudioRecord?.read(micBuf, 0, samplesPerChunk) ?: 0
                }
                AudioMode.BOTH -> {
                    readInt = internalAudioRecord?.read(internalBuf, 0, samplesPerChunk) ?: 0
                    val queuedMic = micChunkQueue.poll(5, TimeUnit.MILLISECONDS)
                    if (queuedMic != null) {
                        readMic = min(queuedMic.size, samplesPerChunk)
                        System.arraycopy(queuedMic, 0, micBuf, 0, readMic)
                    }
                }
                AudioMode.MUTE -> break
            }

            val count = when (settings.audioMode) {
                AudioMode.INTERNAL -> readInt
                AudioMode.MIC -> readMic
                AudioMode.BOTH -> max(readInt, readMic)
                AudioMode.MUTE -> 0
            }

            if (count <= 0) continue
            if (paused.get()) continue

            // Re-check headset every ~2 seconds (in case user plugs/unplugs earbuds mid-recording)
            headsetCheckCounter++
            if (headsetCheckCounter >= 95) {
                headsetCheckCounter = 0
                isHeadsetNow = AudioRoutingHelper.isHeadsetConnected(context)
            }

            // Compute DSP envelopes for BOTH mode
            var effectiveMicMultiplier = baseMicGain
            var effectiveInternalMultiplier = baseInternalGain
            val applySpeakerAntiEcho = settings.audioMode == AudioMode.BOTH &&
                settings.echoCancellation &&
                !isHeadsetNow

            if (settings.audioMode == AudioMode.BOTH) {
                val intRms = computeRms(internalBuf, readInt)
                val micRms = computeRms(micBuf, readMic)

                // Fast attack (instant when game sound starts), slow decay (~160ms covers room/speaker echo tail!)
                internalEnvelope = if (intRms > internalEnvelope) {
                    internalEnvelope * 0.25f + intRms * 0.75f
                } else {
                    internalEnvelope * 0.87f + intRms * 0.13f
                }

                // Voice Activity Detection (VAD) relative to speaker bleed floor
                val estimatedSpeakerBleed = if (applySpeakerAntiEcho) {
                    internalEnvelope * adaptiveBleedRatio
                } else {
                    0f
                }
                val voiceFloor = max(320f, estimatedSpeakerBleed * 1.48f + 220f)
                val isVoiceActive = micRms > voiceFloor

                // Slowly adapt speaker bleed ratio when game is loud and user is silent
                if (applySpeakerAntiEcho && internalEnvelope > 600f && !isVoiceActive) {
                    val observedRatio = (micRms / internalEnvelope).coerceIn(0.12f, 0.78f)
                    adaptiveBleedRatio = adaptiveBleedRatio * 0.96f + observedRatio * 0.04f
                }

                if (isVoiceActive) {
                    voiceHoldChunks = 14 // Hold open ~300ms after last syllable for natural speech
                } else if (voiceHoldChunks > 0) {
                    voiceHoldChunks--
                }

                val speaking = voiceHoldChunks > 0

                // 1. Acoustic Echo Suppressor (AES) gate on mic when on speaker
                val targetMicGate = when {
                    !applySpeakerAntiEcho -> 1.0f
                    speaking -> 1.0f
                    internalEnvelope > 250f -> 0.015f // Completely silence speaker bleed echo!
                    else -> 0.20f // Soft noise gate during silence
                }
                // Fast open (15ms) so first syllable is never clipped; smooth close (~120ms)
                val gateCoeff = if (targetMicGate > smoothMicGate) 0.65f else 0.22f
                smoothMicGate += (targetMicGate - smoothMicGate) * gateCoeff

                // 2. Smart Broadcast Ducking on internal audio while speaking
                val targetDuck = if (settings.smartAudioDucking && speaking) {
                    if (applySpeakerAntiEcho) 0.36f else 0.50f
                } else {
                    1.0f
                }
                val duckCoeff = if (targetDuck < smoothInternalDuck) 0.40f else 0.09f
                smoothInternalDuck += (targetDuck - smoothInternalDuck) * duckCoeff

                effectiveMicMultiplier = baseMicGain * smoothMicGate
                effectiveInternalMultiplier = baseInternalGain * smoothInternalDuck
            }

            // Mix PCM frame with 110Hz HPF on mic + Soft Limiter (tanh)
            val bb = ByteBuffer.wrap(mixedBytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.clear()

            for (i in 0 until count) {
                var sample = 0f

                if (i < readInt && (settings.audioMode == AudioMode.INTERNAL || settings.audioMode == AudioMode.BOTH)) {
                    sample += internalBuf[i] * effectiveInternalMultiplier
                }

                if (i < readMic && (settings.audioMode == AudioMode.MIC || settings.audioMode == AudioMode.BOTH)) {
                    var micSample = micBuf[i].toFloat()
                    if (applySpeakerAntiEcho) {
                        val ch = i % channelCount
                        val hpfOut = hpfAlpha * (hpfPrevOut[ch] + micSample - hpfPrevIn[ch])
                        hpfPrevIn[ch] = micSample
                        hpfPrevOut[ch] = hpfOut
                        micSample = hpfOut
                    }
                    sample += micSample * effectiveMicMultiplier
                }

                // Soft-clipping limiter prevents harsh digital clipping/crackling when summing streams
                val normalized = sample / 32767.0
                val limited = if (normalized > 0.85 || normalized < -0.85) {
                    tanh(normalized) * 32767.0
                } else {
                    sample.toDouble()
                }
                val outShort = limited.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                bb.putShort(outShort.toShort())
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
                    val byteCount = min(count * 2, inputBuf.capacity())
                    inputBuf.put(mixedBytes, 0, byteCount)
                    runCatching {
                        encoder.queueInputBuffer(inIndex, 0, byteCount, audioPtsUs, 0)
                    }
                    audioPtsUs += chunkDurationUs
                }
            }
        }
    }

    private fun drainAudioLoop() {
        val encoder = audioEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (running.get()) {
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
                }
            }
        }
    }

    fun stop(): Uri? {
        running.set(false)
        paused.set(false)

        runCatching { videoEncoder?.signalEndOfInputStream() }
        runCatching { videoThread?.join(1500) }
        runCatching { micReaderThread?.join(800) }
        runCatching { audioMixThread?.join(1000) }
        runCatching { audioDrainThread?.join(1000) }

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
