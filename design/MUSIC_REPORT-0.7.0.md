# Slasher 0.7.0 — music hub and collections

The new music hub keeps the established Taste **true-black-flat** direction,
seed **2131370210** from `.taste-skill/upgrade-0.3.0/direction.json`, Inter,
the double-slash mark, inverted primary buttons and quiet light/dark palette.
There was no redraw or new UI dependency. The signature is music's actual cover
art on a flat ground, with clear titles and direct playback actions.

## Screens and behavior

The fifth main navigation destination, **Música**, answers “What can I listen to
next?” Four tabs distinguish suggestions, downloaded songs, albums and playlists.
The desktop sidebar and phone's five-item bottom navigation remain persistent.

**Sugestões** shows actual local recommendations supplied by the native library,
followed by native YouTube discovery. Its source is explicit: “Da sua biblioteca”
and “Descubra no YouTube.” The local cards play actual content URIs. Discovery
queries produce real source results, with Copy link and Download actions; Download
opens the existing MP3/MP4 quality picker without opening the watch page. A query
can be canceled or retried. Loading, actual zero results, errors and timeout have
distinct states. Query and request identifiers reject outdated replies. The
interface limits discovery to 20 validated, distinct results, and says so.

**Baixadas** answers “Which of my downloaded songs should I play or organize?”
Title, artist, album and duration come from native metadata. Search matches title,
artist and album. Native cached artwork uses only
`https://slasher.local/artwork/<64 lowercase hexadecimal characters>`; invalid or
failed artwork becomes the honest Slasher fallback. No stock album image or
external image URL substitutes for a song's cover.

**Álbuns** answers “Which songs belong together?” Albums are user-created groups;
the UI explains that meaning rather than implying that file tags are rewritten.
**Playlists** answers “What sequence should play?” Both types can be created,
renamed, populated, played and deleted. Playlists can also be reordered. Available
and unavailable members remain distinguishable; an unavailable member can be
removed. Counts are computed from actual membership. Collections with more than
50 available songs explain the native limit of 50 songs per playback and invite
the user to choose a song to change the starting point. Deleting a collection asks
explicitly and explains that the music files remain in the library. A song can
also create and populate a new collection directly from its Add action.

An active background session appears as a small **Reprodução atual** strip, with
the real title, artist, artwork and playback state. It sends the native toggle
command and reopens the existing service session. Playback position updates do
not rebuild the strip or the unchanged track list, so keyboard focus remains
stable. No simulated progress, equalizer animation or invented playback state is
shown.

## Larger native player

`PlayerUi.java` increases portrait cover capacity from 320 to **400 dp**, uses
**16 dp** side margins and an **80 dp** primary playback target. Artwork still
yields space to metadata and transport on short displays. At 320 dp, transport
occupies 280 dp (four 48 dp buttons, the 80 dp play button and two 4 dp margins)
inside a 288 dp content area. Landscape keeps the cover beside metadata and moves
utility controls into the header. The scroll container preserves access when
space or text size requires it.

The audio header now includes **Adicionar a álbum ou playlist**, a stable resource
ID and a listener action for the Activity. Minimize is named explicitly. Audio
and video retain their existing native accessibility, seek, queue and error UI.
The native Activity and service own playback and background behavior; browser
inspection cannot verify that surface.

## Design engineering review

Emil Kowalski's guidance is applied to immediate feedback, preserved context,
accurate state and working controls. Frequent navigation and data updates do not
animate. Existing press feedback and reduced-motion support remain in use.

| Before | After | Why |
| --- | --- | --- |
| Music was mixed into the file library | A named music destination with four task-specific tabs | Discovery, playback and organization are easy to locate |
| Library rows had no collection workflow | Add to an album or playlist, or create one from a song | Organizing music stays next to the track |
| Collection membership could include removed files | Missing members remain visible and removable with a real unavailable count | The user can repair their sequence without losing it |
| A native playback poll could rebuild focused rows | Library and now-playing state have separate change signatures | Progress updates preserve keyboard focus and DOM context |
| Starting home search while music search was active could cancel the new request | Music cancels synchronously before the new home request starts | Switching screens keeps the new search alive |
| Replacing a collection dialog could overwrite its return-focus target | Dialog content changes retain the original modal context | Closing the form returns to its original action |
| A recovered library could retain its error message | Successful state reads clear the notice even when tracks are unchanged | Visible status matches the recovered native state |
| Native service status arrived as lowercase `loading` | The hub displays “Preparando música…” for that real payload | A track being prepared is not mislabeled paused |
| Smaller portrait artwork and 72 dp playback button | Up to 400 dp artwork and an 80 dp playback button | The track cover and main action carry the music interface |

## Browser verification

The actual app assets passed **180 real-Chrome checks**:

