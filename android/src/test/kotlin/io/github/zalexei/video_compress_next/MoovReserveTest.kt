// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import kotlin.test.Test
import kotlin.test.assertEquals

internal class MoovReserveTest {
    private fun seconds(s: Long) = s * 1_000_000L

    @Test
    fun aShortOutputKeepsMedia3sDefault() {
        assertEquals(400_000, FaststartMuxerFactory.moovReserveBytes(seconds(10), 30.0))
    }

    @Test
    fun tenMinutesAt30FpsReservesTheirTables() {
        // 64 KiB + 600 s × (30 × 24 + 50 × 12 + 40) bytes.
        assertEquals(881_536, FaststartMuxerFactory.moovReserveBytes(seconds(600), 30.0))
    }

    @Test
    fun anUnknownFrameRateCountsAs60() {
        assertEquals(1_313_536, FaststartMuxerFactory.moovReserveBytes(seconds(600), null))
    }

    @Test
    fun aStartedSecondCountsWholeAndAFractionalRateRoundsUp() {
        assertEquals(
            FaststartMuxerFactory.moovReserveBytes(seconds(601), 30.0),
            FaststartMuxerFactory.moovReserveBytes(600_200_000L, 29.97),
        )
    }

    @Test
    fun aHugeClaimedDurationStopsAt16MiB() {
        assertEquals(16 * 1024 * 1024, FaststartMuxerFactory.moovReserveBytes(seconds(1_000_000), 60.0))
    }
}
