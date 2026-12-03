// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
import AVFoundation
import Foundation

/// Free space checks for NativeCompressRequest.minFreeBytes and the `no_space` error.
enum FreeSpace {
  /// Bytes free in [folder]'s volume for data the user asked for; nil when it can't be read.
  static func available(_ folder: URL) -> Int64? {
    let values = try? folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
    return values?.volumeAvailableCapacityForImportantUsage
  }

  /// Whether [error], or an error under it, is a write that ran out of space.
  static func isNoSpace(_ error: Error?) -> Bool {
    var next = error.map { $0 as NSError }
    var depth = 0
    while let current = next, depth < 16 {
      if current.domain == AVFoundationErrorDomain && current.code == AVError.Code.diskFull.rawValue { return true }
      if current.domain == NSCocoaErrorDomain && current.code == NSFileWriteOutOfSpaceError { return true }
      if current.domain == NSPOSIXErrorDomain && current.code == Int(ENOSPC) { return true }
      next = current.userInfo[NSUnderlyingErrorKey] as? NSError
      depth += 1
    }
    return false
  }
}
