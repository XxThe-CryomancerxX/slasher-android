#!/usr/bin/env python3
"""Native player QA on the disposable emulator; requires an exclusive runtime slot.

Prepare original fixtures with player-fixtures.py --device, then run --run.
Only the initial library/open action uses the main WebView bridge. All playback
controls and observations use real Android accessibility views and input events.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
DEVICE = 'emulator-5556'
PACKAGE = 'com.slasher.app'
APP_DOWNLOADS = '/sdcard/Android/data/com.slasher.app/files/Download/'
VERSION = os.environ.get('SLASHER_EXPECTED_VERSION') or re.search(r"versionName '([^']+)'", (ROOT / 'app/build.gradle').read_text()).group(1)
BRIDGE_JS = '''import {forward,connect} from './scripts/android-cdp.mjs';
forward();const app=await connect();try{const request=JSON.parse(process.argv[1]);
if(request.action==='state')console.log(JSON.stringify(await app.state()));
else if(request.action==='open'){await app.invoke('open',request.uri);console.log(JSON.stringify({ok:true}));}
else if(request.action==='settings'){await app.invoke('saveSettings',JSON.stringify(request.settings));console.log(JSON.stringify({ok:true}));}
}finally{app.close();}'''


def command(*args, text=True, timeout=40):
    result = subprocess.run(['rtk', 'proxy', *map(str, args)], cwd=ROOT,
                            capture_output=True, text=text, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f'Command failed: {args[:3]}: {result.stderr!r} {result.stdout!r}')
    return result.stdout


def adb(*args, **kwargs):
    return command('adb', '-s', DEVICE, *args, **kwargs)


def bridge(action, **kwargs):
    return json.loads(command('node', '--input-type=module', '-e', BRIDGE_JS,
                              json.dumps({'action': action, **kwargs}), timeout=45))


def until(check, label, timeout=30):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        value = check()
        if isinstance(value, ET.Element) or value:
            return value
        time.sleep(.25)
    raise AssertionError('Timed out: ' + label)


def hierarchy():
    adb('shell', 'CLASSPATH=/data/local/tmp/slasher-player-snapshot.jar:/system/framework/uiautomator.jar',
        'app_process', '/system/bin', 'PlayerUiSnapshot', '/data/local/tmp/slasher-player-ui.xml', timeout=20)
    xml = adb('exec-out', 'cat', '/data/local/tmp/slasher-player-ui.xml')
    root = ET.fromstring(xml)
    # Android's one-time immersive-mode tutorial is a system overlay, not the
    # player. Dismiss it through its real native button before reading controls.
    if any(node.get('resource-id') == 'android:id/immersive_cling_title' for node in root.iter('node')):
        okay = next(node for node in root.iter('node') if node.get('resource-id') == 'android:id/ok')
        tap_node(okay)
        return hierarchy()
    return root


def views(root=None):
    return list((root if root is not None else hierarchy()).iter('node'))


def view(name, root=None):
    supplied = root is not None
    root = root if supplied else hierarchy()
    found = next((node for node in views(root) if node.get('resource-id') == PACKAGE + ':id/player_' + name), None)
    if found is None and not supplied:
        reveal = next((node for node in views(root) if node.get('content-desc') == 'Mostrar controles de vídeo'), None)
        if reveal is not None:
            tap_node(reveal)
            found = next((node for node in views() if node.get('resource-id') == PACKAGE + ':id/player_' + name), None)
    return found


def required(name, root=None):
    node = view(name, root)
    assert node is not None, 'Visible native view: ' + name
    return node


def bounds(node):
    values = list(map(int, re.findall(r'\d+', node.get('bounds', ''))))
    assert len(values) == 4 and values[2] > values[0] and values[3] > values[1], 'Nonempty native view bounds'
    return values


def tap_node(node):
    assert node.get('enabled') != 'false', 'Enabled native control: ' + str(node.attrib)
    x1, y1, x2, y2 = bounds(node)
    adb('shell', 'input', 'tap', (x1+x2)//2, (y1+y2)//2)


def tap(name):
    node = view(name)
    if node is None:
        root = hierarchy(); surface = view('surface', root)
        if surface is None:
            surface = view('root', root)
        assert surface is not None, 'Player surface available to reveal controls'
        tap_node(surface); node = required(name)
    tap_node(node)


def tap_label(label, partial=False, scroll=False):
    def find():
        root = hierarchy()
        for node in views(root):
            candidates = (node.get('text', ''), node.get('content-desc', ''))
            if any((label in value if partial else label == value) for value in candidates):
                return node
        if scroll:
            listing = next((node for node in views(root) if node.get('scrollable') == 'true'), None)
            if listing is not None:
                x1,y1,x2,y2 = bounds(listing)
                adb('shell','input','swipe',(x1+x2)//2,y2-30,(x1+x2)//2,y1+30,'250')
        return None
    tap_node(until(find, 'Native menu option ' + label))


def description(name, root=None):
    node = required(name, root)
    return node.get('content-desc') or node.get('text') or ''


def seconds(name='position', root=None):
    value = description(name, root)
    match = re.search(r'(\d+:\d{2}(?::\d{2})?)', value)
    assert match, 'Accessible time value: ' + value
    result = 0
    for part in match.group(1).split(':'):
        result = result*60 + int(part)
    return result


def set_playing(playing):
    wanted = 'Pausar' if playing else 'Reproduzir'
    current = description('play_pause')
    if current != wanted:
        assert current in ('Reproduzir', 'Pausar'), current
        tap('play_pause')
    until(lambda: description('play_pause') == wanted, 'Playback intent ' + wanted)


def seek_fraction(fraction):
    x1, y1, x2, y2 = bounds(required('seek'))
    # SeekBar reserves half the thumb width at each end.
    margin = min(16, (x2-x1)//10)
    x = round(x1 + margin + (x2-x1-2*margin)*fraction)
    adb('shell', 'input', 'tap', x, (y1+y2)//2)
    time.sleep(.4)


def portrait():
    adb('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0')
    adb('shell', 'settings', 'put', 'system', 'user_rotation', '0')
    time.sleep(.5)


def landscape():
    adb('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0')
    adb('shell', 'settings', 'put', 'system', 'user_rotation', '1')
    time.sleep(.5)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--run', action='store_true', help='explicit exclusive emulator runtime slot')
    parser.add_argument('--fixtures', type=Path, default=Path('/tmp/slasher-player-fixtures'))
    args = parser.parse_args()
    if not args.run:
        parser.error('No device actions performed. Run with --run only in the assigned emulator slot.')
    assert adb('shell', 'getprop', 'ro.kernel.qemu').strip() == '1', 'Disposable emulator only'
    adb('shell','am','start','--activity-clear-top','-n',PACKAGE+'/.MainActivity')
    # A moving progress label prevents the stock CLI dump from reaching idle.
    # This shell-only helper reads actual accessibility state without that wait.
    sdk = Path(os.environ.get('ANDROID_HOME', str(Path.home()/'Android/Sdk')))
    helper = Path('/tmp/slasher-player-ui-helper'); helper.mkdir(exist_ok=True)
    command('javac','-source','8','-target','8','-cp',sdk/'platforms/android-34/android.jar','-d',helper,ROOT/'scripts/player-smoke/PlayerUiSnapshot.java')
    command(sdk/'build-tools/34.0.0/d8','--lib',sdk/'platforms/android-34/android.jar','--min-api','26','--output',helper/'snapshot.jar',helper/'PlayerUiSnapshot.class')
    adb('push',helper/'snapshot.jar','/data/local/tmp/slasher-player-snapshot.jar')
    fixtures = args.fixtures.resolve()
    for name in ('player-audio-01.mp3', 'player-audio-02.mp3', 'player-video.mp4', 'manifest.json'):
        assert (fixtures / name).is_file(), 'Generated fixture required: ' + name
    output = ROOT / 'qa'; output.mkdir(exist_ok=True)
    checks, evidence = [], {}
    def passed(name):
        checks.append({'name': name, 'result': 'PASS'}); print('PASS', name, flush=True)
    def capture(name):
        (output / f'release-{VERSION}-player-{name}.png').write_bytes(adb('exec-out', 'screencap', '-p', text=False))
        (output / f'player-{VERSION}-{name}.xml').write_bytes(ET.tostring(hierarchy(), encoding='utf-8'))
    def foreground(component):
        return any(component in line for line in adb('shell', 'dumpsys', 'activity', 'activities').splitlines() if 'mResumedActivity' in line or 'topResumedActivity' in line)
    def open_item(item):
        bridge('open', uri=item['uri'])
        until(lambda: foreground('.PlayerActivity'), 'Player activity')
        until(lambda: view('play_pause') is not None and seconds('duration') >= 20, 'Actual media prepared', 40)
    def close_player():
        adb('shell', 'input', 'keyevent', '4')
        until(lambda: foreground('.MainActivity'), 'Back returns to main activity')
    rotation = {key: adb('shell', 'settings', 'get', 'system', key).strip() for key in ('accelerometer_rotation', 'user_rotation')}
    second_path = APP_DOWNLOADS + 'player-audio-02.mp3'
    hidden_second = APP_DOWNLOADS + '.player-qa-removed-audio.mp3'
    removed = False
    try:
        apk = ROOT / 'app/build/outputs/apk/release/app-release.apk'
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        installed = adb('shell', 'pm', 'path', PACKAGE).strip().removeprefix('package:')
        assert hashlib.sha256(adb('exec-out', 'cat', installed, text=False)).hexdigest() == digest
        flags = next(line for line in adb('shell', 'dumpsys', 'package', PACKAGE).splitlines() if re.match(r'\s*flags=\[', line))
        assert 'DEBUGGABLE' not in flags, 'Release build only'
        initial_pid = adb('shell', 'pidof', PACKAGE).strip()
        assert initial_pid.isdigit()
        for name in ('player-audio-01.mp3', 'player-audio-02.mp3', 'player-video.mp4'):
            adb('push', fixtures / name, APP_DOWNLOADS + name)
        initial = bridge('state'); assert initial['appVersion'] == VERSION
        baseline_file = ROOT/'qa'/f'android-upgrade-baseline-{VERSION}.json'
        baseline = json.loads(baseline_file.read_text())
        assert initial['settings'] == baseline['settings'], 'Upgrade preserves all saved settings'
        for old in baseline['downloads']:
            if old['status'] != 'completed':
                continue
            current = next(row for row in initial['downloads'] if row['id'] == old['id'])
            for field in ('status','fileName','uri','outputSize'):
                assert current[field] == old[field], 'Upgrade preserves completed '+field
            assert int(adb('shell','stat','-c','%s',shlex.quote(APP_DOWNLOADS+old['fileName'])).strip()) == old['outputSize']
        for old in baseline['library']:
            assert any(row['uri'] == old['uri'] and row['size'] == old['size'] for row in initial['library'])
        passed('In-place upgrade preserves saved settings, completed records/files and library entries')
        library = initial['library']
        items = {name: next(row for row in library if row['uri'].endswith('/' + name)) for name in ('player-audio-01.mp3', 'player-audio-02.mp3', 'player-video.mp4')}
        passed('Exact nondebuggable release APK discovers genuine generated local MP3/MP4 fixtures in its authorized library')

        portrait(); open_item(items['player-audio-01.mp3']); set_playing(False)
        until(lambda: 'Maré de teste' in description('title') and 'Slasher QA' in description('artist'), 'Embedded metadata')
        root = hierarchy()
        assert 'Maré de teste' in description('title', root)
        assert 'Slasher QA' in description('artist', root)
        assert description('artwork', root) == 'Capa do álbum'
        assert 59 <= seconds('duration', root) <= 61
        capture('music-portrait')
        passed('Native music screen reads embedded title/artist/album artwork and a real60-second MP3 duration')

        before = seconds(); set_playing(True); time.sleep(2.2); after = seconds()
        assert after >= before + 2, (before, after)
        set_playing(False); paused = seconds(); time.sleep(1.5)
        assert abs(seconds()-paused) <= 1
        evidence['playPauseSeconds'] = {'before': before, 'playing': after, 'paused': paused}
        passed('Play advances actual media time; Pause holds it stationary')

        seek_fraction(.35); sought = seconds(); assert 17 <= sought <= 25, sought
        tap('skip_forward'); advanced = seconds(); assert 8 <= advanced-sought <= 12, (sought, advanced)
        tap('skip_back'); returned = seconds(); assert abs(returned-sought) <= 2, (returned, sought)
        evidence['seekSeconds'] = {'seek': sought, 'plus10': advanced, 'minus10': returned}
        passed('Native seek bar and both10-second skip buttons change the real paused media position')

        # Android's native choice dialog is part of the product flow.
        tap('speed'); tap_label('2×')
        assert '2' in description('speed')
        seek_fraction(.1); set_playing(True); before = seconds(); started = time.monotonic(); time.sleep(2.2); after = seconds(); elapsed = time.monotonic()-started; set_playing(False)
        assert after-before >= elapsed*1.5-1, (before, after, elapsed)
        evidence['doubleSpeedSeconds'] = {'before': before, 'after': after, 'elapsedWallSeconds':round(elapsed,3),'observedRate':round((after-before)/elapsed,3)}
        passed('Speed selection applies2x playback and observed time advances accordingly')

        # Manual pause must survive losing/reacquiring the foreground.
        paused = seconds()
        resumed = next(line for line in adb('shell', 'dumpsys', 'activity', 'activities').splitlines() if ('mResumedActivity' in line or 'topResumedActivity' in line) and '.PlayerActivity' in line)
        task = re.search(r'\bt(\d+)\b', resumed).group(1)
        adb('shell', 'input', 'keyevent', '3'); time.sleep(1)
        adb('shell', 'am', 'task', 'focus', task, timeout=20)
        until(lambda: foreground('.PlayerActivity'), 'Return to existing player')
        assert description('play_pause') == 'Reproduzir'
        assert abs(seconds()-paused) <= 1
        passed('Returning from Home preserves a manually paused track and position')

        before = seconds(); landscape(); root = hierarchy(); x1,y1,x2,y2=bounds(required('root',root)); assert x2-x1 > y2-y1
        assert 'Maré de teste' in description('title',root)
        assert abs(seconds(root=root)-before) <= 1
        assert description('play_pause',root) == 'Reproduzir'
        capture('music-landscape'); portrait()
        passed('Music landscape layout retains metadata, paused state and media position across rotation')

        # Queue navigation uses the real repository snapshot, never fabricated callbacks.
        current = description('title')
        audio_library = [row for row in library if row['mime'].startswith('audio/')]
        current_index = next(i for i,row in enumerate(audio_library) if row['uri'] == items['player-audio-01.mp3']['uri'])
        other_index = next(i for i,row in enumerate(audio_library) if row['uri'] == items['player-audio-02.mp3']['uri'])
        assert abs(other_index-current_index) == 1, 'Generated music fixtures are adjacent in the real library queue'
        forward, reverse = ('next', 'previous') if other_index > current_index else ('previous', 'next')
        tap(forward); until(lambda: 'Segunda faixa' in description('title') and seconds('duration') >= 59, 'Navigate to second real fixture'); set_playing(False)
        next_title = description('title'); tap(reverse); until(lambda: description('title') == current and seconds('duration') >= 59, 'Reverse returns to selected track'); set_playing(False)
        evidence['queueNavigation'] = {'from':current, 'direction':forward, 'neighbor':next_title, 'returned':description('title')}
        passed('Next and Previous navigate actual library queue entries')

        tap('repeat'); assert 'ativado' in description('repeat') and 'desativado' not in description('repeat')
        seek_fraction(.96); set_playing(True); time.sleep(3); looped = seconds(); set_playing(False)
        assert looped < 20 and 'Maré de teste' in description('title'), looped
        tap('repeat'); assert 'desativado' in description('repeat')
        evidence['repeatPositionSeconds'] = looped
        passed('Repeat loops the selected real track at its end and can be disabled')

        # Remove an unopened queued source: deleting an already open Unix file
        # descriptor would correctly allow playback to continue and is not a revocation test.
        tap('queue'); adb('shell', 'mv', second_path, hidden_second); removed = True
        tap_label('player-audio-02.mp3', partial=True, scroll=True)
        until(lambda: view('error') is not None and view('retry') is not None, 'Unavailable source error')
        capture('missing-file')
        # The raw shell snapshot can include unimportant underlying views; the
        # transport must be disabled and never claim active playback on error.
        error_transport = view('play_pause')
        assert error_transport is None or (error_transport.get('enabled') == 'false' and error_transport.get('content-desc') != 'Pausar')
        landscape(); until(lambda: view('error') is not None and view('retry') is not None, 'Error retained in landscape')
        capture('missing-file-landscape')
        portrait(); until(lambda: view('error') is not None and view('retry') is not None, 'Error retained after returning to portrait')
        adb('shell', 'mv', hidden_second, second_path); removed = False
        tap('retry'); until(lambda: 'Segunda faixa' in description('title') and seconds('duration') >= 59, 'Retry restored file'); set_playing(False)
        passed('Removed queued content shows a recoverable error; Retry plays the restored file without crashing')
        close_player()

        open_item(items['player-video.mp4']); set_playing(False)
        assert any('controles de vídeo' in node.get('content-desc','') for node in views())
        assert 59 <= seconds('duration') <= 61
        capture('video-portrait')
        seek_fraction(.25); video_before = seconds(); set_playing(True); time.sleep(1.5); video_after = seconds(); set_playing(False)
        assert video_after >= video_before + 1
        tap('fullscreen'); until(lambda: 'Sair' in description('fullscreen'), 'Native video fullscreen')
        root = hierarchy(); x1,y1,x2,y2 = bounds(required('root',root)); assert x2-x1 > y2-y1
        capture('video-landscape')
        tap('fit'); assert 'tela' in description('fit').lower()
        adb('shell', 'input', 'keyevent', '4')
        until(lambda: foreground('.PlayerActivity') and 'Entrar' in description('fullscreen'), 'Back exits fullscreen before closing player')
        close_player()
        evidence['videoProgressSeconds'] = {'before':video_before,'after':video_after}
        passed('Real AVC/AAC video plays and seeks; fullscreen, fit and Back preserve native navigation')

        assert adb('shell', 'pidof', PACKAGE).strip() == initial_pid, 'No process crash or restart'
        # FocusRequester entries begin with source:; historical focus-request
        # event-log lines have timestamps instead and must not count as active.
        audio_dump = adb('shell', 'dumpsys', 'audio')
        assert 'Audio Focus stack entries' in audio_dump, 'Recognized Android34 focus-stack dump'
        active_focus = [line.strip() for line in audio_dump.split('Audio Focus stack entries',1)[1].splitlines() if line.lstrip().startswith('source:')]
        assert not any(PACKAGE in entry for entry in active_focus), 'Closed player releases active audio focus'
        evidence['activeAudioFocusEntriesAfterClose'] = active_focus
        (output / f'player-audio-focus-{VERSION}.txt').write_text(audio_dump)
        passed('Closing both playback modes returns to MainActivity without a process restart or active player audio focus')
        report = {'testedAt':time.strftime('%Y-%m-%dT%H:%M:%SZ',time.gmtime()),
                  'device':'isolated Android34 emulator5556','version':VERSION,'buildVariant':'release',
                  'apkSha256':digest,'checks':checks,'evidence':evidence,
                  'fixtures':json.loads((fixtures/'manifest.json').read_text())}
        (output / f'android-player-{VERSION}.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
        print(json.dumps({'result':'PASS','checks':len(checks),'apkSha256':digest},indent=2))
    finally:
        if removed:
            adb('shell','mv',hidden_second,second_path)
        for key,value in rotation.items():
            adb('shell','settings','put','system',key,value)


if __name__ == '__main__':
    main()
