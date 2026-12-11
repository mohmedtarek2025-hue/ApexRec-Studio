package com.apexrec.studio.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaToolsEngine {

    /**
     * 100% Native Lossless Fast Video Trimmer (MediaExtractor + MediaMuxer).
     * Cuts video between startMs and endMs without re-encoding (takes < 1s, zero quality loss).
     */
    fun trimVideoLossless(
        context: Context,
        sourceUri: Uri,
        startMs: Long,
        endMs: Long
    ): Result<Uri> {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var outPfd: android.os.ParcelFileDescriptor? = null
        var outUri: Uri? = null

        return try {
            val startUs = (startMs * 1000L).coerceAtLeast(0L)
            val endUs = (endMs * 1000L).coerceAtLeast(startUs + 500_000L)

            extractor = MediaExtractor().apply {
                setDataSource(context, sourceUri, null)
            }

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "APEX_TRIM_$timestamp.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ApexRec")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            outUri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء ملف القص")
            outPfd = context.contentResolver.openFileDescriptor(outUri, "rw")
                ?: throw IllegalStateException("تعذر فتح ملف القص")

            muxer = MediaMuxer(outPfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = HashMap<Int, Int>()
            var maxBufferSize = 512 * 1024

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dstIdx = muxer.addTrack(format)
                    trackMap[i] = dstIdx
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (trackMap.isEmpty()) throw IllegalStateException("الملف لا يحتوي على مسارات صالحة")

            muxer.start()
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            var basePtsUs = -1L

            while (true) {
                bufferInfo.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                val trackIdx = extractor.sampleTrackIndex
                val dstTrack = trackMap[trackIdx]
                if (dstTrack != null && sampleTimeUs >= startUs - 500_000L) {
                    if (basePtsUs < 0) basePtsUs = sampleTimeUs
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = (sampleTimeUs - basePtsUs).coerceAtLeast(0L)
                    bufferInfo.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }

            muxer.stop()
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            context.contentResolver.update(outUri, done, null, null)
            Result.success(outUri)
        } catch (e: Exception) {
            outUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            Result.failure(e)
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            runCatching { outPfd?.close() }
        }
    }

    /**
     * 100% Native Instant Audio Extractor — Extracts pure AAC audio into Music/ApexRec (.m4a).
     */
    fun extractAudioToM4a(context: Context, sourceUri: Uri, baseName: String): Result<Uri> {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var outPfd: android.os.ParcelFileDescriptor? = null
        var outUri: Uri? = null

        return try {
            extractor = MediaExtractor().apply {
                setDataSource(context, sourceUri, null)
            }

            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    audioFormat = fmt
                    break
                }
            }

            if (audioTrackIdx < 0 || audioFormat == null) {
                throw IllegalStateException("هذا الفيديو لا يحتوي على مسار صوتي")
            }

            val cleanName = baseName.substringBeforeLast(".")
            val timestamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "${cleanName}_AUDIO_$timestamp.m4a")
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ApexRec")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            outUri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء الملف الصوتي")
            outPfd = context.contentResolver.openFileDescriptor(outUri, "rw")
                ?: throw IllegalStateException("تعذر فتح الملف الصوتي")

            muxer = MediaMuxer(outPfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(audioFormat)
            muxer.start()

            extractor.selectTrack(audioTrackIdx)
            val bufSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(65536)
            } else {
                128 * 1024
            }
            val buffer = ByteBuffer.allocate(bufSize)
            val info = MediaCodec.BufferInfo()

            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = 0
                muxer.writeSampleData(dstTrack, buffer, info)
                extractor.advance()
            }

            muxer.stop()
            val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            context.contentResolver.update(outUri, done, null, null)
            Result.success(outUri)
        } catch (e: Exception) {
            outUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            Result.failure(e)
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            runCatching { outPfd?.close() }
        }
    }

    /**
     * Renames a video owned by the app via MediaStore.
     */
    fun renameVideo(context: Context, uri: Uri, newBaseName: String): Boolean {
        val invalidChars = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
        val sanitized = newBaseName.trim().map { if (it in invalidChars) '_' else it }.joinToString("")
        if (sanitized.isBlank()) return false
        val finalName = if (sanitized.endsWith(".mp4", ignoreCase = true)) sanitized else "$sanitized.mp4"
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, finalName)
            }
            context.contentResolver.update(uri, values, null, null) > 0
        }.getOrDefault(false)
    }
}
