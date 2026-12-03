// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
// The limits follow ITU-T H.264 Table A-1, as android/.../H264Level.kt (ported from
// v_video_compressor 3.0.1, Copyright (c) 2025 hatemragab, MIT license).
import Foundation

/// The lowest High level an H.264 stream needs. AVAssetWriter's own choice, with or without
/// AVVideoProfileLevelH264HighAutoLevel, declares 4.0 for 1080p60, which needs 4.2.
enum H264Level {
  private static let macroblock = 16

  /// VideoToolbox's High levels (`kVTProfileLevel_H264_High_*`): name, MaxFS, MaxMBPS.
  private static let limits: [(name: String, maxFrameSize: Int, maxMacroblockRate: Int)] = [
    ("H264_High_3_0", 1_620, 40_500),
    ("H264_High_3_1", 3_600, 108_000),
    ("H264_High_3_2", 5_120, 216_000),
    ("H264_High_4_0", 8_192, 245_760),
    ("H264_High_4_2", 8_704, 522_240),
    ("H264_High_5_0", 22_080, 589_824),
    ("H264_High_5_1", 36_864, 983_040),
    ("H264_High_5_2", 36_864, 2_073_600),
  ]

  /// The AVVideoProfileLevelKey value for a [width]x[height] stream at [frameRate]: the lowest
  /// High level covering it (3.0 at least), or nil past 5.2 or for a size or rate not positive.
  static func highProfileLevel(width: Int, height: Int, frameRate: Double) -> String? {
    guard width > 0, height > 0, frameRate > 0, frameRate.isFinite else { return nil }
    let widthMbs = (width + macroblock - 1) / macroblock
    let heightMbs = (height + macroblock - 1) / macroblock
    let frameSize = widthMbs * heightMbs
    let macroblockRate = Int((Double(frameSize) * frameRate).rounded(.up))
    return limits.first { limit in
      let maxDimension = Int((8.0 * Double(limit.maxFrameSize)).squareRoot())
      return frameSize <= limit.maxFrameSize && macroblockRate <= limit.maxMacroblockRate
        && widthMbs <= maxDimension && heightMbs <= maxDimension
    }?.name
  }
}
