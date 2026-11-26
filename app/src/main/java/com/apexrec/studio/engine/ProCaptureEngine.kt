package com.apexrec.studio.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val muxerStarted = AtomicBoolean(false)
    private val muxerLock = Any()

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectAudio = false

    private val totalBytesWritten = AtomicLong(0L)
    private var pauseStartUs = 0L
    private var totalPausedUs = 0L
    private var firstVideoPtsUs = -1L

    private var videoThread: Thread? = null
    private var audioCaptureThread: Thread? = null
    private var audioDrainThread: Thread? = null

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

            // 3. Configure Audio MediaCodec + AudioRecord(s) if requested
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

            // 5. Launch Drain & Capture Threads
            videoThread = Thread({ drainVideoLoop() }, "ApexVideoDrain").apply { start() }
            if (expectAudio) {
                audioCaptureThread = Thread({ captureAudioLoop() }, "ApexAudioCap").apply { start() }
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

        // Align strictly to multiples of 16 for universal hardware MediaCodec support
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

        // Attempt 1: Full requested profile (including Overdrive / HEVC / 120FPS)
        try {
            setupVideoCodec(requestedMime, width, height, requestedFps, requestedBitrate, settings.overdriveMode)
            activeFps = requestedFps
            return
        } catch (_: Exception) {
            releaseVideoCodecOnly()
        }

        // Attempt 2: Fallback to H.264 + 60 FPS + 16 Mbps (Guaranteed on all Android 11+ chips)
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
                setInteger(MediaFormat.KEY_PRIORITY, 0) // Real-time hardware priority for Overdrive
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
                micAudioRecord = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(pcmFormat)
                    .setBufferSizeInBytes(bufSize)
                    .build()

                if (settings.noiseReduction && NoiseSuppressor.isAvailable()) {
                    micAudioRecord?.audioSessionId?.let { sessionId ->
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
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { internalAudioRecord?.stop(); internalAudioRecord?.release() }
        internalAudioRecord = null
        runCatching { micAudioRecord?.stop(); micAudioRecord?.release() }
        micAudioRecord = null
        runCatching { audioEncoder?.stop(); audioEncoder?.release() }
        audioEncoder = null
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

    private fun captureAudioLoop() {
        val encoder = audioEncoder ?: return
        val channelCount = if (settings.stereoAudio) 2 else 1
        val samplesPerChunk = 1024 * channelCount
        val internalBuf = ShortArray(samplesPerChunk)
        val micBuf = ShortArray(samplesPerChunk)
        val mixedBytes = ByteArray(samplesPerChunk * 2)

        val internalGain = settings.internalVolume / 100f
        val micGain = settings.micVolume / 100f
        var audioPtsUs = 0L
        val chunkDurationUs = (1024L * 1_000_000L) / 48000L

        while (running.get()) {
            val readInt = internalAudioRecord?.read(internalBuf, 0, samplesPerChunk) ?: 0
            val readMic = micAudioRecord?.read(micBuf, 0, samplesPerChunk) ?: 0

            val count = when (settings.audioMode) {
                AudioMode.INTERNAL -> readInt
                AudioMode.MIC -> readMic
                AudioMode.BOTH -> max(readInt, readMic)
                AudioMode.MUTE -> 0
            }

            if (count <= 0) continue
            if (paused.get()) continue

            val bb = ByteBuffer.wrap(mixedBytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.clear()

            for (i in 0 until count) {
                var sample = 0f
                if (i < readInt && (settings.audioMode == AudioMode.INTERNAL || settings.audioMode == AudioMode.BOTH)) {
                    sample += internalBuf[i] * internalGain
                }
                if (i < readMic && (settings.audioMode == AudioMode.MIC || settings.audioMode == AudioMode.BOTH)) {
                    sample += micBuf[i] * micGain
                }
                val clamped = sample.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                bb.putShort(clamped.toShort())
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
        runCatching { audioCaptureThread?.join(1000) }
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
                // Clean up empty file if failed before writing frames
                runCatching { context.contentResolver.delete(savedUri, null, null) }
                outputUri = null
                return null
            }
        }
        return savedUri
    }
}
