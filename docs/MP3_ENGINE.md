# Slasher local MP3 engine

Slasher converts audio locally. It does not rename an M4A/WebM file to `.mp3`,
send the media to a conversion website, or reuse a Snaptube native library.

## Pipeline

1. Download an actual audio source file through the normal queue.
2. `MediaExtractor` chooses its first audio track. `MediaCodec` decodes it to
   interleaved PCM using the codecs available on the device.
3. The Java LAME port jump3r encodes PCM into MPEG Layer III frames at 320 kbps
   CBR. Mono remains mono; stereo uses joint stereo. Output is 48 kHz for a
   48 kHz input and 44.1 kHz otherwise, with LAME doing any required resampling.
4. Flush the encoder, sync the output and verify a real MP3 frame header before
   marking the conversion complete. The caller then publishes the finished file.

Ordinary RIFF/WAVE PCM files use a small independent PCM reader and the same
encoder, without needing an Android codec. Signed 16/24/32-bit PCM, unsigned
8-bit PCM and 32-bit float WAV are supported. Source and destination must differ.
Nonempty existing destinations are rejected. The original input is retained on
failure; only incomplete output is removed. Interruption is checked between
codec operations and encoding chunks.

No Snaptube code or assets are used. Separate static investigation found evidence
that Snaptube has a local AAC/M4A-to-MP3 path using Shine-family symbols; that is
architectural evidence, not proof of every runtime path. Slasher independently
uses the same broad decode-then-encode approach with a different public encoder.
It does not claim identical encoded bytes, quality tuning or internal behavior.

## Public dependency

- Gradle: `implementation 'de.sciss:jump3r:1.0.5'`, from Maven Central.
- [Published POM](https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5.pom)
  declares LGPL-2.1-or-later, the upstream LAME project and Java-port contributors.
- [Published source JAR](https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5-sources.jar)
  contains the exact encoder source used by that artifact.
