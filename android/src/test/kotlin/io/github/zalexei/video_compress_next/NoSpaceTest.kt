// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class NoSpaceTest {
    @Test
    fun findsEnospcAnywhereInTheCauseChain() {
        val write = IOException("write failed: ENOSPC (No space left on device)")
        assertTrue(FreeSpace.isNoSpace(write))
        assertTrue(FreeSpace.isNoSpace(RuntimeException("export failed", IllegalStateException("muxer", write))))
    }

    @Test
    fun otherErrorsAreNot() {
        assertFalse(FreeSpace.isNoSpace(IOException("EACCES (Permission denied)")))
        assertFalse(FreeSpace.isNoSpace(RuntimeException()))
    }

    @Test
    fun enoughWhenNoMinimumOrAtLeastTheMinimumIsFree() {
        assertTrue(FreeSpace.enough(available = 10, minFreeBytes = null))
        assertTrue(FreeSpace.enough(available = 10, minFreeBytes = 10))
        assertFalse(FreeSpace.enough(available = 9, minFreeBytes = 10))
    }
}
