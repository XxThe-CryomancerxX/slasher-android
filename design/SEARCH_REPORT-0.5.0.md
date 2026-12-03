# Slasher 0.5.0 — YouTube search results

The search screen keeps the established Taste `true-black-flat` direction,
seed **2131370210**, Inter typography, Slasher slash mark and neutral light/dark
palette. This is an app-screen extension, not a new brand direction; no redraw
was needed. Emil Kowalski's component guidance shapes the immediate actions,
focus restoration, cancellation and honest feedback. Existing 120 ms press
feedback remains; search, keyboard submission and result rows receive no
entrance animation. Reduced motion disables interaction travel.

## The job and the data

The screen answers **“Which YouTube video do I want to save?”** The next question,
“Which MP3 or MP4 should I save?”, remains in the existing format sheet.

- The objects are public YouTube video results, not playable embeds.
- Each result has a canonical video URL, title and uploader.
- Duration is a clock, views are counts, and upload time is source text.
- Unknown metadata is omitted; a real zero is displayed as zero.
- Native search returns at most 20 results; the UI also validates and bounds them.
- The primary jobs are copying a link and choosing its download format.
- A phone is the main viewport; desktop uses the same list with actions to the right.
- Slasher's mark and quiet navigation give the screen its existing product identity.
- Thumbnails represent the actual result, fetched through the native bounded image path.
- The signature element is the pair of visible **Copiar link / Baixar** actions beside every result.

The idea: **Slasher turns a YouTube result into a direct link-and-format choice.**
The live interaction is native search followed by copy or the MP3/MP4 sheet,
without loading a video page or creating a player.

## Changes

| Before | After | Why |
| --- | --- | --- |
| A YouTube word query opened the service search page in the browser | It opens a native-backed results list inside Slasher | Copy and download are available before opening any video |
| The compact YouTube shortcut opened the browser | It focuses the in-app YouTube search field | Gives the new function a visible entry point |
| Downloading required entering a video URL first | Each result has an explicit Baixar action using the same resolver | Preserves actual MP3/MP4 quality choices and queue behavior |
| Picker retry resubmitted the home input | Retry retains the selected result URL | An unrelated home query cannot replace the chosen video |
| Search had no request state in the interface | Loading, cancel, timeout, error, empty and retry states are explicit | Slow or failed network calls do not look like valid empty results |
| New replies could have replaced a newer query | Both request ID and exact query must match | Late replies and canceled searches cannot overwrite the current screen |
| There was no copy confirmation | Native clipboard success or failure supplies the toast | “Link copiado” is only shown after a successful response |
| A missing picture could have blocked a row | Image failure removes the picture while preserving both actions | Metadata and download remain useful when the thumbnail fails |

The main WebView keeps network loads blocked. The UI accepts only the native
virtual thumbnail path for the same 11-character video ID, never a remote
thumbnail URL. No iframe, video element, autoplay or watch-page navigation is
created by searching, copying, or asking for formats. The explicit browser
option on a resolver error remains a separate user action. SoundCloud and
Bandcamp word searches retain their existing browser behavior.

On a 390 px viewport, the content is 350 px wide: 112 px thumbnail + 14 px gap
+ 224 px text. Actions occupy a second row, aligned to the right. On a 320 px
viewport, the thumbnail becomes 98 px and the text gets 170 px after the 12 px
gap. Every result action is at least 44 px tall. Long titles use two lines;
metadata wraps without widening the document. Copy and format cancellation
leave the result list intact. Queue polling does not replace search rows or
steal keyboard focus.

## Checks actually run

- JavaScript syntax check passed.
- Taste source lint: **0 FAIL, 0 WARN**. The two zero-padding sites carry a
  documented exemption because they format real video clocks, not index labels.
- Existing browser regression: **60/60 passed**, including MP3-only audio output,
  real MP4 quality order, paired audio metadata, queue phases and browser routes.
- New browser search regression: **45/45 passed**. It exercises search routing,
  loading and cancel, exact query/request correlation, stale replies, bounded
  timeout, source errors versus empty results, native update errors, URL and
  thumbnail validation, plain-text rendering, clipboard failure, direct resolve,
  format retry for the selected video, MP3 conversion metadata and queue navigation.
- The same harness checks native thumbnail interception through Chrome's test
  request interception. That is a browser simulation; native fetching is verified
  separately by the Android validation round.
- Search layouts passed in light and dark at **1440×900, 768×1024, 390×844 and
  320×700**. The document has no horizontal overflow, actions stay inside the
  viewport, and headings retain one current `h1`.
- Reduced-motion behavior and absence of JavaScript exceptions passed.
- Taste rendered app inspector: **0 FAIL, 0 WARN**, at **1440, 768 and 390 px**.
- All six formal inspector images, eight theme/width images and the phone error
  image were opened and reviewed after the final UI change.

Evidence: `.taste-skill/tests/search-0.5.0/results.json`,
`inspect/report.json`, `results-{light,dark}-{1440,768,390,320}.png`,
`error-390.png` and `.taste-skill/ui-smoke-results.json`.

Reproduce with `rtk proxy node .taste-skill/tests/search-ui.mjs --inspect`.
The test server and Chrome profile are temporary and are closed on completion.
For visual review, the harness can use `/tmp/slasher-search-thumbnail.jpg`, a
local copy of the public [Me at the zoo thumbnail](https://www.youtube.com/watch?v=jNQXAC9IVRw)
by jawed. That downloaded image is not bundled in the app or source assets;
a generated 1 px PNG keeps behavioral checks independent of that optional file.
Stock inspector screenshots intentionally exercise the unavailable-thumbnail
fallback because they do not run Android's native image interceptor.

All four browser result records are **test fixtures**, including the zero views,
hostile markup-looking text, missing metadata and mixed-script long title.
They are never installed as product data and are not claims about actual videos.

## Render critique

ROUND 1

Seen in one second: YouTube results with two clear actions on every row.
Idea: make a search result the place to copy a link or choose a saved format.
Live thing: native search and direct result actions.
Layout words: shell=quiet navigation / query=form / results=list / format=sheet.
Scores: design 7.0 · usability 7.5 · creativity 7.0 · content 8.0 → overall 7.3.
Caps applied: app-screen rules; marketing imagery and motion floors do not apply.
Top three problems and fixes:

1. The initial phone preview used 10 px duration labels. They are now 11 px.
2. The original compact search submit hid its label with `font-size: 0`. A
   semantic text span now retains a readable text size and is visually clipped
   on phones; the arrow keeps the original compact control geometry.
3. A recent queue toast could cover lower result actions in a new search.
   Starting another search now dismisses that stale toast.

ROUND 2

Seen in one second: a YouTube query followed by usable result actions.
Idea: make each result actionable without a video page.
Live thing: copy or select the actual available MP3/MP4 format.
Layout words: shell=quiet navigation / query=form / results=list / format=sheet.
Scores: design 7.5 · usability 8.0 · creativity 7.0 · content 8.0 → overall 7.6.
Caps applied: app-screen rules. The result-row composition is deliberately
familiar, so creativity stays at 7.0.
Remaining limits: failed thumbnails leave a quiet empty image field; long
result titles are visually clamped to two lines; the 20-result search is refined
with another query rather than a pagination control. None hides the two actions.

This report covers source and browser UI checks. Android release behavior,
clipboard access, actual video resolution/conversion, background transfers and
network throughput belong to the release runtime report. Physical-phone touch
feel and keyboard behavior have not been verified by this browser harness.
