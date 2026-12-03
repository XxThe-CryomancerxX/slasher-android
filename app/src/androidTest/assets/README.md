# Synthetic playback fixtures

These fixtures contain generated test patterns and sine tones, not downloaded songs or videos.

- `synthetic-player.mp3`: 60-second tone, MP3 320 kbps, generated embedded artwork.
- `synthetic-video.mp4`: 16-second FFmpeg `testsrc2` pattern, 640×360 at 24 fps, H.264 video and AAC 440 Hz tone, with an English `mov_text` subtitle track from `subtitles/hello.srt`.
- `subtitles/hello.srt` and `subtitles/hello.vtt`: short original cues for exact boundary, delay, rotation and PiP tests.
- `upgrade-0.11.1.json`: synthetic upgrade/account data.

The video is deliberately small; it verifies decoding and caption/lifecycle behavior, not 1080p60 device performance.
