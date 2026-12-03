#!/usr/bin/env python3
"""Independently decode generated outputs with the system libmpg123, not jump3r."""
import argparse
import ctypes
import ctypes.util
import json
import math
import struct
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('folder', type=Path)
parser.add_argument('--pattern', default='pcm-*.mp3')
parser.add_argument('--expected-count', type=int, default=6)
parser.add_argument('--expected-bitrate', type=int, default=320,
                    help='expected MPEG-1 Layer III bitrate in kbps (use 160 for older outputs)')
parser.add_argument('--min-duration', type=float, default=1.95)
parser.add_argument('--max-duration', type=float, default=2.2)
parser.add_argument('--min-rms', type=float, default=1000)
args = parser.parse_args()
library = ctypes.util.find_library('mpg123')
if not library:
    raise SystemExit('libmpg123 is required for this independent decoder check')
mpg = ctypes.CDLL(library)
mpg.mpg123_init.restype = ctypes.c_int
mpg.mpg123_new.argtypes = [ctypes.c_char_p, ctypes.POINTER(ctypes.c_int)]
mpg.mpg123_new.restype = ctypes.c_void_p
mpg.mpg123_open.argtypes = [ctypes.c_void_p, ctypes.c_char_p]
mpg.mpg123_open.restype = ctypes.c_int
mpg.mpg123_getformat.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_long), ctypes.POINTER(ctypes.c_int), ctypes.POINTER(ctypes.c_int)]
mpg.mpg123_read.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_size_t, ctypes.POINTER(ctypes.c_size_t)]
mpg.mpg123_read.restype = ctypes.c_int
mpg.mpg123_close.argtypes = [ctypes.c_void_p]
mpg.mpg123_delete.argtypes = [ctypes.c_void_p]
assert mpg.mpg123_init() == 0
results = []
for path in sorted(args.folder.glob(args.pattern)):
    error = ctypes.c_int()
    handle = mpg.mpg123_new(None, ctypes.byref(error))
    assert handle and error.value == 0
    try:
        assert mpg.mpg123_open(handle, str(path).encode()) == 0
        rate, channels, encoding = ctypes.c_long(), ctypes.c_int(), ctypes.c_int()
        assert mpg.mpg123_getformat(handle, ctypes.byref(rate), ctypes.byref(channels), ctypes.byref(encoding)) == 0
        assert encoding.value == 0xd0, ('Expected signed 16-bit decoder output', encoding.value)
        decoded = bytearray()
        buffer = ctypes.create_string_buffer(65536)
        while True:
            done = ctypes.c_size_t()
            status = mpg.mpg123_read(handle, buffer, len(buffer), ctypes.byref(done))
            decoded.extend(buffer.raw[:done.value])
            if status == -12:  # MPG123_DONE
                break
            assert status in (0, -11), ('MP3 decode error', status)
        samples = struct.unpack('<' + str(len(decoded) // 2) + 'h', decoded)
        duration = len(samples) / channels.value / rate.value
        rms = math.sqrt(sum(v * v for v in samples) / len(samples))
        assert args.min_duration <= duration <= args.max_duration, duration
        assert rms > args.min_rms, ('Unexpected silence', rms)
        encoded = path.read_bytes()
        offset = 0
        if encoded[:3] == b'ID3':
            assert len(encoded) >= 10 and all(value < 128 for value in encoded[6:10]), 'Invalid ID3 header'
            offset = 10 + sum(encoded[6 + index] << (21 - index * 7) for index in range(4))
            if encoded[3] == 4 and encoded[5] & 16:
                offset += 10
            assert offset + 4 <= len(encoded), 'Incomplete MP3 after ID3 metadata'
        header = int.from_bytes(encoded[offset:offset + 4], 'big')
        assert (header & 0xffe00000) == 0xffe00000
        assert ((header >> 17) & 3) == 1, 'Expected MPEG layer III'
        bitrate = [0,32,40,48,56,64,80,96,112,128,160,192,224,256,320,0][(header >> 12) & 15]
        assert bitrate == args.expected_bitrate, bitrate
        result = {'file': path.name, 'decoder': library, 'sampleRate': rate.value, 'channels': channels.value,
                  'bitrateKbps': bitrate, 'id3Bytes': offset, 'decodedDurationSeconds': round(duration, 4),
                  'rmsAmplitude': round(rms, 2), 'result': 'PASS'}
        results.append(result)
        print(json.dumps(result))
    finally:
        mpg.mpg123_close(handle)
        mpg.mpg123_delete(handle)
assert len(results) == args.expected_count
(args.folder / 'independent-decode-results.json').write_text(json.dumps(results, indent=2) + '\n')
print(f'{len(results)} genuine MP3 outputs independently decoded')
