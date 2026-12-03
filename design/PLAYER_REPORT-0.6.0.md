# Slasher 0.6.0 — native music and video player

The player keeps Slasher's established Taste `true-black-flat` app direction,
seed **2131370210**, double-slash mark, Inter typography and quiet light/dark
palette. Music follows the selected app theme. Video uses a black stage with
white controls so letterboxing and transport remain readable in either theme.
No new direction or dependency was needed.

This is Android View UI, not a WebView page. Browser CSS inspection cannot
measure this surface. The appropriate visual evidence is native Android
screenshots, view bounds and accessibility nodes from the actual application.

## Design and behavior

The music screen answers **“What am I listening to, and what can I do next?”**
Real embedded artwork is shown when present. Without artwork, a neutral record
with Slasher's slash mark identifies the player; it does not simulate a track's
waveform or claim to be its album cover. The title is limited to two lines,
artist and media information remain separate, and elapsed/duration clocks use
tabular digits. The large play/pause control sits between previous/next and
10-second skips. Repeat explicitly repeats the current track, while shuffle,
playback speed and the actual queue remain direct actions.

On music landscape layouts, the utility controls move into the header and the
cover sits beside the title, seek timeline and transport. Portrait uses the
cover above the same controls. A scroll container preserves access on short
screens and with enlarged text, and the artwork yields space before controls.
At 320 dp wide, the normal portrait transport is exactly 272 dp: four 48 dp
buttons + 72 dp play button + two 4 dp margins, inside two 24 dp page margins.

The video screen answers **“Where am I in this video?”** A native SurfaceView
fits the source aspect ratio inside a black stage. Fill is an explicit user
choice and fullscreen has its own control. Controls contain title and media
information, large play/pause and 10-second skips, the seek timeline, speed,
repeat-current-video and the queue. The Activity owns autohide, fullscreen,
playback state and lifecycle; the UI only presents those states and forwards
real actions.

All interactive targets are at least **48 dp**, with content descriptions,
native ripple feedback, keyboard focus and long-press icon tooltips. The seek
bar handles touch release and keyboard/accessibility changes separately so
TalkBack and directional keys also commit the requested seek. Selected repeat
and shuffle actions expose checked state. Active icons use the darker warm
accent on light music screens and the existing brighter accent on black
screens, retaining at least 3:1 non-text contrast against their ground. A missing or failed file uses an
in-place error with retry and close; its content scrolls if required, and the
underlying controls leave accessibility navigation while the error is shown.

Emil Kowalski's guidance is applied through immediate feedback, visible state,
working controls and restraint. No decorative entrances, fake audio motion,
marquee title, Unicode transport symbols or repeated navigation animation was
added. Player icons and the honest artwork fallback are native Canvas geometry.

| Before | After | Why |
| --- | --- | --- |
| Audio and video shared a generic VideoView and system controller | Dedicated music layout and custom video controls around a native surface | The controls match the media and the app's visual system |
| Audio showed a plain two-line placeholder | Real embedded cover art or a designed Slasher record fallback | Gives music a clear identity without fabricated album imagery |
| Filename occupied a small header | Title, artist, format information and clocks have distinct hierarchy | Long names remain readable without pushing controls off the page |
| Playback controls were transient platform UI | Prominent play/pause, seek, skips, real queue and supported options | Common tasks remain visible and consistent |
| Rotation used one basic arrangement | Portrait music stacks; landscape music puts the cover beside transport | Keeps controls reachable on short viewports |
| Playback error used a blocking generic dialog | Scrollable in-place retry/close state | The failure is actionable and retains the player context |

## Implementation boundary

`PlayerUi.java` owns presentation and view state. `PlayerActivity` owns queue,
metadata, speed/repeat/shuffle choices, system bars and lifecycle.
`PlaybackEngine` owns MediaPlayer and audio focus. `player_ids.xml` gives the
native views stable resource IDs for accessibility inspection and runtime QA;
there is no extra test bridge. Identical video sizes do not request layout,
and elapsed labels update only when the displayed second changes.

## Verification

