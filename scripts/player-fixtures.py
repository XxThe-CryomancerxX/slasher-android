#!/usr/bin/env python3
"""Create original long audio, embedded album art, and an Android MP4 generator.

Default mode never touches a device. --device explicitly generates/pulls the MP4
on the disposable emulator5556 after its owner grants an exclusive runtime slot.
"""
import argparse
import hashlib
import json
import math
import os
from pathlib import Path
import struct
import subprocess
import tempfile
import wave
import zlib

ROOT = Path(__file__).resolve().parents[1]


def run(*args, **kwargs):
    return subprocess.run(['rtk', 'proxy', *map(str, args)], check=True, **kwargs)


def png_cover():
    width = height = 400
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        for x in range(width):
            inside = 70 <= x < 330 and 70 <= y < 330
            bar = inside and abs(x - 200) < 40 + (y // 40 % 3) * 24
            rows.extend((245, 122, 62) if bar else (24, 89, 99) if inside else (13, 30, 34))
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b'')


def tag_mp3(audio, title, cover):
    def frame(name, data):
        return name.encode('ascii') + struct.pack('>I', len(data)) + b'\0\0' + data
    data = b''.join(frame(name, b'\1' + value.encode('utf-16')) for name, value in (
        ('TIT2', title), ('TPE1', 'Slasher QA'), ('TALB', 'Reprodução local')))
    data += frame('APIC', b'\0image/png\0\3\0' + cover)
    size = len(data)
    header = bytes((size >> 21 & 127, size >> 14 & 127, size >> 7 & 127, size & 127))
    return b'ID3\3\0\0' + header + data + audio


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path, default=Path('/tmp/slasher-player-fixtures'))
    parser.add_argument('--seconds', type=int, default=60)
    parser.add_argument('--device', action='store_true')
    args = parser.parse_args()
    if not 20 <= args.seconds <= 180:
        parser.error('--seconds must be20–180')
    output = args.output.resolve(); output.mkdir(parents=True, exist_ok=True)
    sdk = Path(os.environ.get('ANDROID_HOME', str(Path.home() / 'Android/Sdk')))
    android = sdk / 'platforms/android-34/android.jar'
    d8 = sdk / 'build-tools/34.0.0/d8'
    lame = next((Path.home() / '.gradle/caches/modules-2/files-2.1/de.sciss/jump3r/1.0.5').rglob('jump3r-1.0.5.jar'))
    cover = png_cover(); (output / 'album-cover.png').write_bytes(cover)
    pcm = output / 'fixture.wav'
    with wave.open(str(pcm), 'wb') as stream:
        stream.setnchannels(2); stream.setsampwidth(2); stream.setframerate(44100)
        second = b''.join(struct.pack('<hh', int(5000 * math.sin(2 * math.pi * 440 * n / 44100)),
                                      int(5000 * math.sin(2 * math.pi * 660 * n / 44100))) for n in range(44100))
        for _ in range(args.seconds):
            stream.writeframesraw(second)
    with tempfile.TemporaryDirectory(prefix='slasher-player-build-') as temp:
        folder = Path(temp); classes = folder / 'classes'; classes.mkdir()
        helper = folder / 'EncodePlayerAudio.java'
        helper.write_text('''import com.slasher.app.Mp3Converter; import java.io.File;
public final class EncodePlayerAudio { public static void main(String[] a)throws Exception {
 Mp3Converter.convert(null,new File(a[0]),new File(a[1]),null); }}\n''')
        classpath = str(android) + ':' + str(lame)
        run('javac', '-cp', classpath, '-d', classes,
            ROOT / 'app/src/main/java/com/slasher/app/Mp3Converter.java', helper)
        raw = output / 'raw-audio.mp3'; raw.unlink(missing_ok=True)
        run('java', '-cp', str(classes) + ':' + classpath, 'EncodePlayerAudio', pcm, raw)
        audio = raw.read_bytes()
        (output / 'player-audio-01.mp3').write_bytes(tag_mp3(audio, 'Maré de teste', cover))
        (output / 'player-audio-02.mp3').write_bytes(tag_mp3(audio, 'Segunda faixa', cover))
        # Fixture code is compiled independently, using only the real native muxer.
        native = folder / 'native'; native.mkdir()
        run('javac', '-source', '8', '-target', '8', '-cp', android, '-d', native,
            ROOT / 'scripts/player-smoke/AndroidPlayerFixtures.java',
            ROOT / 'app/src/main/java/com/slasher/app/Mp4Muxer.java')
        jar = output / 'AndroidPlayerFixtures.jar'; jar.unlink(missing_ok=True)
        run(d8, '--lib', android, '--min-api', '26', '--output', jar, *sorted(native.rglob('*.class')))
    manifest = {'generatedAt': __import__('datetime').datetime.now(__import__('datetime').timezone.utc).isoformat(),
                'durationSeconds': args.seconds, 'audioBitrateKbps': 320,
                'titles': ['Maré de teste', 'Segunda faixa'], 'artist': 'Slasher QA',
                'album': 'Reprodução local', 'artwork': '400x400 original geometric PNG',
                'video': '320x180 AVC24fps + stereoAAC128kbps', 'deviceGenerated': False}
    if args.device:
        command = ['adb', '-s', 'emulator-5556']
        result = run(*command, 'shell', 'getprop', 'ro.kernel.qemu', capture_output=True, text=True)
        assert result.stdout.strip() == '1', 'Only the disposable emulator is allowed'
        run(*command, 'push', output / 'AndroidPlayerFixtures.jar', '/data/local/tmp/slasher-player-fixtures.jar')
        result = run(*command, 'shell', 'CLASSPATH=/data/local/tmp/slasher-player-fixtures.jar', 'app_process',
                     '/system/bin', 'AndroidPlayerFixtures', '/data/local/tmp/slasher-player-fixtures', args.seconds,
                     capture_output=True, text=True)
        (output / 'native-generation.txt').write_text(result.stdout + result.stderr)
        run(*command, 'pull', '/data/local/tmp/slasher-player-fixtures/player-video.mp4', output / 'player-video.mp4')
        manifest['deviceGenerated'] = True
    manifest['files'] = {file.name: {'bytes': file.stat().st_size, 'sha256': hashlib.sha256(file.read_bytes()).hexdigest()}
                         for file in sorted(output.iterdir()) if file.name in ('player-audio-01.mp3', 'player-audio-02.mp3', 'player-video.mp4', 'album-cover.png', 'AndroidPlayerFixtures.jar')}
    (output / 'manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n')
    print(json.dumps(manifest, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
