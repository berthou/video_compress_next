// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

/**
 * One compression with Media3 Transformer. Lives on the main thread: Transformer
 * must be used from the thread it was built on.
 */
@OptIn(UnstableApi::class)
internal class CompressJob(
    private val context: Context,
    private val request: NativeCompressRequest,
    private val onProgress: (Double) -> Unit,
    private val onDone: (Result<Unit>) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val output = File(request.outputPath)
    private var transformer: Transformer? = null
    private var finished = false
    private var attempt = 0
    // H.264 has no HDR that plays everywhere; SDR looks right on any screen. OpenGL tone mapping
    // first; an HDR export that fails is tried once more with MediaCodec's.
    private var hdrMode = Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL

    fun start() {
        try {
            // The Dart side has read the input's media info already, so the
            // input exists; content:// providers can be slow to open, so it
            // is not opened again here on the main thread.
            output.parentFile?.mkdirs()
            output.delete()
            val folder = output.parentFile ?: output.absoluteFile.parentFile
            val free = folder?.let { FreeSpace.available(it) }
            if (!FreeSpace.enough(free, request.minFreeBytes)) {
                finish(Result.failure(FlutterError("no_space", "$free bytes free, ${request.minFreeBytes} needed")))
                return
            }
            val transformer = buildTransformer()
            this.transformer = transformer
            transformer.start(composition(), output.absolutePath)
        } catch (e: FlutterError) {
            finish(Result.failure(e))
            return
        } catch (e: Throwable) {
            output.delete()
            finish(Result.failure(FlutterError("failed", e.toString())))
            return
        }
        pollProgress()
    }

    fun cancel() {
        if (finished) return
        transformer?.cancel()
        output.delete()
        finish(Result.failure(FlutterError("cancelled", "The compression was cancelled.")))
    }

    private fun buildTransformer(): Transformer {
        // Without an HEVC encoder the encoder factory would fall back to
        // H.264 on its own, but at the bitrate planned for HEVC.
        val hevc = request.codec == NativeVideoCodec.HEVC && hasEncoder(MimeTypes.VIDEO_H265)
        val bitrate = if (request.codec == NativeVideoCodec.HEVC && !hevc) {
            request.fallbackVideoBitrate ?: request.videoBitrate
        } else {
            request.videoBitrate
        }
        val encoders = OutputEncoderFactory(context, bitrate?.toInt())
        val builder = Transformer.Builder(context)
        // Room for the whole output's index at the front: Transformer's muxer reserves a default
        // that a 10 minute output overflows, and then writes the index at the end.
        muxerVideoDurationUs(request.sourceDurationMs, request.startMs, request.endMs)?.let {
            val frameRate = request.maxFrameRate?.toDouble() ?: request.sourceFrameRate
            builder.setMuxerFactory(FaststartMuxerFactory(FaststartMuxerFactory.moovReserveBytes(it, frameRate)))
        }
        return builder
            .setVideoMimeType(if (hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoders)
            .addListener(object : Transformer.Listener {
                // Both can still arrive after cancel(); by then the job has answered.
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (finished) return
                    onProgress(1.0)
                    finish(Result.success(Unit))
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    if (finished) return
                    output.delete()
                    if (shouldRetryWithMediaCodecToneMap(sourceColorTransfer(), attempt, exportException.errorCode)) {
                        retryWithMediaCodecToneMap()
                        return
                    }
                    finish(Result.failure(error(exportException)))
                }
            })
            .build()
    }

    private fun composition(): Composition {
        val item = MediaItem.Builder().setUri(Sources.uri(request.inputPath))
        if (request.startMs != null || request.endMs != null) {
            val clipping = MediaItem.ClippingConfiguration.Builder()
            request.startMs?.let { clipping.setStartPositionMs(it) }
            request.endMs?.let { clipping.setEndPositionMs(it) }
            item.setClippingConfiguration(clipping.build())
        }

        val videoEffects = mutableListOf<Effect>()
        // Frame dropping goes first, so later effects process fewer frames.
        request.maxFrameRate?.let {
            videoEffects.add(FrameDropEffect.createDefaultFrameDropEffect(it.toFloat()))
        }
        val width = request.width?.toInt()
        val height = request.height?.toInt()
        if (width != null && height != null) {
            // Effects see the frame as displayed, after rotation, so a portrait
            // video keeps its portrait size.
            videoEffects.add(
                Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT),
            )
        }

        val edited = EditedMediaItem.Builder(item.build())
            .setRemoveAudio(!request.includeAudio)
            .setEffects(Effects(listOf(), videoEffects))
            .build()
        return Composition.Builder(EditedMediaItemSequence.Builder(edited).build())
            .setHdrMode(hdrMode)
            .build()
    }

    /** The second and last try of an HDR source, tone mapped by MediaCodec; progress starts over. */
    private fun retryWithMediaCodecToneMap() {
        attempt++
        hdrMode = Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC
        onProgress(0.0)
        try {
            val transformer = buildTransformer()
            this.transformer = transformer
            transformer.start(composition(), output.absolutePath)
        } catch (e: Throwable) {
            output.delete()
            finish(Result.failure(FlutterError("failed", e.toString())))
        }
    }

    /** The source video's KEY_COLOR_TRANSFER; null when unknown. Read only after a failure. */
    private fun sourceColorTransfer(): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, Sources.uri(request.inputPath), null)
            (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_TRANSFER) }
                ?.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
        } catch (e: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun pollProgress() {
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                val transformer = transformer ?: return
                if (finished) return
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(holder.progress / 100.0)
                }
                handler.postDelayed(this, PROGRESS_INTERVAL_MS)
            }
        })
    }

    private fun finish(result: Result<Unit>) {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        onDone(result)
    }

    private fun error(e: ExportException): FlutterError {
        if (FreeSpace.isNoSpace(e)) return FlutterError("no_space", "${e.errorCodeName}: ${e.message}")
        val code = when (e.errorCode) {
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ExportException.ERROR_CODE_IO_NO_PERMISSION -> "file_not_found"
            ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED -> "unsupported"
            // Includes codecs that failed to start because the camera or
            // another app holds them: worth trying again later.
            else -> "failed"
        }
        return FlutterError(code, "${e.errorCodeName}: ${e.message}")
    }

    internal companion object {
        private const val PROGRESS_INTERVAL_MS = 200L

        /**
         * The output's duration in microseconds, for the index room (FaststartMuxerFactory): the source's
         * [sourceDurationMs] within the trims; null when unknown or empty.
         */
        fun muxerVideoDurationUs(sourceDurationMs: Long?, startMs: Long?, endMs: Long?): Long? {
            if (sourceDurationMs == null || sourceDurationMs <= 0) return null
            val start = startMs ?: 0
            val end = minOf(endMs ?: sourceDurationMs, sourceDurationMs)
            return if (end > start) (end - start) * 1000 else null
        }

        /**
         * Whether a failed export is tried again with MediaCodec's tone mapping: once, for an HDR
         * source (HLG or PQ), and not for an input or output error (ERROR_CODE_IO_*, 2000..2999).
         */
        fun shouldRetryWithMediaCodecToneMap(sourceTransfer: Int?, attempt: Int, errorCode: Int): Boolean =
            attempt == 0 &&
                (sourceTransfer == MediaFormat.COLOR_TRANSFER_HLG || sourceTransfer == MediaFormat.COLOR_TRANSFER_ST2084) &&
                errorCode !in 2000..2999

        private fun hasEncoder(mimeType: String): Boolean =
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
    }
}
