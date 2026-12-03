// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class MuxerDurationTest {
    @Test
    fun theWholeSourceWithoutTrims() {
        assertEquals(600_000_000L, CompressJob.muxerVideoDurationUs(600_000L, null, null))
    }

    @Test
    fun trimsLeaveTheirRange() {
        assertEquals(3_500_000L, CompressJob.muxerVideoDurationUs(10_000L, 1_000L, 4_500L))
        assertEquals(8_000_000L, CompressJob.muxerVideoDurationUs(10_000L, 2_000L, null))
    }

    @Test
    fun anEndPastTheSourceStopsAtIt() {
        assertEquals(10_000_000L, CompressJob.muxerVideoDurationUs(10_000L, null, 20_000L))
    }

    @Test
    fun anUnknownOrEmptyDurationIsNone() {
        assertNull(CompressJob.muxerVideoDurationUs(null, null, null))
        assertNull(CompressJob.muxerVideoDurationUs(0L, null, null))
        assertNull(CompressJob.muxerVideoDurationUs(10_000L, 9_000L, 8_000L))
    }
}
