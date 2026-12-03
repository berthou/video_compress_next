// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
package io.github.zalexei.video_compress_next

import android.os.StatFs
import java.io.File

/** Free space checks for NativeCompressRequest.minFreeBytes and the `no_space` error. */
internal object FreeSpace {
    /** Bytes free to this app in [folder], or null when it can't be read. */
    fun available(folder: File): Long? = try {
        StatFs(folder.absolutePath).availableBytes
    } catch (e: IllegalArgumentException) {
        null
    }

    /** Whether [available] bytes cover [minFreeBytes]; no minimum (or an unknown free space) is enough. */
    fun enough(available: Long?, minFreeBytes: Long?): Boolean =
        minFreeBytes == null || available == null || available >= minFreeBytes

    /** Whether [error], or one of its causes, is a write that ran out of space (ENOSPC). */
    fun isNoSpace(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(16).any { it.message?.contains("ENOSPC") == true }
}
