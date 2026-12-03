# Slasher 0.9.0 — lyric follow motion

The motion follows the existing Taste/Emil design and Android Views. The `animate`,
`animation-performance` and `emil-design-eng` skills guide the decision: this is
frequent functional content movement, explicitly requested to preserve reading
orientation. The active lyric changes immediately from the actual player clock;
only the viewport's short travel is animated. Keyboard navigation, initial
loading, seeking, track replacement and catch-up after returning remain immediate.

## Diagnosis and change

| Before | After | Why |
| --- | --- | --- |
| Each active-line change called `setSelectionFromTop` | Ordinary adjacent playback transitions use one 220 ms native scroll | The next verse moves into reading position without a jump |
| Visible rows were all rebound for each line transition | Only the previous and current visible rows change highlight | Text/layout work is independent of the document's 2,000-line bound |
| Every bind replaced text and drawables | Unchanged text stays in place; each recycled row owns cached active/idle backgrounds | Avoid unnecessary text measurement, allocations and redraws |
| A full text/status signature was rebuilt on each repository refresh | Immutable document strings are compared without concatenating lyrics; status updates do not reset the list | Long lyrics and temporary lookup errors preserve reading context |
| Any touch movement could disable follow | Touch slop distinguishes a tap from a drag; a real drag/wheel/keyboard scroll stops following | Ordinary taps remain predictable and manual reading stays under user control |
| A native fling and return-to-follow could compete | Return-to-follow first ends the native fling, then owns its bounded motion | No two scrollers move the same viewport |
| Animation could outlive a reader, track or layout | Touch-down, seek, editor/search entry, pause, dismissal, track and layout changes cancel queued/running motion | Old callbacks cannot scroll a new song or form |
| Rotation could leave both candidate rows unrealized and a numeric conditional unboxed null | Explicit nullable distance branches fall back to immediate alignment | Keeps the reader safe while its rows are being recreated |

## Ingredients

- Driver: Android `ValueAnimator`, frame callbacks routed to the native
  `ListView.scrollListBy` viewport. Native ListView continues recycling rows;
  the implementation does not animate view sizes or create a view for every line.
- Nominal duration: **220 ms**. Curve: `PathInterpolator(0.23, 1, 0.32, 1)`.
- Clock: the existing **250 ms** actual media-position sampler, not a second
  lyric timer. It handles normal and 2x player-clock progression independently
  of the animation's display frames.
- Gate: adjacent active verse, ordinary forward playback, a recent clock sample,
  and travel no farther than one viewport. First load, backwards/jump seeks,
  multiple skipped verses, stale samples and larger distances snap immediately.
- Explicit Acompanhar may animate a short return even while music is paused;
  large returns snap directly to the real current line.
- Interruption: touch-down cancels immediately; dragging stays in manual mode
  until Acompanhar. Animations do not turn manual follow back on after a fling.
- Reduced motion: `ValueAnimator.areAnimatorsEnabled()` and touch exploration
  disable smooth travel. The current state remains available through immediate
  alignment and the existing accessible line descriptions.

The anchor moves toward the top when a verse or a short landscape viewport
needs more reading room. Text without LRC keeps its ordinary selectable scroll
view; it receives no timing or automatic motion. Offset updates refresh visible
seek descriptions without rebuilding the lyrics.

## Verification

`scripts/lyrics-motion-regression.py` compiles the production
`LyricsFollowMotion.java` and `LyricsDocument.java`. **38 assertions passed**,
covering real parsed LRC transitions at normal/2x clock progression, paused and
backwards seeks, skipped lines, large jumps, disabled motion, explicit follow,
clock stalls, small corrections, landscape anchors and numeric bounds.
`qa/lyrics-motion-0.9.0.json` retains the exact source hashes.

The reader and policy also compiled in an isolated `javac --release 17` pass
against Android SDK 34 and the project's generated resources/classes. This did
not run project Gradle or access an emulator. The parent release build and native
QA remain responsible for the final integrated APK.

The corrected APK's integrated API26 run observed 129 accessibility samples
across four adjacent active verses. A current line occupied Y positions
292→287 within an 81-pixel row, recording a partial travel rather than only a
whole-row snap. This slow software observer did not capture every animation
frame. Dragging stopped following and the explicit Acompanhar action resumed
it. Raw samples are retained in
`qa/player-0.9.0/lyrics-adjacent-motion.json`; the aggregate and final additional
checks are in `qa/android-player-0.9.0.json`.

Native rotation testing exposed the nullable-distance crash in the initial
candidate. That trace and APK provenance are retained under
`qa/player-0.9.0/attempt-98dea59d/`. The final implementation uses explicit
branches to retain a missing distance until the snap fallback; it does not use
a numeric ternary that can unbox null. The affected native flow passed again on
the corrected APK, including the rotation reproducer, backwards seeking and
animator scale zero. Per-check APK hashes are retained in the final report.

The host harness proves policy/clock behavior; the emulator observations prove
native intermediate movement and interruption. Neither proves physical-device
frame rate, listening quality or TalkBack speech. A mid-range physical phone
recording remains necessary before making a smooth-frame-rate claim.

Android APIs: [native viewport scrolling](https://developer.android.com/reference/android/widget/AbsListView#scrollListBy(int))
and [system animator policy](https://developer.android.com/reference/android/animation/ValueAnimator#areAnimatorsEnabled()).
