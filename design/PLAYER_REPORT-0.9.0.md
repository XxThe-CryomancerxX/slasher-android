# Slasher 0.9.0 — artwork-led playback

The user reference is a 1440×2918 supplied screenshot, SHA-256
`26c53283a84e539088759756b2cac9bf2fef0ddc06ce657bd8c62400fb0e94eb`.
Its observable composition has a softly defocused artwork field above a compact
cover/title/artist row, timeline, large primary transport and lower utility row.
The image does not establish the reference application's implementation or
runtime behavior. REA evidence from the parent investigation is separate from
these image-derived layout observations.

## Implemented native layout

Music uses the actual track's artwork as a full-bleed softened background, with
static top/bottom dark scrims for white control contrast. No red placeholder,
stock image, Spotify name, fabricated artist information or output device is
introduced. Missing artwork gets a neutral dark field and the existing Slasher
thumbnail fallback. The music surface uses dark photo chrome even when the rest
of the app is light; native system bars retain white icons on black.

The header has a working minimize action, “Sua música” and an overflow menu.
A 52 dp real cover and title/artist row sit near the lower third. The 52 dp compact
timeline preserves a 48 dp seek target; noninteractive elapsed/duration labels
share its lower area. An 80 dp white play control is flanked by previous/next,
shuffle and repeat. Selected shuffle/repeat use the reference's green only for
real state. The lower row has the MediaPlayer’s actual routed-device label when it is
available, actual album information, Letras, Share and Queue. “Reprodução local”
is the fallback when the active device is unknown. The plus action opens the existing album /
playlist workflow. Unsupported X/dislike/save indicators from the screenshot
are not shown as fake state.

The overflow menu preserves speed selection, ±10 second jumps, lyrics, collection
addition, sharing and queue access. The video stage, controls and surface sizing
remain on their existing layout. Playback, focus, service, media session,
background continuity and the lyrics reader remain owned by the existing code.

Portrait anchors a typical 264 dp control stack below the large artwork field,
placing single-line metadata around 65% of a 749 dp viewport. Long titles expand
within a two-line bound. At 320 dp width the main transport is 280 dp wide and its
smallest actionable target is 48 dp. Landscape moves lyrics/share/queue into the
header and uses a compact body; very short windows retain scroll access rather
than hiding controls. Integrated API26 bounds passed for portrait, 320 dp and
landscape: play is 80 dp and the checked secondary targets are at least 48 dp.
Captures and accessibility XMLs are retained under `qa/player-0.9.0/`.

## Rendering and lifecycle

ArtworkBackdrop downsamples new source art to at most 96 pixels on its longest
side and performs two separable blur passes on its own single worker. The
original bitmap is never modified or recycled. Generation and interruption
checks prevent a previous track from appearing after a newer one. Release
cancels queued work and drops references. Playback frames only draw the prepared
small bitmap and static gradients; they never decode, blur or query the network.
On API28 and above while playing, the routed device is read from MediaPlayer.getRoutedDevice, never inferred from
available outputs. API26/27 and paused/unknown routing use the local fallback. This read is limited to once per second while the Activity
is visible; its getter changes no playback state and requires no new permission.
Identical artwork pointers are ignored. Unchanged title/artist/state values do
not force repeated TextView layout. There is no animated blur or decorative
background motion.

## Design engineering review

| Before | After | Why |
| --- | --- | --- |
| Large square cover with controls stacked directly below | Soft artwork field and compact identity row above bottom transport | Follows the supplied reference's composition |
| Header exposed several secondary actions | Minimize, context and a named overflow menu | Keeps the image and song identity primary |
| Warm selected-state accent | Green only on real shuffle/repeat state | Reflects the reference without pretending a saved/favorite state |
| A row of equal playback tools | Primary 80 dp play, adjacent track controls, utility row | Gives the frequent action a clear visual weight |
| Artwork assigned repeatedly with every snapshot | Same-pointer short circuit and bounded off-main preparation | Prevents repeated image work during playback updates |
| Music chrome followed the app canvas color | White controls over a dark contrast scrim | Keeps arbitrary bright artwork readable |
| Possible temptation to copy the reference's output device | Actual MediaPlayer route, with an honest local-file fallback | Does not misrepresent an available device as the active route |

## Verification scope

The actual modified PlayerUi, PlayerActivity, ArtworkBackdrop and the narrow
PlaybackEngine route getter passed host javac type checking against Android 34
and the existing application types. The integrated AGP debug/release builds and
lint then passed, with zero lint errors. The installed final APK was pulled and
its hash matched the frozen release. Native captures show the real artwork and
the reference's composition; white system icons, image contrast and the control
hierarchy passed a read-only raster review. A fixture album is literally named
“Reprodução local”, explaining its coincidence with the API26 route fallback.
Final functional results are recorded in `qa/android-player-0.9.0.json` and
`qa/VALIDATION-0.9.0.md`. These native observations are separate from the web
regression suite; no physical-device frame-rate claim is made here.
