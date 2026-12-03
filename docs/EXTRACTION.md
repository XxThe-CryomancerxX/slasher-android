# Media resolution in Slasher

Slasher is new application code. This resolver does not contain Snaptube code, assets, extraction rules, identifiers, servers, or credentials.

`MediaResolver.resolve(String)` runs on a worker thread and returns a JSON object with `sourceUrl`, `title`, and `formats`. Each format has `id`, `label`, `mime`, `extension`, and a public HTTP(S) `url`; direct files can additionally report `size` (bytes, `-1` when unknown). IDs are local selection identifiers, not a durable service format contract. Errors throw an exception with a Portuguese message; an unsuccessful resolution never creates a pretend task.

## Implemented routes

1. A service URL recognized by NewPipeExtractor is sent to that library. Only URL-backed `PROGRESSIVE_HTTP` audio streams and video streams that already include audio are listed. Video-only streams, HLS/DASH manifests, torrents, live streams and known age-restricted content are not exposed as downloadable formats. Public stream URL availability depends on the source and region and may change before a download starts.
2. Other HTTP(S) URLs are inspected using HEAD. A server that rejects HEAD with 403/405/501, or returns no MIME type, is retried using a bounded Range GET request; media response bodies are not consumed. Successful `audio/*`/`video/*` responses are accepted. Generic binary MIME types require a recognized media filename extension. HTML pages and playlists produce a clear unsupported-link message and can still be opened separately in the app browser.

The resolver follows at most six redirects per request, rejects userinfo credentials and non-HTTP(S) URLs on every redirect, retains platform certificate/hostname validation, and uses 15-second connection/read timeouts. The extractor HTTP adapter accepts up to 16 MiB of decoded response text. Its requests do not import browser cookies, account credentials or the app browser's logged-in session. Authentication/cookies supplied by the upstream library are dropped after a cross-origin redirect. There is no CAPTCHA solving, account login, DRM decoding, proxy or restriction-bypass facility in this adapter.

Filename and MIME information are server declarations, not a codec validation result. Format extensions describe their original container: this code does not convert audio into MP3, transcode, merge audio/video, or promise Android can play every offered codec. HTTP errors during the later DownloadManager transfer are separate from resolution errors.

## Dependency and compatibility

The pinned upstream library is [`com.github.teamnewpipe:NewPipeExtractor:v0.26.5`](https://github.com/TeamNewPipe/NewPipeExtractor/releases/tag/v0.26.5), obtained from `https://jitpack.io`. The [official usage instructions](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.26.5/README.md) document JitPack and core-library desugaring for Android releases below API 33. Slasher uses Java 17, minimum API 26 and `com.android.tools:desugar_jdk_libs_nio:2.1.5` for that boundary. The class compiled against this exact upstream JAR and Android API 34.

The upstream library declares support for YouTube, SoundCloud, media.ccc.de, PeerTube and Bandcamp. **These are upstream capability declarations, not claims that every service or every URL was tested successfully in this build.** Slasher does not advertise universal social-site extraction. Source blocking, unavailable/private media, signature changes, rate limiting, regional differences and login requirements can make a supported-source URL fail. No credentials are requested by this resolver.

The pinned POM declares these transitive components:

| Component | Version | License reference |
|---|---|---|
| TeamNewPipe nanojson | `e9d656ddb49a412a5a0a5d5ef20ca7ef09549996` | [Apache-2.0 source header](https://github.com/TeamNewPipe/nanojson/blob/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996/src/main/java/com/grack/nanojson/JsonParser.java) |
| jsoup | `1.22.2` | [MIT license](https://github.com/jhy/jsoup/blob/master/LICENSE) |
| jsr305 | `3.0.2` | [Apache-2.0 POM declaration](https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.pom); four concurrent-annotation source headers additionally retain Brian Goetz's CC-BY-2.5 notice; see `third_party/licenses/jsr305-NOTICE.txt` |
| protobuf-javalite | `4.35.1` | [BSD license](https://github.com/protocolbuffers/protobuf/blob/v35.1/LICENSE) |
| Rhino and Rhino engine | `1.8.1` | [MPL-2.0 and additional notices](https://github.com/mozilla/rhino/blob/Rhino1_8_1_Release/LICENSE.txt) |

NewPipeExtractor is [GPL-3.0-or-later](https://github.com/TeamNewPipe/NewPipeExtractor/blob/v0.26.5/LICENSE). Slasher is distributed with its source under GPL-3.0-or-later; preserve the dependency licenses/notices and corresponding-source information with any redistribution. Dependency notice files in the shipped app/source package are authoritative; the table is a map, not a replacement for those notices.

## Verification boundary

The resolver was compiled with `javac` against the exact pinned dependency and Android API 34. A JVM smoke run on 2026-10-28, using the same resolver class and upstream JARs, obtained the following results:

| Input | Result |
|---|---|
| `https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4` | One direct `video/mp4` format, filename `flower.mp4`, declared size 1,128,375 bytes |
| `https://www.youtube.com/watch?v=jNQXAC9IVRw` | Public title `Me at the zoo`; one 360p muxed MP4 and five audio-only M4A/WebM formats returned |
| `https://example.com` | Rejected as a non-media HTML document |
| `file:///etc/passwd` | Rejected non-HTTP(S) URL before network use |
| Synthetic HTTP URL containing userinfo credentials | Rejected before network use |

An additional isolated local HTTP fixture run passed eight assertions: HEAD 405 fallback to Range GET with total size from Content-Range; generic binary MIME plus recognized MP3 extension; extension selection for audio/webm; rejection of a redirect to a non-HTTP scheme; a redirect loop cap; rejection of HLS; rejection of HTML even when the URL ends in `.mp4`; and a readable HTTP 404 error.

No media body was downloaded during these resolver checks. Signed stream URL values were not included in the report because they are temporary and tied to the test's network context. These observations apply to this run, not all regions, accounts or future service versions. The Android DownloadManager path and resulting bytes must be verified independently in the APK. YouTube availability is not guaranteed by compilation, dependency installation or one successful metadata resolution.

Complete upstream NewPipe source and published transitive source JARs are retained under `third_party/source/`. License texts, extra attribution notices and a download/hash ledger are in `third_party/licenses/` and `third_party/DOWNLOADS.json`.
