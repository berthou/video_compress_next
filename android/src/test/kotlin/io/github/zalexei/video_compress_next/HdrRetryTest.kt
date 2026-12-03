// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import android.media.MediaFormat
import androidx.media3.transformer.ExportException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class HdrRetryTest {
    private val processing = ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED

    @Test
    fun anHdrSourceFailingTheFirstTimeIsTriedAgain() {
        assertTrue(CompressJob.shouldRetryWithMediaCodecToneMap(MediaFormat.COLOR_TRANSFER_HLG, 0, processing))
        assertTrue(
            CompressJob.shouldRetryWithMediaCodecToneMap(
                MediaFormat.COLOR_TRANSFER_ST2084, 0, ExportException.ERROR_CODE_DECODING_FAILED,
            ),
        )
    }

    @Test
    fun onlyOnce() {
        assertFalse(CompressJob.shouldRetryWithMediaCodecToneMap(MediaFormat.COLOR_TRANSFER_HLG, 1, processing))
    }

    @Test
    fun notForAnSdrOrUnknownSource() {
        assertFalse(CompressJob.shouldRetryWithMediaCodecToneMap(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, 0, processing))
        assertFalse(CompressJob.shouldRetryWithMediaCodecToneMap(null, 0, processing))
    }

    @Test
    fun notForAnInputOrOutputError() {
        assertFalse(
            CompressJob.shouldRetryWithMediaCodecToneMap(
                MediaFormat.COLOR_TRANSFER_HLG, 0, ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ),
        )
        assertFalse(
            CompressJob.shouldRetryWithMediaCodecToneMap(
                MediaFormat.COLOR_TRANSFER_HLG, 0, ExportException.ERROR_CODE_IO_NO_PERMISSION,
            ),
        )
    }
}
