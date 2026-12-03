// Runs on a device or emulator: flutter test integration_test -d <device>
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:video_compress_next/video_compress.dart' as compat;
import 'package:video_compress_next/video_compress_next.dart';

Future<String> sample(String name, {String prefix = 'it'}) async {
  final file = File(
    '${await VideoCompressor.cacheDirectory()}/${prefix}_$name',
  );
  final data = await rootBundle.load('assets/$name');
  await file.writeAsBytes(data.buffer.asUint8List(), flush: true);
  return file.path;
}

Future<(int, int)> jpegSize(Uint8List bytes) async {
  expect(bytes.take(2), [0xFF, 0xD8], reason: 'JPEG header');
  final codec = await ui.instantiateImageCodec(bytes);
  final image = (await codec.getNextFrame()).image;
  return (image.width, image.height);
}

/// The profile and level bytes of the first `avcC` box (ISO/IEC 14496-15): 100 is High, 42 is
/// level 4.2.
(int, int) avcProfileAndLevel(Uint8List bytes) {
  for (var i = 4; i + 8 < bytes.length; i++) {
    if (bytes[i] == 0x61 && bytes[i + 1] == 0x76 && bytes[i + 2] == 0x63 && bytes[i + 3] == 0x43) {
      return (bytes[i + 5], bytes[i + 7]);
    }
  }
  fail('no avcC box');
}

/// A long video served over HTTP (the Mac through `adb reverse`, or 10.0.2.2 from an emulator),
/// for the index-at-the-front check: --dart-define=LONG_VIDEO_URL=http://10.0.2.2:8765/long.mp4
const longVideoUrl = String.fromEnvironment('LONG_VIDEO_URL');

/// Whether the device's H.264 encoder has the High profile, as an iPhone's and a phone's hardware
/// encoder do; an Android emulator's software encoder has not (Baseline and Main only), and its
/// outputs keep the encoder's profile: --dart-define=AVC_HIGH=false
const avcHigh = bool.fromEnvironment('AVC_HIGH', defaultValue: true);

/// The top-level box types of an MP4 file, in order.
List<String> topLevelBoxes(File file) {
  final raf = file.openSync();
  final boxes = <String>[];
  try {
    var offset = 0;
    final length = raf.lengthSync();
    while (offset + 8 <= length) {
      raf.setPositionSync(offset);
      final header = raf.readSync(16);
      final data = ByteData.sublistView(header);
      var size = data.getUint32(0);
      boxes.add(String.fromCharCodes(header.sublist(4, 8)));
      if (size == 1) size = data.getUint64(8);
      if (size == 0) break;
      offset += size;
    }
  } finally {
    raf.closeSync();
  }
  return boxes;
}

