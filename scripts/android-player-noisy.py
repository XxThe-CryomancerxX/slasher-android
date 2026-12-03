#!/usr/bin/env python3
"""Verify headset/noisy playback intent while the foreground player is paused by Home."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import time

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('player_qa',ROOT/'scripts/android-player-smoke.py');qa=importlib.util.module_from_spec(spec);spec.loader.exec_module(qa)


def main():
    parser=argparse.ArgumentParser();parser.add_argument('--expect-resume-bug',action='store_true');args=parser.parse_args()
    assert qa.adb('shell','getprop','ro.kernel.qemu').strip()=='1'
    state=qa.bridge('state');item=next(row for row in state['library'] if row['uri'].endswith('/player-audio-01.mp3'))
    qa.bridge('open',uri=item['uri']);qa.until(lambda:qa.view('play_pause') is not None and qa.seconds('duration')>=59,'Prepared music');qa.set_playing(True)
    rate_check=None
    if not args.expect_resume_bug:
        qa.set_playing(False);qa.tap('speed');qa.tap_label('2×');qa.set_playing(True)
        start_position=qa.seconds();started=time.monotonic();time.sleep(2.2);end_position=qa.seconds();elapsed=time.monotonic()-started
        assert end_position-start_position>=elapsed*1.5-1,(start_position,end_position,elapsed)
        rate_check={'before':start_position,'after':end_position,'elapsedWallSeconds':round(elapsed,3),'observedRate':round((end_position-start_position)/elapsed,3)}
    resumed=next(line for line in qa.adb('shell','dumpsys','activity','activities').splitlines() if ('mResumedActivity' in line or 'topResumedActivity' in line) and '.PlayerActivity' in line)
    task=re.search(r'\bt(\d+)\b',resumed).group(1)
    normal_return=None
    if not args.expect_resume_bug:
        qa.adb('shell','input','keyevent','3');time.sleep(.8);qa.adb('shell','am','task','focus',task)
        qa.until(lambda:qa.view('play_pause') is not None,'Normal existing player return')
        normal_return=qa.description('play_pause');assert normal_return=='Pausar','Normal foreground return resumes prior playing intent'
    before=qa.seconds()
    qa.adb('shell','input','keyevent','3');time.sleep(.8)
    broadcast=qa.adb('shell','su','0','am','broadcast','-a','android.media.AUDIO_BECOMING_NOISY','-p',qa.PACKAGE)
    time.sleep(.5);qa.adb('shell','am','task','focus',task)
    qa.until(lambda:qa.view('play_pause') is not None,'Existing player returns')
    returned=qa.description('play_pause');position=qa.seconds()
    if args.expect_resume_bug:assert returned=='Pausar','Expected old headset-autoresume bug'
    else:assert returned=='Reproduzir','Headset removal in background must cancel automatic speaker playback'
    result='BUG_REPRODUCED' if args.expect_resume_bug else 'PASS'
    name='android-player-noisy-before' if args.expect_resume_bug else 'android-player-noisy'
    installed=qa.adb('shell','pm','path',qa.PACKAGE).strip().removeprefix('package:')
    digest=hashlib.sha256(qa.adb('exec-out','cat',installed,text=False)).hexdigest()
    report={'testedAt':time.strftime('%Y-%m-%dT%H:%M:%SZ',time.gmtime()),'version':qa.VERSION,'apkSha256':digest,'device':'isolated Android34 emulator5556','result':result,'beforeHomePlaying':True,'normalHomeReturnAction':normal_return,'broadcast':broadcast.strip(),'returnedAction':returned,'positionBeforeHome':before,'positionAfterReturn':position,'doubleSpeedObservation':rate_check}
    (ROOT/'qa'/f'{name}-{qa.VERSION}.json').write_text(json.dumps(report,indent=2)+'\n')
    (ROOT/'qa'/f'{name}-{qa.VERSION}.png').write_bytes(qa.adb('exec-out','screencap','-p',text=False))
    qa.set_playing(False);qa.adb('shell','input','keyevent','4');print(json.dumps(report,indent=2))


if __name__=='__main__':main()