Final installed release: Slasher **0.6.0**, code 6, non-debuggable, on the isolated
Android 14/API 34 emulator. All final runtime JSON reports identify APK SHA-256
`88a80c08ada40f05f0e2c75ab62f31b5f4de7db4f9e45bd4158bee3c172f3574`.

| Evidence | Verified result |
| --- | --- |
| `../qa/android-player-0.6.0.json` | 13 functional checks passed: genuine media/metadata, play/pause, seek/skips, 2×, Home, rotation, queue/repeat, missing-file retry, video/fullscreen/Back, upgrade preservation and released audio focus |
| `../qa/android-player-layout-0.6.0.json` | 4 layout checks passed at 320 dp: light music portrait/landscape, long title with honest artwork fallback, and video in both orientations |
| `../qa/android-smoke-0.6.0.json` | 8 native queue/download regression checks passed on the same release |
| `../qa/android-player-noisy-0.6.0.json` | Dedicated regression scenario passed: normal Home return resumes; background NOISY cancels automatic speaker-playback intent |

`../qa/runtime-0.6.0.json` groups **25 structured native checks** (13 + 4 + 8)
and the separate headset scenario. The headset report has a PASS result, not
an additional checks-array count.

The native screenshots were visually reviewed after the final runtime run.
Music retains its title/artist/album hierarchy and a prominent transport in
[portrait](../qa/release-0.6.0-player-music-portrait.png) and
[landscape](../qa/release-0.6.0-player-music-landscape.png).
[Light music at 320 dp](../qa/release-0.6.0-player-music-light-320.png) preserves
contrast and the same actions.
[The long-title/no-cover case](../qa/release-0.6.0-player-music-long-title-fallback-320.png)
uses two-line ellipsis and the Slasher record fallback without hiding transport.
[Landscape video](../qa/release-0.6.0-player-video-landscape.png) keeps readable
controls over the real generated picture; the
[landscape error](../qa/release-0.6.0-player-missing-file-landscape.png) retains
its message and both actions after rotation. Five supplemental 320 dp captures
and six regular/error captures are retained under `../qa/release-0.6.0-player-*`.

Measured button bounds do not overlap or leave the content area in the captured
states, and accessible names are present. Targets are nominally at least 48 dp;
the smallest measured width is **47.70 dp** at 540 dpi, approximately one physical
pixel of Android layout rounding. The full measurements are in the layout JSON.
These are native View/accessibility measurements: the browser Taste inspector
cannot inspect this surface, so no browser-inspector pass is claimed for it.
The existing WebView interface separately passed **105 regression checks**
(60 base and 45 search), recorded in `.taste-skill` reports.

Runtime fixtures are original 60-second MP3 files encoded at 320 kbps with real
embedded tags/artwork, and a 60-second **320×180, 24 fps AVC/AAC** MP4. They prove
actual MediaPlayer progress, not universal 1080p60 playback performance. The
supplemental 2× observation advanced six media seconds in 3.410 wall seconds;
whole-second labels and inspection overhead limit its precision.

A real review caught saved Home-resume intent surviving a background noisy event.
`android-player-noisy-before-0.6.0.json` reproduces that defect on the older
`0af0c0ae…5a6800d` APK and is **not** a final-release pass. The fixed report above
uses the final `88a80c08…2f3574` APK. NOISY was injected as a protected Android
broadcast by root on the owned emulator; no physical headset was unplugged.

Debug/release/lint passed with zero lint errors and three reviewed legacy
warnings. A new source-ZIP extraction built offline with **46 tasks executed**;
all **45 uncompressed APK entry contents** matched the tested APK. The source
report identifies the staging ZIP, before the final evidence was added, rather
than claiming its digest is the eventual distribution ZIP.

No physical device or audible speaker/headphone evaluation was available; the
emulator runs with `-no-audio`. Real touch feel, hardware codecs/audio routes,
spoken TalkBack, enlarged fonts and interruption by calls/other apps remain
outside this run. Playback is deliberately foreground-only. Detailed evidence,
fixture hashes and limits: [VALIDATION-0.6.0.md](../qa/VALIDATION-0.6.0.md).
