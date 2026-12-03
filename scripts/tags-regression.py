#!/usr/bin/env python3
"""Verify ID3 cover/title writing preserves real MPEG bytes; requires generated player fixtures."""
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
from mutagen.id3 import ID3

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/com/slasher/app/Mp3Tags.java'
FIXTURE = Path('/tmp/slasher-player-fixtures/raw-audio.mp3')


def run(*args):
    return subprocess.run(['rtk', 'proxy', *map(str, args)], check=True, text=True, capture_output=True).stdout


def payload(path):
    data = path.read_bytes()
    if data[:3] == b'ID3':
        size = sum((data[6 + i] & 127) << (21 - i * 7) for i in range(4))
        return data[10 + size:]
    return data


def main():
    assert FIXTURE.is_file(), 'Generate scripts/player-fixtures.py first'
    checks = []
    def check(value, name):
        assert value, name
        checks.append(name)
    with tempfile.TemporaryDirectory(prefix='slasher-tags-') as directory:
        base = Path(directory)
        helper = base / 'TagsSmoke.java'
        helper.write_text('''import com.slasher.app.Mp3Tags;
import java.io.*;import java.nio.file.*;import java.awt.image.BufferedImage;import javax.imageio.ImageIO;
public final class TagsSmoke { public static void main(String[] a)throws Exception{
File f=new File(a[1]);
if(a[0].equals("image")){BufferedImage b=new BufferedImage(80,80,BufferedImage.TYPE_INT_RGB);for(int y=0;y<80;y++)for(int x=0;x<80;x++)b.setRGB(x,y,((x/20+y/20)%2==0)?0xE55D38:0x17393E);ImageIO.write(b,"jpg",f);return;}
byte[] cover=Files.readAllBytes(Paths.get(a[2]));
if(a[0].equals("cancel")){Thread.currentThread().interrupt();try{Mp3Tags.write(f,"Canceled","QA",cover);throw new AssertionError("Cancellation ignored");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}return;}
if(a[0].equals("guard-copy")||a[0].equals("guard-publish")){int[] calls={0};boolean publish=a[0].equals("guard-publish");try{Mp3Tags.write(f,"Canceled","QA",cover,()->{calls[0]++;if(publish?new File(f.getPath()+".id3").length()>=f.length():calls[0]>=3)throw new java.util.concurrent.CancellationException("Stale task");});throw new AssertionError("Task guard ignored");}catch(java.util.concurrent.CancellationException expected){}return;}
if(a[0].equals("invalid")){try{Mp3Tags.write(f,"Invalid","QA",cover);throw new AssertionError("Invalid tag accepted");}catch(IOException expected){}return;}
Mp3Tags.write(f,a[3],a[4],a[0].equals("empty")?null:cover);
}}''')
        run('javac', '--release', '17', '-d', base, SOURCE, helper)
        cover = base / 'cover.jpg'
        run('java', '-Djava.awt.headless=true', '-cp', base, 'TagsSmoke', 'image', cover)
        original = payload(FIXTURE)
        tagged = base / 'tagged.mp3'
        shutil.copyfile(FIXTURE, tagged)
        run('java', '-cp', base, 'TagsSmoke', 'write', tagged, cover, 'Maré 🎵 — teste', 'Slasher QA')
        tags = ID3(tagged)
        check(str(tags['TIT2']) == 'Maré 🎵 — teste', 'Unicode title survives ID3v2.3')
        check(str(tags['TPE1']) == 'Slasher QA', 'Artist preserved')
        pictures = tags.getall('APIC')
        check(len(pictures) == 1 and pictures[0].type == 3, 'Exactly one front-cover APIC')
        check(pictures[0].mime == 'image/jpeg', 'JPEG MIME retained')
        check(pictures[0].data == cover.read_bytes(), 'Exact supplied cover bytes embedded')
        check(payload(tagged) == original, 'All MPEG bytes identical after adding cover')
        run('java', '-cp', base, 'TagsSmoke', 'write', tagged, cover, 'Outro título', 'Outro artista')
        check(str(ID3(tagged)['TIT2']) == 'Outro título', 'Metadata replacement updates title')
        check(len(ID3(tagged).getall('APIC')) == 1, 'Rewriting does not duplicate pictures/tags')
        check(payload(tagged) == original, 'MPEG bytes identical after replacing existing tag')
        canceled = base / 'canceled.mp3'
        shutil.copyfile(FIXTURE, canceled)
        before = canceled.read_bytes()
        run('java', '-cp', base, 'TagsSmoke', 'cancel', canceled, cover)
        check(canceled.read_bytes() == before, 'Cancellation cannot replace original file')
        check(not Path(str(canceled) + '.id3').exists(), 'Cancellation cleans private tag file')
        for mode, stage in [('guard-copy', 'copying MPEG frames'), ('guard-publish', 'publishing tagged file')]:
            guarded = base / (mode + '.mp3')
            shutil.copyfile(FIXTURE, guarded)
            before = guarded.read_bytes()
            run('java', '-cp', base, 'TagsSmoke', mode, guarded, cover)
            check(guarded.read_bytes() == before, 'Stale task cannot replace original while ' + stage)
            check(not Path(str(guarded) + '.id3').exists(), 'Stale task cleans private tag file while ' + stage)
        invalid = base / 'invalid.mp3'
        invalid.write_bytes(b'ID3\x03\x00\x00\x7f\x7f\x7f\x7f' + b'bad')
        before = invalid.read_bytes()
        run('java', '-cp', base, 'TagsSmoke', 'invalid', invalid, cover)
        check(invalid.read_bytes() == before, 'Malformed tag cannot damage original file')
        check(not Path(str(invalid) + '.id3').exists(), 'Malformed tag cleans private file')
        empty = base / 'empty.mp3'
        shutil.copyfile(FIXTURE, empty)
        run('java', '-cp', base, 'TagsSmoke', 'empty', empty, cover, '', '')
        check(empty.read_bytes() == FIXTURE.read_bytes(), 'No metadata is a byte-preserving no-op')
        decode = base / 'decode'
        decode.mkdir()
        shutil.copyfile(tagged, decode / 'tagged.mp3')
        independent = run('python3', ROOT / 'scripts/mp3-verify.py', decode, '--pattern', 'tagged.mp3', '--expected-count', '1', '--expected-bitrate', '320', '--min-duration', '59', '--max-duration', '61')
        decoded = json.loads((decode / 'independent-decode-results.json').read_text())[0]
        check(decoded['result'] == 'PASS', 'Independent libmpg123 decodes real audible 320 kbps output')
        report = {'result': 'PASS', 'checks': checks, 'assertions': len(checks), 'sourceSha256': hashlib.sha256(SOURCE.read_bytes()).hexdigest(), 'mpegSha256': hashlib.sha256(original).hexdigest(), 'independentDecode': decoded}
        (ROOT / 'qa/tags-regression-0.7.0.json').write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n')
        print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
