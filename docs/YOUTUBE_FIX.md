# YouTube resolution and MP3 selection changes

This change is an independent Slasher implementation. It does not copy Snaptube
code, JNI libraries, private endpoints, cookies, identifiers, or extraction rules.
The user-visible flow is public media discovery, selection, transfer and local
MP3 encoding. The separate conversion pipeline must complete before a task is
reported as a finished MP3; renaming an M4A/WebM file is not conversion.

## What was reproduced

The screenshot's full video URL is truncated. Its specific failure has **not**
been reproduced from that image alone, and is not claimed fixed by a test of a
different video.

Testing the original resolver on 2026-10-28 reproduced an intermittent public
YouTube initialization failure. The preserved exception chain was:

```text
ParsingException: Could not get ytInitialData
  YoutubeParsingHelper.getInitialData
  YoutubeParsingHelper.extractClientVersionFromHtmlSearchResultsPage
  YoutubeParsingHelper.getClientVersion
  YoutubeParsingHelper.prepareDesktopJsonBuilder
  YoutubeStreamExtractor.onFetchPage
caused by Parser.RegexException: No regex matched the input on group 1
```

This trace identifies a client-bootstrap parsing failure before usable media
metadata was returned. It is not evidence of a private video, age restriction,
MP3 encoder failure, or failed media transfer. The previous generic catch hid
these distinctions from the user.

The initial Slasher downloader defaulted to an Android **Mobile** user agent.
In an observed bootstrap request, the desktop YouTube search fallback redirected
to `m.youtube.com` with that agent; with a desktop user agent it remained on the
desktop host. Different response shapes are therefore a concrete adapter
inconsistency to remove. This is supporting evidence for the change, not proof
that every failure in the user's network has that cause.

## Changes implemented

- Canonicalize standard watch, mobile, music, shortened, shorts, embed and live
  video links to an HTTPS watch URL with a validated 11-character video ID.
  Playlist/channel links are rejected as such; lookalike hosts are not rewritten.
  `sourceUrl` remains the exact input for request/result correlation and
  `canonicalUrl` records the extractor input.
- Use a desktop default user-agent convention matching the upstream NewPipe app's
  desktop-client bootstrap. Individual service request headers retain priority.
  The same default is exposed by `MediaResolver.userAgent()` for later transfer.
- Retry once, with a short delay, only an interrupted connection/timeout or the
  observed public-client bootstrap parse. Typed verification, sign-in, private,
  paid and unavailable-content failures are excluded. There is no CAPTCHA
  solving, account session import or restriction-bypass fallback.
- Preserve the actual exception chain and provide a `ResolutionException` code:
  DNS, TLS, timeout, connection, verification, private/age/paid/region restrictions,
  unavailable content, unsupported link, bootstrap failure or changed extractor.
  User messages no longer collapse all failures into one generic suggestion.
- Check thread interruption before requests, redirects and response-body reads.
  A blocked network read still depends on its configured timeout.
- Add a distinct **MP3 · 160 kbps** conversion candidate. Prefer the highest-rate
  progressive AAC/M4A audio stream for Android decoding, otherwise use another
  progressive audio stream or a muxed video with audio. Preserve all original
  format choices. Direct audio/video files also receive a conversion choice,
  except a file already declared MP3.

The MP3 candidate explicitly contains `conversion: "mp3"`, `bitrate: 160`,
`mime: "audio/mpeg"`, `extension: "mp3"`, the original `sourceMime` and
`sourceExtension`, and the original transfer URL. Its URL can intentionally match
an original-format choice. Enqueue must therefore preserve the selected format
object rather than use a URL-only MIME cache. The encoder must inspect/decode
the source; server MIME and a candidate label are not proof of codec support or
of increased audio quality.

## Verification

`scripts/resolver-regression.py` compiles the actual `MediaResolver.java` against
the pinned app dependencies and runs local deterministic tests for canonical
links, invalid schemes/userinfo/video IDs, lookalike hosts, diagnostic cause
preservation and MP3/source metadata. The local fixture bytes are metadata-test
data, not a decoder fixture.

Use `--live` to add public-service resolution and small media-body probes. These
are distinct from a complete download/conversion test. The output omits signed
stream URLs. `--url <full-video-url>` permits reproducing a supplied failing link.

Observed during investigation:

| Public input | Result |
|---|---|
| Desktop/mobile/music/shortened Me-at-the-zoo links | Resolved on successful runs; one initialization parse failure was captured before the desktop-default correction |
| Canonicalized shorts link for the same video | Seven choices, including an explicit MP3 conversion source |
| Official Blender Big Buck Bunny video (`aqz-KE-bpKQ`) | Seven choices; selected AAC source returned HTTP 200 without Range and 206 with Range, with actual media bytes |
| Official Rick Astley video (`dQw4w9WgXcQ`) | Seven choices; selected AAC source returned HTTP 200 without Range and 206 with Range, with actual media bytes |
| Final desktop-default live regression | Mobile Me-at-the-zoo and music-host Rick Astley links both resolved; AAC source probes returned HTTP 206 and 32 bytes each |

The probes used the same default user agent as the app's later transfer. No
additional Cookie, Authorization or Referer header was needed in these observed
transfers. Range was used only to bound a probe; successful non-Range HTTP 200
probes show it is not required by the tested source URLs. This does not establish
requirements for every server or future media URL. Temporary stream links can
expire or be bound to a network context.

The Android MP3 job, final file signature/decoding and complete end-to-end app
tests are recorded separately by the implementation validation report. This
resolver's small byte probes do not claim a complete MP3 download succeeded.

## Primary upstream references

- [NewPipeExtractor latest release checked on 2026-10-28](https://github.com/TeamNewPipe/NewPipeExtractor/releases/tag/v0.26.5): v0.26.5 remains the latest release; a version bump alone does not address the adapter inconsistency.
- [Pinned bootstrap source](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.26.5/extractor/src/main/java/org/schabi/newpipe/extractor/services/youtube/YoutubeParsingHelper.java): `getClientVersion()` tries the service-worker version and then HTML search fallback; the captured failure occurs in that path.
- [Upstream app HTTP adapter](https://github.com/TeamNewPipe/NewPipe/blob/dev/app/src/main/java/org/schabi/newpipe/DownloaderImpl.java): desktop user-agent convention and explicit request-header handling. This is a moving source reference; the observation is date-scoped.

Compatibility is still dependent on the service, video, network and time. The
full failing URL and, if needed, the new diagnostic code are required to close
the exact screenshot report.
