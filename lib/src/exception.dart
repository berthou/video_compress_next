// Copyright 2026 Alexei Zalogin. Use of this source code is governed by the MIT license in the LICENSE file.
import 'package:flutter/services.dart';

/// Why an operation failed.
enum VideoCompressError {
  /// The file does not exist or cannot be opened.
  fileNotFound,

  /// The file is not a video the platform can decode, or the encoder cannot
  /// produce the requested format.
  unsupported,

  /// [CompressTask.cancel] was called.
  cancelled,

  /// Less than [CompressOptions.minFreeBytes] was free, or the device ran out
  /// of space while writing.
  noSpace,

  /// Anything else; see [VideoCompressException.message].
  failed,
}

/// What every call of the plugin throws when it fails.
class VideoCompressException implements Exception {
  const VideoCompressException(this.error, [this.message]);

  /// Converts an error from the platform side.
  factory VideoCompressException.fromPlatform(PlatformException e) {
    final error = switch (e.code) {
      'file_not_found' => VideoCompressError.fileNotFound,
      'unsupported' => VideoCompressError.unsupported,
      'cancelled' => VideoCompressError.cancelled,
      'no_space' => VideoCompressError.noSpace,
      _ => VideoCompressError.failed,
    };
    // An unknown code is itself the clue (a channel error, an engine that
    // went away), so it stays in the message.
    final message = error == VideoCompressError.failed && e.code != 'failed'
        ? '${e.code}: ${e.message}${e.details == null ? '' : ' (${e.details})'}'
        : e.message;
    return VideoCompressException(error, message);
  }

  /// Why it failed.
  final VideoCompressError error;

  /// Details for logs, in English.
  final String? message;

  @override
  String toString() => 'VideoCompressException(${error.name}: $message)';
}
