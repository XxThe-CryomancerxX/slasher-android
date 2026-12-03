# Download throughput in Slasher 0.5.0

Large compatible files now use four parallel HTTP byte ranges. This can improve throughput when the source limits each connection. There is no universal speed multiplier: network capacity, server limits, Android scheduling and available storage still determine the result.

## Transfer selection

The persisted network job first requests exactly byte 0. A file qualifies only when the source returns HTTP 206, an exact `Content-Range`, an identity body, a known size of at least 2 MiB, and a reliable validator. A strong quoted ETag is preferred; Last-Modified is accepted only when the server Date is at least 60 seconds later. Unknown sizes, ignored ranges, weak validators, compressed replies and smaller files use Android DownloadManager.

One accelerated file runs at a time, with four connections. Every part carries `If-Range` and must return the exact requested start/end/total, the original validator and the exact byte count. Parts are concatenated without recompressing the media. The completed file is published only after all parts and the assembled length pass validation. MP3 encoding stays at 320 kbps; MP4 muxing preserves the source packets, resolution and frame rate.

Paired MP4 downloads accelerate only when both video and audio qualify. Video uses four ranges, then audio uses four ranges; the existing muxer joins them. Otherwise the existing two DownloadManager transfers run concurrently.

## Queue and background behavior

HTTP probing, range transfers and assembly run in a persisted JobService outside the activity and repository lock. Existing queue limits, Wi-Fi/unmetered policy and roaming restrictions apply. API 26 remains supported. Each attempt has private hidden temporary paths; cancellation, deletion and retry cannot publish a stale attempt. Progress is bounded and monotonic for the active attempt.

If Android interrupts the job, or a new process finds an unfinished parallel transfer, the next job switches that attempt to DownloadManager. This restarts that file once using Android's managed transfer rather than continually restarting range parts after job time limits. Unsupported or changed range replies also fall back. Closing the activity alone does not cancel a running job. Theme changes do not restart downloads. Canceling one active attempt continues the same job with the next queued attempt; only an OS job stop triggers background retry/backoff.

## Reproducible host verification

Run `python3 scripts/range-regression.py` with JDK 17+ (the harness uses the installed host JDK; Android bytecode compilation remains Java 17). No new Android or Python dependency is needed. The test compiles the production `RangeDownloader.java` directly and serves seeded 8 MiB fixtures from localhost.

The generated `qa/range-regression-0.5.0.json` records the production source digest, byte SHA-256, timings and observed connection count. The controlled server delays each 16 KiB response chunk by 4 ms, independently per connection. This measures the benefit under a per-connection bottleneck, not an external YouTube download speed. Cases cover supported strong ETag and Last-Modified, redirected source, no ranges, weak/missing validators, small files, unknown totals, malformed and changed ranges, changed validators, truncated/extra bodies, compressed replies, interruption, callback failure and temporary-file cleanup. Runtime Android checks are reported separately by the release validation.
