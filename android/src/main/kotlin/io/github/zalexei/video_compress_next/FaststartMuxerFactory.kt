// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.Muxer
import androidx.media3.muxer.MuxerException
import androidx.media3.muxer.MuxerUtil
import androidx.media3.transformer.InAppMp4Muxer
import com.google.common.collect.ImmutableList
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.ceil

/**
 * Transformer's in-app MP4 muxer with room at the front for the whole output's index.
 * InAppMp4Muxer.Factory always reserves Mp4Muxer's default 400,000 bytes (its
 * setVideoDurationUs only ends the last sample), so a 10 minute output overflows it and gets its
 * `moov` at the end, which players must seek for. This factory builds the same Mp4Muxer with
 * [reserveBytes] after `ftyp` (from [moovReserveBytes]), and does what InAppMp4Muxer does around
 * it: the video track's rotation as orientation data, the supported metadata written at close.
 */
@OptIn(UnstableApi::class)
internal class FaststartMuxerFactory(private val reserveBytes: Int) : Muxer.Factory {
    private val inApp = InAppMp4Muxer.Factory()

    override fun create(path: String): Muxer {
        val stream = try {
            FileOutputStream(path)
        } catch (e: FileNotFoundException) {
            throw MuxerException("Error creating file output stream", e)
        }
        return FaststartMuxer(
            Mp4Muxer.Builder(stream).experimentalSetFreeSpaceAfterFileTypeBox(reserveBytes).build(),
        )
    }

    override fun getSupportedSampleMimeTypes(trackType: Int): ImmutableList<String> =
        inApp.getSupportedSampleMimeTypes(trackType)

    override fun supportsWritingNegativeTimestampsInEditList(): Boolean =
        inApp.supportsWritingNegativeTimestampsInEditList()

    internal companion object {
        /** Mp4Muxer's own reservation: shorter outputs keep it. */
        private const val DEFAULT_BYTES = 400_000

        /** Mp4Writer allocates the reservation in one buffer: a corrupt duration must not. */
        private const val MAX_BYTES = 16 * 1024 * 1024

        /** Track and codec headers, edit lists, metadata. */
        private const val FIXED_BYTES = 64 * 1024

        /** A video sample's entries at most: stsz 4, stts 8, ctts 8, stss 4. */
        private const val VIDEO_SAMPLE_BYTES = 24

        /** AAC at 48 kHz is 46.9 frames a second, each stsz 4 + stts 8 at most. */
        private const val AUDIO_BYTES_PER_SECOND = 50 * 12

        /** One chunk a second per track (Mp4Writer interleaves by the second): co64 8 + stsc 12. */
        private const val CHUNK_BYTES_PER_SECOND = 2 * 20

        /** The output's rate when it is unknown. */
        private const val UNKNOWN_FRAME_RATE = 60.0

        /**
         * The room an output of [durationUs] at [frameRate] (null: unknown) needs for its index:
         * its sample tables at their largest, for every started second, never under Mp4Muxer's
         * default nor over [MAX_BYTES] (a longer output gets its index at the end, as before).
         */
        fun moovReserveBytes(durationUs: Long, frameRate: Double?): Int {
            val seconds = ceil(durationUs / 1_000_000.0).toLong()
            val samples = ceil(frameRate ?: UNKNOWN_FRAME_RATE).toLong()
            val perSecond = samples * VIDEO_SAMPLE_BYTES + AUDIO_BYTES_PER_SECOND + CHUNK_BYTES_PER_SECOND
            val bytes = FIXED_BYTES + seconds * perSecond
            return bytes.coerceIn(DEFAULT_BYTES.toLong(), MAX_BYTES.toLong()).toInt()
        }
    }
}

/** InAppMp4Muxer's work around an Mp4Muxer, which Transformer cannot build with a reservation. */
@OptIn(UnstableApi::class)
private class FaststartMuxer(private val muxer: Mp4Muxer) : Muxer {
    private val metadata = LinkedHashSet<Metadata.Entry>()

    override fun addTrack(format: Format): Int {
        val trackId = muxer.addTrack(format)
        if (MimeTypes.isVideo(format.sampleMimeType)) {
            muxer.addMetadataEntry(Mp4OrientationData(format.rotationDegrees))
        }
        return trackId
    }

    override fun writeSampleData(trackId: Int, data: ByteBuffer, bufferInfo: BufferInfo) =
        muxer.writeSampleData(trackId, data, bufferInfo)

    override fun addMetadataEntry(metadataEntry: Metadata.Entry) {
        if (MuxerUtil.isMetadataSupported(metadataEntry)) metadata.add(metadataEntry)
    }

    override fun close() {
        metadata.forEach(muxer::addMetadataEntry)
        muxer.close()
    }
}
