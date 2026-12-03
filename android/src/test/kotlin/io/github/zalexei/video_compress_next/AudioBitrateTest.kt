// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import kotlin.test.Test
import kotlin.test.assertEquals

internal class AudioBitrateTest {
    @Test
    fun stereoAndMoreGet128kbps_monoGets64kbps_likeIos() {
        assertEquals(128_000, OutputEncoderFactory.audioBitrate(2))
        assertEquals(128_000, OutputEncoderFactory.audioBitrate(6))
        assertEquals(64_000, OutputEncoderFactory.audioBitrate(1))
    }

    @Test
    fun anUnknownChannelCountGets128kbps() {
        assertEquals(128_000, OutputEncoderFactory.audioBitrate(-1))
    }
}
