// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

/** Recognises the `no_space` error. */
internal object FreeSpace {
    /** Whether [error], or one of its causes, is a write that ran out of space (ENOSPC). */
    fun isNoSpace(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(16).any { it.message?.contains("ENOSPC") == true }
}
