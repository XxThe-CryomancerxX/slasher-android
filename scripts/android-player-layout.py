#!/usr/bin/env python3
"""Additional native player layout/accessibility QA in the same exclusive slot."""
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import struct
import time
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('player_qa',ROOT/'scripts/android-player-smoke.py')
qa=importlib.util.module_from_spec(spec);spec.loader.exec_module(qa)


def main():
    assert qa.adb('shell','getprop','ro.kernel.qemu').strip()=='1'
    state=qa.bridge('state');settings=state['settings'];density=qa.adb('shell','wm','density')
    override=re.search(r'Override density:\s*(\d+)',density)
    size=qa.adb('shell','wm','size');width=int(re.findall(r'(\d+)x\d+',size)[-1])
    target_density=round(width*160/320)
    name='player-qa-long-title.mp3';fixture=Path('/tmp/slasher-player-fixtures')/name
    title='Uma faixa com um título muito longo para conferir a leitura, os controles e a capa padrão em uma tela pequena, sem cortar ações importantes'
    data=b''
    for key,value in (('TIT2',title),('TPE1','Slasher QA · título longo'),('TALB','Arquivo sem capa incorporada')):
        text=b'\1'+value.encode('utf-16');data+=key.encode()+struct.pack('>I',len(text))+b'\0\0'+text
    length=len(data);header=bytes((length>>21&127,length>>14&127,length>>7&127,length&127))
    fixture.write_bytes(b'ID3\3\0\0'+header+data+(fixture.parent/'raw-audio.mp3').read_bytes())
    checks=[];measurements={};output=ROOT/'qa';version=qa.VERSION
    def passed(label):checks.append({'name':label,'result':'PASS'});print('PASS',label,flush=True)
    def capture(label):
        (output/f'release-{version}-player-{label}.png').write_bytes(qa.adb('exec-out','screencap','-p',text=False))
        root=qa.hierarchy();(output/f'player-{version}-{label}.xml').write_bytes(ET.tostring(root,encoding='utf-8'));return root
    def validate(label,root):
        rectangle=qa.bounds(qa.required('root',root));scale=target_density/160;buttons=[]
        for node in qa.views(root):
            resource=node.get('resource-id','')
            if not resource.startswith('com.slasher.app:id/player_') or node.get('class')!='android.widget.Button':continue
            left,top,right,bottom=qa.bounds(node)
            assert left>=rectangle[0]-1 and top>=rectangle[1]-1 and right<=rectangle[2]+1 and bottom<=rectangle[3]+1,(label,resource,node.attrib)
            # Nested Android layouts can round adjacent dp widths separately;
            # allow one physical pixel, while retaining actual measured values.
            minimum=round(48*scale)-1
            assert right-left>=minimum and bottom-top>=minimum,(label,resource,(right-left)/scale,(bottom-top)/scale)
            assert node.get('content-desc') or node.get('text'), 'Accessible action label'
            buttons.append({'id':resource.split('/')[-1],'widthDp':round((right-left)/scale,2),'heightDp':round((bottom-top)/scale,2),'bounds':[left,top,right,bottom]})
        assert len(buttons)>=8,(label,buttons)
        for index,first in enumerate(buttons):
            for second in buttons[index+1:]:
                a,b=first['bounds'],second['bounds'];overlap=max(0,min(a[2],b[2])-max(a[0],b[0]))*max(0,min(a[3],b[3])-max(a[1],b[1]))
                assert overlap==0,(label,first['id'],second['id'])
        measurements[label]={'rootBounds':rectangle,'buttons':buttons}
    def open_name(file):
        current=qa.bridge('state');item=next(row for row in current['library'] if row['uri'].endswith('/'+file))
        qa.bridge('open',uri=item['uri']);qa.until(lambda:qa.view('play_pause') is not None and qa.seconds('duration')>=59,'Fixture ready')
        qa.set_playing(False)
    def close():qa.adb('shell','input','keyevent','4');time.sleep(.3)
    try:
        qa.bridge('settings',settings={**settings,'theme':'light'})
        qa.adb('shell','wm','density',target_density);qa.portrait()
        qa.adb('push',fixture,qa.APP_DOWNLOADS+name)
        open_name('player-audio-01.mp3');root=capture('music-light-320');validate('music-light-320',root)
        assert qa.description('artwork',root)=='Capa do álbum'
        passed('Light music at320dp retains embedded artwork and all labeled48dp controls without overlapping bounds')
        qa.landscape();root=capture('music-light-landscape-320');validate('music-light-landscape-320',root)
        passed('Light landscape music at320dp keeps native actions inside its content area with48dp targets')
        qa.portrait();close();open_name(name)
        qa.until(lambda:title in qa.description('title'),'Long embedded title')
        root=capture('music-long-title-fallback-320');validate('music-long-title-fallback-320',root)
        assert qa.description('artwork',root)=='Arte padrão do Slasher'
        passed('Long title and artist metadata coexist with the genuine no-cover fallback and reachable controls at320dp')
        close();open_name('player-video.mp4');root=capture('video-320');validate('video-320',root)
        qa.landscape();root=capture('video-landscape-320');validate('video-landscape-320',root)
        passed('Native video portrait and landscape at320dp retain labeled48dp controls without clipping or overlap')
        qa.portrait();close()
        installed=qa.adb('shell','pm','path',qa.PACKAGE).strip().removeprefix('package:')
        digest=hashlib.sha256(qa.adb('exec-out','cat',installed,text=False)).hexdigest()
        report={'testedAt':time.strftime('%Y-%m-%dT%H:%M:%SZ',time.gmtime()),'version':version,'buildVariant':'release','apkSha256':digest,'widthDp':320,'densityDpi':target_density,'checks':checks,'measurements':measurements}
        (output/f'android-player-layout-{version}.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
    finally:
        # Back may first leave fullscreen; two attempts also cover an open dialog.
        for _ in range(2):
            if '.PlayerActivity' not in '\n'.join(line for line in qa.adb('shell','dumpsys','activity','activities').splitlines() if 'topResumedActivity' in line or 'mResumedActivity' in line):break
            qa.adb('shell','input','keyevent','4')
        qa.adb('shell','wm','density',override.group(1) if override else 'reset')
        qa.portrait();qa.bridge('settings',settings=settings)
        qa.adb('shell','rm',qa.APP_DOWNLOADS+name)


if __name__=='__main__':main()
