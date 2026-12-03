# In-app YouTube search — 0.5.0

YouTube text searches return video results inside Slasher. Each result has **Copiar link** and **Baixar** actions. Copy writes the canonical video link to Android's clipboard. Download passes that link to the existing format resolver and opens the MP3/MP4 picker; it does not launch the watch page or a player. Searching itself never resolves media streams or starts a download.

Search reads YouTube's metadata through the pinned NewPipe Extractor dependency already used for format extraction. It does not embed YouTube, run the site's advertising player, or install an ad blocker. The absence of a watch-page/player visit is the reason this flow avoids watching video advertisements. Service availability and the formats offered for a video still depend on the source.

## Backend contract

`MediaSearch.searchYoutube(query)` accepts up to 200 Unicode characters after trimming. Empty queries, internal control characters, and longer queries receive `INVALID_SEARCH`. Repeated spaces are normalized for the source request. The bridge echoes the exact trimmed request in `query`, exposes the normalized value separately, and includes `requestId` so the UI can discard replies from older searches.

The result contains `serviceName`, `items`, `count`, `limit`, `hasMore`, and `limited`. At most 20 distinct YouTube videos are serialized from the first upstream result page; serialization inspects at most 200 upstream entries. This version has no continuation-page action. A `hasMore` response means the user can refine the query, not that all matching videos were retrieved.

Accepted entries are normal video streams or completed live streams from the YouTube service. Channel, playlist, current live, audio-only, upcoming, paid, and membership entries are omitted. URLs are normalized to `https://www.youtube.com/watch?v=<11-character-id>` and deduplicated. Canonicalization validates the link shape; final download availability is checked when resolving formats.

Titles, uploader names, and upload dates are plain text, with control characters removed and limits of 300, 160, and 100 Unicode characters. Truncation preserves complete Unicode characters. Duration and view count appear only when supplied by the source; a real zero view count is retained. No invented metadata is used.

Thumbnails are optional. Only HTTPS URLs on the explicit YouTube image host allowlist are accepted. The native thumbnail proxy supplies registered result images to the offline WebView at `https://slasher.local/thumbnail/<video-id>`; result actions remain available when an image fails. The main UI has no general network access, and untrusted page content never receives the native bridge.

Search checks interruption before extraction, after extraction, and during serialization. Only transient timeout, connection, or observed public-client bootstrap failures receive one retry. Restrictions, verification requirements, and parsing failures remain visible errors rather than fabricated empty results. The UI and bridge additionally reject stale request IDs; canceling a result picker returns to the search results.

## Validation

Run from the project root:

```bash
rtk proxy python3 scripts/search-regression.py --output qa/search-0.5.0-deterministic.json
rtk proxy python3 scripts/search-regression.py --live --output qa/search-0.5.0-live.json
```

The host harness compiles the actual `MediaSearch.java` and `MediaResolver.java` against the pinned cached extractor dependencies. A temporary desktop `org.json` JAR is used only by the harness and is not bundled in Android. Reports include SHA-256 hashes of the tested Java sources and harness.

On 2026-10-30, deterministic checks passed **49 assertions** covering query and Unicode boundaries, link and image-host validation, exclusion/deduplication, real versus absent metadata, text sanitization, complete-character truncation, archived streams, result and scan limits, and cancellation. The combined live run passed **95 assertions**. It searches for `jNQXAC9IVRw` and `Big Buck Bunny 60fps`, verifies canonical result URLs and the known test video's presence, and audits outgoing host/path/method metadata. Both queries returned 20 videos. The recorded search requests contain `/sw.js` and `/youtubei/v1/search`, with no `/watch` page or `googlevideo.com` playback request. Live results can change as the service changes; the report records the actual response for this run.

The host harness covers extraction and serialization. Device-level search rendering, clipboard, picker, and download checks are recorded separately in the release validation report.
