// Ported from v_video_compressor 3.0.1 (VVideoH264LevelTest.kt), Copyright (c) 2025 hatemragab,
// MIT license; highLevelToRequest's tests added for video_compress_next.
package io.github.zalexei.video_compress_next

import android.media.MediaCodecInfo.CodecProfileLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class H264LevelTest {
    @Test
    fun minimumLevel_matchesTableA1ForCommonOutputs() {
        val cases = listOf(
            Triple(320, 240, 15.0) to CodecProfileLevel.AVCLevel12,
            Triple(640, 360, 30.0) to CodecProfileLevel.AVCLevel3,
            // 480x848@30 is the export from androidx/media#2603; the encoder needed 3.1, not 6.0.
            Triple(480, 848, 30.0) to CodecProfileLevel.AVCLevel31,
            Triple(1280, 720, 30.0) to CodecProfileLevel.AVCLevel31,
            Triple(1280, 720, 60.0) to CodecProfileLevel.AVCLevel32,
            Triple(1920, 1080, 30.0) to CodecProfileLevel.AVCLevel4,
            Triple(1920, 1080, 60.0) to CodecProfileLevel.AVCLevel42,
            Triple(3840, 2160, 30.0) to CodecProfileLevel.AVCLevel51,
            Triple(3840, 2160, 60.0) to CodecProfileLevel.AVCLevel52,
            Triple(7680, 4320, 30.0) to CodecProfileLevel.AVCLevel6,
            Triple(7680, 4320, 120.0) to CodecProfileLevel.AVCLevel62,
        )
        cases.forEach { (input, expected) ->
            val (width, height, frameRate) = input
            assertEquals(expected, H264Level.minimumLevel(width, height, frameRate), "${width}x$height @ $frameRate fps")
        }
    }

    @Test
    fun minimumLevel_roundsPartialMacroblocksUp() {
        // 1080 rows are 67.5 macroblocks; the stream must be sized as 68 rows (8160 MBs).
        // At 30.2 fps that is 246432 MB/s, above Level 4's 245760, so 4.2 is required.
        assertEquals(CodecProfileLevel.AVCLevel4, H264Level.minimumLevel(1920, 1080, 30.0))
        assertEquals(CodecProfileLevel.AVCLevel42, H264Level.minimumLevel(1920, 1080, 30.2))
    }

    @Test
    fun minimumLevel_isOrientationIndependent() {
        assertEquals(H264Level.minimumLevel(1920, 1080, 60.0), H264Level.minimumLevel(1080, 1920, 60.0))
    }

    @Test
    fun minimumLevel_appliesPerDimensionMacroblockCap() {
        // 4096x64 is only 1024 macroblocks, but a 256-macroblock-wide picture needs
        // sqrt(8 * MaxFS) >= 256, which Level 4 (MaxFS 8192) is the first to satisfy.
        assertEquals(CodecProfileLevel.AVCLevel4, H264Level.minimumLevel(4096, 64, 1.0))
    }

    @Test
    fun minimumLevel_returnsNullForUnsupportedStreamsAndInvalidInput() {
        assertNull(H264Level.minimumLevel(7680, 4320, 130.0))
        assertNull(H264Level.minimumLevel(0, 1080, 30.0))
        assertNull(H264Level.minimumLevel(1920, -1, 30.0))
        assertNull(H264Level.minimumLevel(1920, 1080, 0.0))
        assertNull(H264Level.minimumLevel(1920, 1080, Double.NaN))
    }

    @Test
    fun highLevelToRequest_isTheMinimumWhenTheEncoderOffersHighThere() {
        val exynos = listOf(
            CodecProfileLevel.AVCProfileBaseline to CodecProfileLevel.AVCLevel52,
            CodecProfileLevel.AVCProfileHigh to CodecProfileLevel.AVCLevel52,
        )
        assertEquals(CodecProfileLevel.AVCLevel42, H264Level.highLevelToRequest(1920, 1080, 60.0, exynos))
        assertEquals(CodecProfileLevel.AVCLevel42, H264Level.highLevelToRequest(1080, 1920, 60.0, exynos))
        assertEquals(CodecProfileLevel.AVCLevel4, H264Level.highLevelToRequest(1920, 1080, 30.0, exynos))
        assertEquals(CodecProfileLevel.AVCLevel31, H264Level.highLevelToRequest(1280, 720, 30.0, exynos))
    }

    @Test
    fun highLevelToRequest_isNullWhenHighStopsBelowOrIsMissing() {
        val upTo41 = listOf(CodecProfileLevel.AVCProfileHigh to CodecProfileLevel.AVCLevel41)
        assertNull(H264Level.highLevelToRequest(1920, 1080, 60.0, upTo41))
        val mainOnly = listOf(CodecProfileLevel.AVCProfileMain to CodecProfileLevel.AVCLevel52)
        assertNull(H264Level.highLevelToRequest(1280, 720, 30.0, mainOnly))
        assertNull(H264Level.highLevelToRequest(1920, 1080, -1.0, upTo41), "an unknown frame rate")
    }
}
