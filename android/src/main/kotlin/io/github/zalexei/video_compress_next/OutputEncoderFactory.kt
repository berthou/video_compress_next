// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.metrics.LogSessionId
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings

/**
 * Media3's default encoders, with AAC at 128 kbps and an H.264 output asked for High at the lowest level its size and
 * frame rate need (H264Level): Media3 otherwise declares the encoder's highest level
 * (androidx/media#2603), which iOS and Safari refuse. The level is chosen when Media3 asks for the
 * video encoder, from the output format it then knows.
 */
@OptIn(UnstableApi::class)
internal class OutputEncoderFactory(
    private val context: Context,
    private val videoBitrate: Int?,
) : Codec.EncoderFactory {
    private val base = factory(videoSettings(null))

    // AAC at 128 kbps (64 kbps mono), as on iOS: the encoder's own default can keep a camera
    // clip's 192 kbps or more.
    override fun createForAudioEncoding(format: Format, logSessionId: LogSessionId?): Codec =
        DefaultEncoderFactory.Builder(context)
            .setRequestedAudioEncoderSettings(
                AudioEncoderSettings.Builder().setBitrate(audioBitrate(format.channelCount)).build(),
            )
            .setEnableFallback(true)
            .build()
            .createForAudioEncoding(format, logSessionId)

    override fun createForVideoEncoding(format: Format, logSessionId: LogSessionId?): Codec {
        val level = if (format.sampleMimeType == MimeTypes.VIDEO_H264) {
            H264Level.highLevelToRequest(
                format.width,
                format.height,
                format.frameRate.toDouble(),
                advertisedLevels(MimeTypes.VIDEO_H264),
            )
        } else {
            null
        }
        val factory = if (level == null) base else factory(videoSettings(level))
        return factory.createForVideoEncoding(format, logSessionId)
    }

    // Media3 copies an AAC track as it is unless the factory asks for an encode: a camera clip
    // would keep its 192 kbps or more, past the 128 kbps the output's size is planned with.
    override fun audioNeedsEncoding(): Boolean = true

    override fun videoNeedsEncoding(): Boolean = base.videoNeedsEncoding()

    private fun videoSettings(highLevel: Int?): VideoEncoderSettings {
        val settings = VideoEncoderSettings.Builder()
        videoBitrate?.let { settings.setBitrate(it) }
        highLevel?.let { settings.setEncodingProfileLevel(CodecProfileLevel.AVCProfileHigh, it) }
        return settings.build()
    }

    private fun factory(video: VideoEncoderSettings): DefaultEncoderFactory =
        DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(video)
            // Lets the encoder lower the size or bitrate it cannot do, instead of failing.
            .setEnableFallback(true)
            .build()

    internal companion object {
        /** AAC bits per second for [channels] channels (unknown counts as stereo). */
        fun audioBitrate(channels: Int): Int = if (channels == 1) 64_000 else 128_000

        /** The (profile, level) pairs the device's encoders of [mimeType] advertise. */
        private fun advertisedLevels(mimeType: String): List<Pair<Int, Int>> =
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) } }
                .flatMap { info ->
                    info.getCapabilitiesForType(mimeType).profileLevels.map { it.profile to it.level }
                }
    }
}
