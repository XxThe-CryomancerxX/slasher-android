#!/usr/bin/env python3
"""Bounded generated MP4 fixtures and a per-connection throttle for emulator QA."""
import json
import re
import struct
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path('/tmp/slasher-quality-fixtures')
SIZE = 6 * 1024 * 1024
LOCK = threading.Lock()
STATS = {'active': 0, 'peak': 0, 'requests': []}


def padded(name):
    data = (ROOT / name).read_bytes()
    size = SIZE - len(data)
    if size < 8:
        raise ValueError('Fixture exceeds bounded size')
    return data + struct.pack('>I4s', size, b'free') + bytes(size - 8)


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *_):
        pass

    def do_HEAD(self):
        self.respond(False)

    def do_GET(self):
        self.respond(True)

    def respond(self, body):
        path = self.path.split('?', 1)[0]
        if path in ('/stats', '/reset'):
            with LOCK:
                if path == '/reset' and STATS['active'] == 0:
                    STATS.update(active=0, peak=0, requests=[])
                data = json.dumps(STATS).encode()
            self.send_response(200)
            self.send_header('Content-Length', str(len(data)))
            self.send_header('Content-Type', 'application/json')
            self.end_headers()
            if body:
                self.wfile.write(data)
            return
        name = 'audio.m4a' if path == '/audio.m4a' else 'video.mp4' if path == '/video.mp4' else 'merged.mp4'
        try:
            data = padded(name)
        except OSError:
            self.send_error(503)
            return
        start, end, status = 0, len(data) - 1, 200
        raw_range = self.headers.get('Range', '')
        if raw_range and path != '/fallback.mp4':
            match = re.fullmatch(r'bytes=(\d+)-(\d+)', raw_range)
            if not match:
                self.send_error(416)
                return
            start, end = map(int, match.groups())
            if start > end or end >= len(data):
                self.send_error(416)
                return
            status = 206
        self.send_response(status)
        self.send_header('Content-Type', 'audio/mp4' if name.endswith('m4a') else 'video/mp4')
        self.send_header('Content-Length', str(end - start + 1))
        self.send_header('ETag', '"slasher-generated-' + name + '-v1"')
        self.send_header('Accept-Ranges', 'bytes')
        if status == 206:
            self.send_header('Content-Range', f'bytes {start}-{end}/{len(data)}')
        self.end_headers()
        if not body:
            return
        with LOCK:
            STATS['active'] += 1
            STATS['peak'] = max(STATS['peak'], STATS['active'])
            STATS['requests'].append({'path': path, 'range': raw_range, 'ifRange': self.headers.get('If-Range'), 'status': status})
        try:
            for offset in range(start, end + 1, 65536):
                self.wfile.write(data[offset:min(offset + 65536, end + 1)])
                self.wfile.flush()
                if end > start:
                    time.sleep(.10)
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            with LOCK:
                STATS['active'] -= 1


if __name__ == '__main__':
    ThreadingHTTPServer(('127.0.0.1', 8767), Handler).serve_forever()
