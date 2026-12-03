# Slasher 0.8.0 — lyrics in the music player

The lyrics interface keeps the existing Taste **true-black-flat** direction,
Inter typeface and neutral light/dark surfaces. No direction was redrawn and no
UI or animation dependency was added. Actual lyric text is the largest element;
source, timing and playback controls support reading it.

## Native flow

**Letras** is the fifth item in the music player's tools row. At 320 dp, five
equal controls fit inside the 288 dp content width. Landscape places the tools
in the header. The existing cover, transport and background service remain the
same playback session.

The action opens a full-height native reader with the song title, source and
status, **Buscar**, **Editar**, **Acompanhar**, lyric content, timing adjustment
and music transport. Closing the reader does not pause or restart music.
Search and editing use named native fields and explicit save/cancel actions.

Timed LRC lines use the actual media position every 250 ms. The active line has
stronger text and a quiet raised ground. There is no decorative animation or
invented timing. Tapping a line seeks to its timestamp including the saved user
adjustment. Positive adjustment delays lyrics; negative adjustment brings them
forward, in 0.5 second steps with a reset action. Plain text is identified as
**Sem sincronização**, remains readable and selectable, and has no timed controls.

Automatic following stops when the reader is scrolled manually. **Acompanhar**
returns to the current line. Updates preserve the list rather than replacing it
every playback tick. The reader stops its polling while the Activity is hidden,
then takes the current playback position when resumed.

## Correct state and editing

Queued/loading, saved synchronized text, plain text, instrumental, unavailable,
connection failure and empty state have distinct messages. Saved text stays
visible during an explicit new lookup, and retained-content errors appear as a
quiet status line. Search allows correction of title and artist; it also works
after a saved lyric has been removed.

The editor accepts ordinary text or timestamped LRC. Its explanatory copy states
that plain text does not follow playback. Save targets the URI and title captured
when the form opened. Track selection is checked before each action, so a song
change between playback pulses cannot associate the preceding song's text with
the new one. Form generations prevent an old asynchronous reply from replacing
a newer editor, search form or dismissed reader. Repository request guards also
protect manual edits from older automatic replies.

## Design engineering review

| Before | After | Why |
| --- | --- | --- |
| Music had no lyric view | A named action opens a reader attached to the current session | The feature is discoverable next to playback controls |
| No distinction between text and timings | Synced LRC follows the engine; plain text is explicitly unsynced | The interface promises only the timing data it has |
| Reader actions could use a document from the prior 250 ms pulse | Actions resolve the current URI before using stored text | Rapid next-track interaction cannot edit the wrong song |
| Clearing saved text could block an explicit new search | Buscar remains available after removal and for manual text | A user can correct the song metadata and try again |
| A late save/search response could rebuild a newer form | Form and dismissal generations reject stale UI replies | New input and user context remain intact |
| LRC gaps were labelled as instrumental | Empty timed lines use a neutral interval marker | A missing lyric line does not establish instrumentation |

## Accessibility and verification scope

Native controls have stable IDs and nominal targets of at least 48 dp. Fields
have programmatically associated labels; lyric lines expose their seek time and
the active line through selection and accessible descriptions. Active-line
changes are not live-region announcements, avoiding repeated screen-reader speech.
The interface supports first-strong text direction and bounded long titles.

This is Android View UI. Browser/Taste CSS inspection of the app's settings does
not measure the native reader. Final native functional checks, measured bounds,
screenshots and exact release provenance belong to the Android validation report.

## Final native review

The frozen release APK is `e8d9c76dcded2e2f986dd55b7be87bc25ef7019438aad92af553e1f67333e1e3`.
Fourteen native feature checks passed: automatic lookup before player opening,
opt-out, editing, actual-clock following, paused seek, offsets/tap seek,
scroll/follow, plain text, removal/search, track-specific text, background and
offline persistence, and 320 dp bounds. The final file-integrity assertion was
not completed after a harness path-quoting issue and emulator failure; this is
recorded as a validation limitation, not a successful assertion. The eight
older queue regressions were not repeated on 0.8.0.

Reviewed captures are `qa/release-0.8.0-lyrics-synced-portrait.png`, `plain.png`,
`offline-cached.png`, `light-320-portrait.png` and `320-landscape.png` with the
same release prefix. Only original test lyrics appear in these captures.
The light 320 dp reader keeps the verse and timing/transport controls readable.
The following-state label can ellipsize within its bounded control, retaining
its full accessible description. Landscape has one fully readable verse in
its short viewport and all search, edit, follow, timing and transport controls
remain reachable. No overlap or out-of-window control was found in that review.

The web settings retain the established layout and pass 183 browser regression
checks plus 8 responsive cases; Taste app inspection found no findings. Native
review uses Android captures and measured bounds, independently of browser CSS.
Complete counts, artifact hashes and scope are in `qa/VALIDATION-0.8.0.md` and
`qa/android-lyrics-0.8.0.json`.