/// A video recorded on the device, for a run on a real phone:
/// --dart-define=REAL_VIDEO=/path/on/device.mp4
const realVideo = String.fromEnvironment('REAL_VIDEO');

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  late String landscape;
  late String portrait;
  late String voice;

  setUpAll(() async {
    await VideoCompressor.deleteAllCache();
    landscape = await sample('landscape.mp4');
    portrait = await sample('portrait.mp4');
    voice = await sample('voice16k.mp4');
  });

  testWidgets('reads media info', (_) async {
    final info = await VideoCompressor.getMediaInfo(landscape);
    expect((info.width, info.height, info.rotation), (1920, 1080, 0));
    expect(info.duration.inMilliseconds, closeTo(2000, 100));
    expect(info.frameRate, closeTo(60, 1));
    expect(info.hasAudio, isTrue);
    expect(info.videoMimeType, 'video/avc');
    expect(info.title, 'Landscape sample');

    final rotated = await VideoCompressor.getMediaInfo(portrait);
    expect(rotated.rotation % 180, 90);
    expect(
      (rotated.width, rotated.height),
      (720, 1280),
      reason: 'displayed size, after rotation',
    );
  });

  testWidgets('compresses 1080p60 to a smaller, readable 720p30 file', (
    _,
  ) async {
    final source = await VideoCompressor.getMediaInfo(landscape);
    final watch = Stopwatch()..start();
    final task = VideoCompressor.compress(landscape);
    final progress = <double>[];
    task.progress.listen(progress.add);
    final result = await task.result;
    debugPrint(
      'MEASURE ${source.fileSize} -> ${result.fileSize} bytes, '
      '${result.width}x${result.height}, ${result.frameRate?.toStringAsFixed(1)} fps, '
      '${result.bitrate} bps, ${watch.elapsedMilliseconds} ms, ${progress.length} progress events',
    );

    expect(File(result.path).existsSync(), isTrue);
    // Hardware encoders overshoot the requested bitrate on this noisy clip
    // (MediaTek: 4.9 Mbps for 2.8 requested), so only ask for less than the source.
    expect(result.fileSize, lessThan(source.fileSize));
    expect(result.bitrate, lessThan(source.bitrate!));
    expect((result.width, result.height), (1280, 720));
    expect(result.frameRate, lessThan(31));
    expect(result.duration.inMilliseconds, closeTo(2000, 200));
    expect(result.hasAudio, isTrue);
    expect(result.videoMimeType, 'video/avc');
    expect(progress.last, 1.0);
    for (var i = 1; i < progress.length; i++) {
      expect(progress[i], greaterThan(progress[i - 1]));
    }
    // The output decodes: a frame from the middle comes back as a 1280x720 JPEG.
    final frame = await VideoCompressor.getThumbnail(
      result.path,
      position: const Duration(milliseconds: 1000),
    );
    expect(await jpegSize(frame), (1280, 720));
  });

  testWidgets('an H.264 output declares High at the level its size and rate need', (
    _,
  ) async {
    final info = await VideoCompressor.compress(
      landscape,
      options: const CompressOptions(
        maxShortSide: null,
        maxFrameRate: null,
        videoBitrate: 8000000,
      ),
    ).result;
    expect((info.width, info.height), (1920, 1080));
    final (profile, level) = avcProfileAndLevel(File(info.path).readAsBytesSync());
    expect(profile, 100, reason: 'High');
    expect(level, 42, reason: '1080p60 needs level 4.2');
  }, skip: !avcHigh);

  testWidgets(
    'a 10 minute output keeps its index at the front',
    (_) async {
      final source = File('${await VideoCompressor.cacheDirectory()}/it_long.mp4');
      final client = HttpClient();
      try {
        final response = await (await client.getUrl(Uri.parse(longVideoUrl))).close();
        await response.pipe(source.openWrite());
      } finally {
        client.close();
      }
      final info = await VideoCompressor.compress(
        source.path,
        options: const CompressOptions(maxShortSide: null, videoBitrate: 1000000),
      ).result;
      expect(info.duration.inMinutes, 10);
      final boxes = topLevelBoxes(File(info.path));
      expect(boxes.indexOf('moov'), lessThan(boxes.indexOf('mdat')), reason: '$boxes');
    },
    skip: longVideoUrl.isEmpty,
    timeout: const Timeout(Duration(minutes: 20)),
  );

  testWidgets('keeps a rotated portrait video portrait', (_) async {
    final result = await VideoCompressor.compress(
      portrait,
      options: const CompressOptions(maxShortSide: 480),
    ).result;
    expect((result.width, result.height), (480, 854));
    final frame = await VideoCompressor.getThumbnail(result.path);
    final (w, h) = await jpegSize(frame);
    expect(w, lessThan(h));
  });

  testWidgets('trims and drops audio', (_) async {
    final result = await VideoCompressor.compress(
      landscape,
      options: const CompressOptions(
        maxShortSide: 360,
        includeAudio: false,
        trimStart: Duration(milliseconds: 500),
        trimEnd: Duration(milliseconds: 1800),
      ),
    ).result;
    expect((result.width, result.height), (640, 360));
    expect(result.hasAudio, isFalse);
    expect(result.duration.inMilliseconds, closeTo(1300, 150));
  });

  testWidgets('HEVC, or the closest codec the device has', (_) async {
    final source = await VideoCompressor.getMediaInfo(landscape);
    final result = await VideoCompressor.compress(
      landscape,
      options: const CompressOptions(codec: VideoCodec.hevc, maxShortSide: 480),
    ).result;
    expect(result.videoMimeType, anyOf('video/hevc', 'video/avc'));
    expect(result.fileSize, lessThan(source.fileSize));
  });

  testWidgets('cancel right after the start stops cleanly', (_) async {
    final out = '${await VideoCompressor.cacheDirectory()}/cancelled_early.mp4';
    final task = VideoCompressor.compress(
      landscape,
      options: CompressOptions(outputPath: out),
    );
    final cancelled = expectLater(
      task.result,
      throwsA(
        isA<VideoCompressException>().having(
          (e) => e.error,
          'error',
          VideoCompressError.cancelled,
        ),
      ),
    );
    await task.cancel();
    await cancelled;
    expect(File(out).existsSync(), isFalse);
    expect(File('$out.part.mp4').existsSync(), isFalse);
  });

  testWidgets(
    'cancel during the work either stops it or comes too late, never half-way',
    (_) async {
      final out = '${await VideoCompressor.cacheDirectory()}/cancelled_mid.mp4';
      final task = VideoCompressor.compress(
        landscape,
        options: CompressOptions(
          maxShortSide: null,
          maxFrameRate: null,
          outputPath: out,
        ),
      );
      final outcome = task.result.then<Object>(
        (info) => info,
        onError: (Object e) => e,
      );
      // On a fast device the task may finish before any progress event.
      await task.progress.first.catchError(
        (_) => 1.0,
        test: (e) => e is StateError,
      );
      await task.cancel();
      final result = await outcome;
      if (result is VideoInfo) {
        expect(File(out).existsSync(), isTrue);
      } else {
        expect(
          result,
          isA<VideoCompressException>().having(
            (e) => e.error,
            'error',
            VideoCompressError.cancelled,
          ),
        );
        expect(File(out).existsSync(), isFalse);
      }
      expect(File('$out.part.mp4').existsSync(), isFalse);
    },
  );

  testWidgets('a frame rate cap that does not divide the source (30 to 24 fps)', (
    _,
  ) async {
    final result = await VideoCompressor.compress(
      portrait,
      options: const CompressOptions(maxFrameRate: 24),
    ).result;
    // Media3 drops frames only from about 1.5 times the cap (see maxFrameRate).
    expect(
      result.frameRate,
      Platform.isIOS ? closeTo(24, 1.5) : lessThanOrEqualTo(30.5),
    );
    expect(result.duration.inMilliseconds, closeTo(1500, 150));
  });

  testWidgets('a voice recording with 16 kHz mono audio keeps its sound', (
    _,
  ) async {
    final source = await VideoCompressor.getMediaInfo(voice);
    expect(source.hasAudio, isTrue);
    final result = await VideoCompressor.compress(voice).result;
    expect(result.hasAudio, isTrue);
    expect(result.duration.inMilliseconds, closeTo(1000, 150));
  });

  testWidgets('a missing file fails with fileNotFound', (_) async {
    await expectLater(
      VideoCompressor.compress('/no/such/video.mp4').result,
      throwsA(
        isA<VideoCompressException>().having(
          (e) => e.error,
          'error',
          VideoCompressError.fileNotFound,
        ),
      ),
    );
  });

  testWidgets('video_compress API works the same way', (_) async {
    final copy = await sample('landscape.mp4', prefix: 'compat');
    final progress = <double>[];
    final subscription = compat.VideoCompress.compressProgress$.subscribe(
      progress.add,
    );
    final info = await compat.VideoCompress.compressVideo(
      copy,
      quality: compat.VideoQuality.LowQuality,
      deleteOrigin: true,
    );
    subscription.unsubscribe();

    expect(info, isNotNull);
    expect((info!.width, info.height), (640, 360));
    expect(info.isCancel, isFalse);
    expect(info.file!.existsSync(), isTrue);
    expect(info.duration, closeTo(2000, 200));
    expect(File(copy).existsSync(), isFalse, reason: 'deleteOrigin');
    expect(progress, isNotEmpty);
    expect(progress.last, 100.0);

    final thumb = await compat.VideoCompress.getFileThumbnail(
      info.path!,
      quality: 80,
    );
    expect(thumb.existsSync(), isTrue);
    expect(await jpegSize(thumb.readAsBytesSync()), (512, 288));

    final media = await compat.VideoCompress.getMediaInfo(landscape);
    expect(
      (media.width, media.height, media.filesize),
      (1920, 1080, File(landscape).lengthSync()),
    );
  });

  testWidgets('compresses a real camera video (REAL_VIDEO)', (_) async {
    final source = await VideoCompressor.getMediaInfo(realVideo);
    debugPrint('REAL source $source');
    for (final codec in VideoCodec.values) {
      final watch = Stopwatch()..start();
      final result = await VideoCompressor.compress(
        realVideo,
        options: CompressOptions(codec: codec),
      ).result;
      debugPrint(
        'REAL ${codec.name} in ${watch.elapsedMilliseconds} ms: $result',
      );
      expect(result.fileSize, lessThan(source.fileSize));
      expect(result.width < result.height, source.width < source.height);
      expect(
        result.duration.inMilliseconds,
        closeTo(source.duration.inMilliseconds, 300),
      );
      final (w, h) = await jpegSize(
        await VideoCompressor.getThumbnail(result.path, maxSide: 512),
      );
      expect(w < h, source.width < source.height);
      await File(result.path).delete();
    }
  }, skip: realVideo.isEmpty);

  // Last: it removes the samples the other tests use.
  testWidgets('deleteAllCache empties the cache folder', (_) async {
    expect(await compat.VideoCompress.deleteAllCache(), isTrue);
    expect(
      Directory(await VideoCompressor.cacheDirectory()).listSync(),
      isEmpty,
    );
  });
}
