# Slasher 0.4.0 — MP3 and MP4 quality controls

The format sheet retains the existing Taste `true-black-flat` direction, seed
2131370210, and the Slasher palette and typography. This is a focused component
change, so no new direction was drawn. Emil Kowalski's principles are applied
to the choice order, accurate feedback, focus and direct cancellation; no new
decorative motion or navigation animation was added.

The sheet answers “Which MP3 or MP4 should I save?” using actual resolver
metadata. The source title remains text, MP4 quality sorts by the source quality
height (the shorter frame dimension for portrait video) then frame
rate then bitrate, and a paired MP4 retains its audio URL and MIME metadata at
enqueue. An original MP3 without known bitrate says “Original” instead of
inventing 320 kbps. A short note explains that output quality depends on the
source. The sheet does not claim that a higher output bitrate restores missing
source detail or that a lower-frame-rate source becomes 60 fps.

| Before | After | Why |
| --- | --- | --- |
| Original M4A, WebM and WAV choices were exposed | Only valid MP3 and MP4 outputs are selectable | Matches the requested output policy while leaving internal source metadata intact |
| Video/audio pairs were filtered out of the sheet | Valid MP4 pairs remain selectable with their audio metadata | High-resolution MP4 can include its separate audio rather than become silent video |
| Source order decided quality order | Numeric resolution, FPS and bitrate order MP4 variants; the best has a plain sublabel | The highest real available quality is visible first |
| MP3 conversion displayed 160 kbps | MP3 conversion displays 320 kbps and uses the real 320 kbps encoder | The label agrees with the actual produced file |
| Missing rate metadata could invite a guessed quality label | Original MP3 has an explicit unknown-rate “Original” label | Avoids a false quality claim |
| Queue knew only downloading and MP3 encoding | `merging` remains active with actual `mergeProgress`, progress semantics and Cancel | Downloading both tracks is distinct from publishing the final MP4 |
| A missing explicit enqueue API could fall back to a source-only download | Conversion requires the native format API and reports an update action if absent | Prevents renaming a downloaded source from masquerading as conversion |

## Checks actually run

- `node --check app/src/main/assets/app.js` passed.
- Taste source lint passed with **0 FAIL, 0 WARN**.
- Browser UI regression passed **60/60 checks**. The earlier 43 checks remain,
  with the audio-output assertion updated to the requested MP3-only policy.
  Added checks cover MP4 merge state/count/progress/cancel, forbidden output
  containers, quality order, portrait dimensions, paired enqueue metadata, original MP3 rate honesty,
  and refusing a conversion through a URL-only bridge fallback.
- The quality sheet was checked in light and dark themes at **1440×900,
  768×1024 and 390×844**. All six layout checks passed, with the entire dialog
  inside the viewport and no horizontal document overflow.
- Screenshots at those widths, the phone format sheet and merge queue were
  opened and reviewed. Choices, source-quality note, rate/FPS labels and Cancel
  remain visible. The long quality note wraps naturally on the phone.

Evidence: `.taste-skill/ui-smoke-results.json`,
`.taste-skill/tests/quality-{light,dark}-{1440,768,390}.png`,
`mp4-mp3-quality-390.png`, `mp4-merging-390.png` and `mp3-formats-390.png`.
Fixtures remain confined to the browser harness and do not ship as app data.

## MP3 encoder verification

The actual `Mp3Converter` now sets LAME CBR to 320 kbps and encoder quality to
0, defined as best in the pinned jump3r `LameGlobalFlags` source. Source sample
rate and mono/stereo handling are retained. All **11 converter/error checks**
passed, covering six generated WAV input cases and cancellation/error/source
preservation. Independent libmpg123 decoding verified all six outputs as real
MPEG Layer III at **320 kbps**, non-silent, with the expected channels, sample
rates and 2.0376/2.0400 second duration. Results:
`qa/mp3-0.4.0/host-320/independent-decode-results.json`.

The independent verifier accepts `--expected-bitrate`, defaulting to 320; use
`--expected-bitrate 160` when reproducing older fixtures. The Android AAC
roundtrip harness also checks `MediaFormat.KEY_BIT_RATE == 320000`. Its runtime
result, native MP4 muxing and complete APK queue checks are recorded by the
separate Android validation round, not inferred from these host/browser tests.

## Limits

The UI can only offer quality returned by the source. It does not manufacture
1080p or 60 fps and does not treat an extension change as media conversion.
These checks use desktop Chrome and host-generated audio; physical-device
behavior and native mux compatibility require the final Android tests.