| Evidence | Result |
| --- | --- |
| `.taste-skill/tests/music-0.7.0/results.json` | 75/75 music checks: discovery, stale replies, cancel/timeout/retry, safe rendering, MP3 picker, actual URI playback, albums/playlists, reorder/missing members, Unicode names, now-playing controls, stable focus, native errors and responsive layouts |
| `.taste-skill/tests/regression-0.7.0/base-results.json` | 60/60 existing base and format checks |
| `.taste-skill/tests/search-0.7.0/results.json` | 45/45 existing search checks |
| `.taste-skill/tests/music-0.7.0/source-lint.txt` | Taste app source lint: 0 FAIL, 0 WARN |
| `.taste-skill/tests/music-0.7.0/inspect/report.json` | Taste real-browser app inspector: 0 FAIL, 0 WARN |

Light and dark captures cover **320, 390, 768 and 1440 px** for suggestions,
downloaded songs and album detail. The 320 px collection form also has a capture.
The inspector separately records desktop, tablet and mobile folds and page
sheets. The UI has one active page heading, no horizontal page overflow, readable
controls, inert modal backgrounds, Back handling and reduced-motion support.
There were no browser runtime exceptions. Previous release evidence remains in
its original directories; the regression runners accept separate output paths.

The browser bridge is explicitly a test fixture, not shipped app data. Its
three songs include long and hostile metadata, two registered artwork paths,
one invalid external artwork path and an unavailable playlist member. A neutral
one-pixel image fulfills the registered artwork requests for offline behavior
tests; those black squares do **not** prove downloaded cover fidelity. Native
metadata/artwork and lock-screen evidence must come from the installed APK.

## Visual review

1. The largest media elements answer the music screen's question: actual songs
   available to play. The selected tab and playback strip provide orientation.
2. Content shares the established canvas edges. Local covers use four columns on
   desktop and two on a phone; downloaded rows become compact lists, and playlist
   controls wrap beneath metadata on narrow screens. Partial local recommendation
   rows reflect the actual number supplied; the app does not invent extra songs.
3. The palette stays neutral. Primary actions use inversion, while actual artwork
   provides track identity. Inter is visible across headings and controls.
4. Counts agree with actual track and collection membership. Missing files have
   an unavailable label, rather than a fake duration or playable row.
5. Empty libraries and collections offer the next useful action; source failures
   are distinct from a legitimate zero-result search.
6. There are no charts, legend swatches or decorative statistics to reconcile.
7. The sidebar folds into five reachable phone destinations. Long titles wrap or
   truncate without pushing actions beyond the viewport, and forms remain inside
   the 320 px viewport.

## Final native evidence

The integrated Android run used the installed, non-debuggable **0.7.0** release
on the isolated Android 14/API 34 emulator. These reports identify APK SHA-256
`2a88935270245053ad7bfe9f06a8a28991ed61545b89dfe90ac0bc4d753269f3`:

| Evidence | Scope and result |
| --- | --- |
| `../qa/android-music-0.7.0.json` | 16/16 integration checks: real collections, native artwork, background/screen-off playback, real Android controls, pause-preserving attachment, queue progression, Stop and original-file preservation |
| `../qa/android-player-layout-0.7.0.json` | 4/4 native layout checks, including 320 dp music and video in portrait/landscape and a long title without artwork |
| `../qa/android-smoke-0.7.0.json` | 8/8 existing queue/download checks |
| `../qa/android-music-hub-visual-0.7.0.json` | Supplemental settled-frame check using real Android tap/text/Back, with rendered image geometry and screenshot provenance |

The final screenshots were visually reviewed. The enlarged player displays the
real [downloaded cover](../qa/release-0.7.0-music-download-cover.png), and the
[downloaded-song list and current-playback strip](../qa/release-0.7.0-music-hub-downloaded-cover.png)
show that same orange/teal image with readable metadata, the actual filter/count
and all five navigation destinations. The supplemental report records this
full-frame PNG's SHA-256 as
`7bacb664433ede532a778a1a0cc143b21ef1a57f9fea56f9479b49db2e5ca954`.
The integration test separately compares the cached JPEG's bytes with the
downloaded MP3's actual APIC payload; independent decoding checks the new 320 kbps
audio, rather than inferring output quality from a label.

The [Android media controls](../qa/release-0.7.0-music-system-controls.png) and
the final [genuine keyguard capture](../qa/release-0.7.0-music-lockscreen-controls.png)
show the same artwork and real transport. The keyguard image contains the large
clock/date and lock affordance, not the launcher; its runtime check also records
media action IDs while notification permission is denied. This proves the tested
emulator's media-session behavior, not every manufacturer's lock-screen layout.

Light music at [320 dp](../qa/release-0.7.0-player-music-light-320.png),
[landscape music](../qa/release-0.7.0-player-music-light-landscape-320.png),
the [long-title/fallback case](../qa/release-0.7.0-player-music-long-title-fallback-320.png)
and [portrait](../qa/release-0.7.0-player-video-320.png)/[landscape video](../qa/release-0.7.0-player-video-landscape-320.png)
retain the intended hierarchy, contrast and control layout. Short layouts use
the native scroll container. The generated video is a 320×180 fixture, so these
captures verify layout and actual playback, not 1080p60 performance across devices.
Browser inspection and native runtime evidence remain separate measurements.