- [Core encoder API](https://javadoc.io/static/de.sciss/jump3r/1.0.5/de/sciss/jump3r/mp3/Lame.html).

The converter calls core `de.sciss.jump3r.mp3.Lame` directly. It never loads the
desktop `lowlevel.LameEncoder` wrapper, which uses `javax.sound.sampled` and is
unsuitable for Android. A `jdeps` inspection of the exact JAR found desktop
dependencies only in that unused wrapper and the unused command-line `Main`.
The called core encoder/MPG classes use Java-base APIs. There is no JNI, native
ABI dependency, NDK requirement or FFmpeg runtime in this implementation.

The source JAR and POM are retained in `third_party/source/`, the license in
`third_party/licenses/`, and the artifact hashes in
`third_party/jump3r-DEPENDENCY.json`. They are included in the source distribution;
the APK also carries the license and attribution notices.

## API and integration contract

`Mp3Converter.convert(Context, File input, File output, Progress)` runs entirely
on the calling thread and must be invoked from a background worker/job, never a
UI/JavaScript bridge thread that needs to stay responsive. `Progress.onProgress`
is also invoked on that worker. Progress is monotonic in tested cases; it reaches
100 only after a flushed and checked output. Unknown source duration stays at
zero until completion rather than inventing a percentage.

Use a fresh `.part` destination and rename it atomically into the final download
name only after success. Preserve the downloaded source for retry until success.
An interrupted thread throws `InterruptedIOException`; conversion failure must
remain a failed/canceled task, not a successful download. Imported files or other
user media must not be deleted by conversion cleanup.

The decoder accepts whichever first audio track Android can actually decode.
Unsupported codecs, missing tracks, more than two channels, invalid sample rates
and a stalled decoder produce errors. There is no DRM decryption, login, access
restriction bypass, multichannel downmix, metadata/artwork editor or promise that
converting a low-bitrate source improves its quality. Output currently omits ID3
and gapless/Xing metadata; normal MP3 encoder padding remains at the boundaries.

## Checks actually performed

Version 0.4.0 uses 320 kbps CBR and LAME quality 0. The current host suite passes
eleven conversion/error checks and six independent 320 kbps decoder checks in
`qa/mp3-0.4.0/host-320/`. The historical 0.2.0 measurements below used 160 kbps;
those original reports remain unchanged. For the updated APK checks, see
`qa/VALIDATION-0.4.0.md`. Decoder script `--expected-bitrate 160` can still verify
the historical fixtures; its default is now 320.

Java compilation passed using JDK 17, Android SDK 34 and the exact jump3r 1.0.5
JAR. D8 also produced a standalone minSdk-26 test DEX from the actual converter
and dependency, without native libraries.

The host test `scripts/mp3-smoke/Mp3Smoke.java` uses the converter's public API
with generated two-second WAV fixtures. All six conversion cases passed:

| PCM input | MP3 output independently decoded by libmpg123 |
|---|---|
| 16 kHz signed 16-bit mono | 44.1 kHz mono, 160 kbps, 2.0376 s |
| 44.1 kHz signed 16-bit stereo | 44.1 kHz stereo, 160 kbps, 2.0376 s |
| 48 kHz signed 16-bit stereo | 48 kHz stereo, 160 kbps, 2.0400 s |
| 48 kHz 32-bit float mono | 48 kHz mono, 160 kbps, 2.0400 s |
| 44.1 kHz signed 24-bit stereo | 44.1 kHz stereo, 160 kbps, 2.0376 s |
| 48 kHz signed 32-bit mono | 48 kHz mono, 160 kbps, 2.0400 s |

`scripts/mp3-verify.py` decoded every resulting MP3 with the separately installed
`libmpg123.so.0`, checked non-silence, duration, channels/sample rate and MPEG
Layer III/160 kbps header fields. Thus these checks establish real encoded MP3
data, not an extension or MIME-label substitution. Cancellation before work,
cancellation during encoding, malformed partial-PCM cleanup, source/output
separation and preservation of a nonempty existing output also passed. Together
the host harness has eleven conversion/error checks, plus six independent
decoder checks. The WAV reader uses internal PCM identifiers so its 24/32-bit
support does not require Android 12. MediaCodec's API 31 PCM constants are used
only behind an API-level guard. Final host decoder results are in
`qa/mp3-0.2.0/host-compatibility/independent-decode-results.json`.

The host tests do not exercise Android `MediaCodec`. For that path,
`scripts/mp3-smoke/AndroidMp3Smoke.java` generates its own stereo AAC-LC/M4A fixture
with Android MediaCodec/MediaMuxer, converts it using the actual converter, and
asserts that Android MediaExtractor recognizes `audio/mpeg`, 44.1 kHz and stereo.
The standalone DEX was run on the isolated API 34 emulator. Its final result is
recorded in `qa/native-mp3-final-0.2.0.txt`, with an independent decode in
`qa/mp3-0.2.0/final-native/independent-decode-results.json`. This exercises Android
MediaCodec; it does not establish compatibility with every device's codecs.

## Repeating the Android round trip

After compiling the converter and test classes against Android SDK 34 and
jump3r, use D8 with `--min-api 26` to produce the test DEX JAR. On the isolated
test emulator, push it and invoke:

```sh
adb -s emulator-5556 push android-smoke.jar /data/local/tmp/slasher-mp3-smoke.jar
adb -s emulator-5556 shell 'CLASSPATH=/data/local/tmp/slasher-mp3-smoke.jar app_process /system/bin AndroidMp3Smoke /data/local/tmp/slasher-mp3-test'
adb -s emulator-5556 pull /data/local/tmp/slasher-mp3-test/aac-roundtrip.mp3 /tmp/slasher-mp3/native-output/
python3 scripts/mp3-verify.py /tmp/slasher-mp3/native-output --pattern aac-roundtrip.mp3 --expected-count 1
```

This generates new test audio; it does not read a personal device library, change
application data or require recording/microphone permission.
