#!/usr/bin/env python3
"""Local, deterministic media fixtures for the Android emulator. No external media."""
import argparse
import io
import json
import math
import struct
import threading
import time
import wave
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit


def make_wave(seconds=2):
    buffer = io.BytesIO()
    with wave.open(buffer, 'wb') as audio:
        audio.setnchannels(1)
        audio.setsampwidth(2)
        audio.setframerate(16000)
        audio.writeframes(b''.join(struct.pack('<h', int(4000 * math.sin(2 * math.pi * 440 * n / 16000)))
                                   for n in range(seconds * 16000)))
    return buffer.getvalue()


class FixtureHandler(BaseHTTPRequestHandler):
    sample = make_wave()
    slow = make_wave(120)
    lyrics_lock = threading.Lock()
    lyrics_requests = []

    def lyrics(self, path, body):
        """Original, deterministic provider responses; never fetches a real lyric."""
        if path == '/lyrics/audio.mp3':
            audio = Path('/tmp/slasher-lyrics-fixtures/lyrics-known.mp3')
            if not audio.is_file():
                self.send_error(404, 'Generate lyrics-fixtures.py first')
                return
            data = audio.read_bytes()
            self.send_response(200)
            self.send_header('Content-Type', 'audio/mpeg')
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            if body:
                try:
                    self.wfile.write(data)
                except (BrokenPipeError, ConnectionResetError):
                    pass
            return
        query = parse_qs(urlsplit(self.path).query)
        if path == '/lyrics/stats':
            with self.lyrics_lock:
                result = list(self.lyrics_requests)
            return self.json_response(200, {'requests': result}, body)
        if path not in ('/lyrics/api/get', '/lyrics/api/search'):
            return self.json_response(404, {'statusCode': 404}, body)
        title = query.get('track_name', query.get('q', ['']))[0]
        artist = query.get('artist_name', ['Slasher QA'])[0]
        with self.lyrics_lock:
            self.lyrics_requests.append({'path': path, 'title': title, 'artist': artist,
                                         'duration': query.get('duration', [''])[0],
                                         'userAgent': self.headers.get('User-Agent', '')})
            count = sum(row['title'] == title for row in self.lyrics_requests)
        if title == 'Slasher Slow':
            time.sleep(2)
        if title == 'Slasher Rate Limit' and count == 1:
            return self.json_response(429, {'statusCode': 429}, body, {'Retry-After': '2'})
        if title == 'Slasher Broken':
            return self.json_response(200, b'{broken', body)
        if title == 'Slasher Missing':
            return self.json_response(404 if path.endswith('/get') else 200,
                                      {'statusCode': 404} if path.endswith('/get') else [], body)
        record = {'id': 8001, 'trackName': title, 'artistName': artist,
                  'albumName': 'Slasher Original QA', 'duration': 60,
                  'instrumental': False,
                  'plainLyrics': 'A primeira luz chegou\nUma linha acompanha o som\nO teste segue seu compasso\nA canção encontra o fim',
                  'syncedLyrics': '[00:00.00] A primeira luz chegou\n[00:05.00] Uma linha acompanha o som\n[00:20.00] O teste segue seu compasso\n[00:40.00] A canção encontra o fim'}
        if title == 'Slasher Plain':
            record['syncedLyrics'] = None
        elif title == 'Slasher Instrumental':
            record.update(instrumental=True, plainLyrics=None, syncedLyrics=None)
        elif title == 'Slasher Wrong Artist':
            record['artistName'] = 'Outro artista'
        elif title == 'Slasher Wrong Duration':
            record['duration'] = 120
        elif title == 'Slasher NaN Duration':
            record['duration'] = 'NaN'
        elif title == 'Slasher Version':
            record['trackName'] = 'Slasher Version (Live)'
        elif title == 'Slasher Oversized':
            record['syncedLyrics'] = None
            record['plainLyrics'] = 'x' * (1024 * 1024)
        elif title == 'Slasher Malformed LRC':
            record['syncedLyrics'] = '[99:99.99999999999999] invalid\n[NaN] invalid'
        elif title == 'Slasher Search Match':
            if path.endswith('/get'):
                return self.json_response(404, {'statusCode': 404}, body)
            wrong_artist = dict(record, id=8002, artistName='Outro artista')
            wrong_duration = dict(record, id=8003, duration=120)
            return self.json_response(200, [wrong_artist, wrong_duration, record], body)
        return self.json_response(200, [record] if path.endswith('/search') else record, body)

    def json_response(self, status, value, body, headers=None):
        data = value if isinstance(value, bytes) else json.dumps(value, ensure_ascii=False).encode('utf8')
        self.send_response(status)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(data)))
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        self.end_headers()
        if body:
            try:
                self.wfile.write(data)
            except (BrokenPipeError, ConnectionResetError):
                pass

    def do_HEAD(self):
        self.respond(False)

    def do_GET(self):
        self.respond(True)

    def respond(self, body):
        path = self.path.split('?', 1)[0]
        if path.startswith('/lyrics/'):
            self.lyrics(path, body)
            return
        if path == '/redirect.wav':
            self.send_response(302)
            self.send_header('Location', '/sample.wav')
            self.end_headers()
            return
        pages = {
            '/page': b'<html><title>Not media</title><body>Fixture page</body></html>',
            '/media-page': b'<html><title>Slasher public audio fixture</title><audio controls src="/sample.wav"></audio></html>',
            '/dynamic-media': b'<html><title>Slasher dynamic media fixture</title><audio id="media" controls preload="none"></audio><script>document.getElementById("media").src="/sample.wav";</script></html>',
            '/multiple-media': b'<html><title>Slasher media choices</title><audio controls preload="none" src="/sample.wav"></audio><audio controls preload="none" src="/slow.wav"></audio></html>',
        }
        quality = {'/quality-video.mp4': ('video/mp4', 'video.mp4'),
                   '/quality-audio.m4a': ('audio/mp4', 'audio.m4a')}
        if path == '/album-cover.png':
            cover = Path('/tmp/slasher-player-fixtures/album-cover.png')
            if not cover.is_file():
                self.send_error(404, 'Generate player cover fixture first')
                return
            data = cover.read_bytes()
            self.send_response(200)
            self.send_header('Content-Type', 'image/png')
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            if body:
                self.wfile.write(data)
            return
        if path not in ['/sample.wav', '/slow.wav', '/sample.m4a'] and path not in pages and path not in quality:
            self.send_error(404, 'Fixture not found')
            return
        data = pages[path] if path in pages else self.slow if path == '/slow.wav' else self.sample
        if path == '/sample.m4a':
            sample = Path('/tmp/slasher-qa-sample.m4a')
            if not sample.is_file():
                self.send_error(404, 'Generate Android AAC fixture first')
                return
            data = sample.read_bytes()
        if path in quality:
            sample = Path('/tmp/slasher-quality-fixtures') / quality[path][1]
            if not sample.is_file():
                self.send_error(404, 'Generate Android MP4 fixture first')
                return
            data = sample.read_bytes()
        self.send_response(200)
        self.send_header('Content-Type', quality[path][0] if path in quality else 'audio/mp4' if path == '/sample.m4a' else 'text/html' if path in pages else 'audio/wav')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        if body:
            try:
                for offset in range(0, len(data), 4096):
                    self.wfile.write(data[offset:offset + 4096])
                    self.wfile.flush()
                    if path == '/slow.wav':
                        time.sleep(.04)
            except (BrokenPipeError, ConnectionResetError):
                pass


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--port', type=int, default=8766)
    args = parser.parse_args()
    server = ThreadingHTTPServer(('127.0.0.1', args.port), FixtureHandler)
    print(f'Fixtures on http://127.0.0.1:{args.port}; use adb reverse or emulator 10.0.2.2', flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()
