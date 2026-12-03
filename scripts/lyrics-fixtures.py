#!/usr/bin/env python3
"""Generate an original 233s tone carrying a documented provider lookup signature.

The audio is synthetic, not the named performance. This verifies metadata lookup
and player timing, never acoustic recognition or the correctness of a recording.
No provider lyric content is saved by this generator.
"""
import hashlib
import json
import math
import os
from pathlib import Path
import struct
import subprocess
import tempfile
import wave

ROOT = Path(__file__).resolve().parents[1]
OUT = Path('/tmp/slasher-lyrics-fixtures')


def run(*args):
    subprocess.run(['rtk', 'proxy', *map(str, args)], check=True, capture_output=True)


def main():
    OUT.mkdir(exist_ok=True)
    sdk = Path(os.environ.get('ANDROID_HOME', str(Path.home() / 'Android/Sdk')))
    lame = next((Path.home() / '.gradle/caches/modules-2/files-2.1/de.sciss/jump3r/1.0.5').rglob('jump3r-1.0.5.jar'))
    pcm = OUT / 'lyrics-tone.wav'
    with wave.open(str(pcm), 'wb') as stream:
        stream.setnchannels(2); stream.setsampwidth(2); stream.setframerate(44100)
        second = b''.join(struct.pack('<hh', int(3500*math.sin(2*math.pi*440*n/44100)),
                                      int(3500*math.sin(2*math.pi*660*n/44100))) for n in range(44100))
        for _ in range(233):
            stream.writeframesraw(second)
    with tempfile.TemporaryDirectory(prefix='slasher-lyrics-encode-') as temp:
        folder = Path(temp)
        helper = folder / 'LyricsTone.java'
        helper.write_text('''import com.slasher.app.Mp3Converter;import java.io.File;
public final class LyricsTone {public static void main(String[] a)throws Exception{
 Mp3Converter.convert(null,new File(a[0]),new File(a[1]),null);}}\n''')
        classpath = str(sdk/'platforms/android-34/android.jar')+':'+str(lame)
        run('javac', '-cp', classpath, '-d', folder,
            ROOT/'app/src/main/java/com/slasher/app/Mp3Converter.java', helper)
        raw = OUT/'lyrics-tone-raw.mp3'; raw.unlink(missing_ok=True)
        run('java', '-cp', str(folder)+':'+classpath, 'LyricsTone', pcm, raw)
    def frame(name, text):
        data = b'\1'+text.encode('utf-16')
        return name.encode('ascii')+struct.pack('>I',len(data))+b'\0\0'+data
    tags = b''.join(frame(name,text) for name,text in (
        ('TIT2','I Want to Live'),('TPE1','Borislav Slavov'),
        ('TALB',"Baldur's Gate 3 (Original Game Soundtrack)")))
    n=len(tags); header=bytes((n>>21&127,n>>14&127,n>>7&127,n&127))
    output=OUT/'lyrics-known.mp3'; output.write_bytes(b'ID3\3\0\0'+header+tags+raw.read_bytes())
    manifest={'syntheticAudio':True,'isNamedPerformance':False,'durationSeconds':233,
              'purpose':'Metadata-based provider lookup against the official documentation example; not acoustic matching',
              'metadata':{'title':'I Want to Live','artist':'Borislav Slavov',
                          'album':"Baldur's Gate 3 (Original Game Soundtrack)"},
              'bytes':output.stat().st_size,'sha256':hashlib.sha256(output.read_bytes()).hexdigest(),
              'copyrightLyricsStored':False}
    (OUT/'manifest.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
    pcm.unlink(missing_ok=True); raw.unlink(missing_ok=True)
    print(json.dumps(manifest,ensure_ascii=False,indent=2))


if __name__ == '__main__':
    main()
