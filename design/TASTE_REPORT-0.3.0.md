# Slasher 0.3.0 — frontend redesign

The main experience now begins with finding media: a compact search/link field,
quick access to media sites, a searchable Sites destination, the actual recent
library and the real download queue. Four primary destinations put Início,
Sites, Downloads and Biblioteca together; Ajustes is a header utility. This
adopts the browse → choose → save → play organization requested from Snaptube
while retaining Slasher's own mark, code, typography and visual system.

## Direction and data

Taste's app-screen workflow dealt **true-black-flat**, seed **2131370210**,
using `--app --kind community --theme dark --screens home,list,settings
--keep palette,type`. No redraw was needed. The black ground, neutral surfaces,
Inter font and existing coral on actual storage/download progress were retained.
The ruled T-frame uses a 224 px desktop sidebar and equal 29 px canvas gutters;
its navigation becomes a four-item bottom bar on tablet and phone. Inversion
makes the main action primary; active navigation uses brightness.

Slasher's paired slash is its face. Its signature interaction is a single field
that sends a typed title to the selected site's public search page or sends a
media link to actual format resolution. The screen has no invented remote feed,
recommendations, thumbnails, popular counts or downloaded files.

The data inventory is deliberately concrete:

- Five extractor-backed service entries are YouTube, SoundCloud, Bandcamp,
  PeerTube and media.ccc.de. “Consultar formatos” describes an action, not a
  promise that every item on the service works.
- Internet Archive describes embedded public media when available; Vimeo,
  TikTok, Instagram and Facebook are browser entries with explicit limits.
- Site-category counts are computed from the same directory array as the rows.
- Library rows, MIME types, sizes and dates come from native-accessible files.
- Recent rows are ordered from the actual library and capped at three.
- Queue state and conversion progress come from native download records.
- Library and active-download counts are derived from those same records.
- Storage is reported by Android; the browser preview shows a dash when unknown.
- New installations stay empty and put import/add-link actions at that state.
- Test fixtures live only in the browser harness, outside production assets.

| Screen | First question | Lead answer or action |
| --- | --- | --- |
| Início | What do I want to find or save? | Search/link field, selected public search service, quick sources |
| Sites | Where can I browse next? | Real directory, category/search filters, explicit source capability |
| Downloads | What is happening to my files? | Native queue and conversion phases, cancel/retry/open/remove |
| Biblioteca | Which files can I play? | Actual files with search/type/sort and playback/share |
| Ajustes | How should the app use my device? | Existing persisted appearance, connection and file-access settings |

## Emil Kowalski review

| Before | After | Why |
| --- | --- | --- |
| Tall add-link panel and storage panel led the phone home | Compact omnibox, site access and actual recent media lead | The next media job is visible earlier; storage becomes secondary |
| Four home shortcuts with no directory | Ten searchable site entries with real category counts | Browsing has its own destination and carries useful source context |
| URL-only field | Search service selector; HTTP links, bare domains and pasted share text route correctly | One entry point matches how people arrive with either words or a link |
| Ajustes occupied a primary bottom destination | Sites is primary; Ajustes remains one tap away in the header | Daily browsing, saving and playback share the main navigation |
| Global hover rules | Hover styling gated by `(hover:hover) and (pointer:fine)` | A touch press does not leave a mouse hover state stuck |
| Translate-down button press | 120 ms `scale(.97)` press feedback, suppressed for keyboard focus | Immediate pointer feedback without delaying repeated keyboard work |
| Smaller mobile field fonts | 16 px inputs/selects for coarse pointers, zoom retained | Avoids focus zoom while preserving accessibility |
| Modal left background scroll/interactions available | Body scroll lock, inert background, existing focus trap and Back handling | The sheet owns the active interaction and closes predictably |
| Forced smooth scrolling to link input | Immediate focus/scroll | Frequent navigation remains direct and honors reduced motion |

No decorative entrances, spring effects, animated list navigation or invented
loading percentages were added. The spinner still indicates a real resolution
request. The system reduced-motion preference disables transitions/animations.

## Verification

- `node --check app/src/main/assets/app.js` passed.
- Taste source lint: **0 FAIL, 0 WARN**.
- Browser functional regression: **43/43 passed**, preserving all 29 previous
  checks and adding catalog filters/counts/reset, native browser routing, encoded
  search queries, bare HTTPS addresses, shared-text URL extraction, unsafe-scheme
  rejection, four primary tabs and native Back from Sites/settings.
- Separate light-theme review: **18/18 passed** — all five routes at 1440, 768
  and 390 px, plus reduced-motion checks at each width. Each route has one visible
  h1 and no horizontal page overflow.
- MP3 source/original format distinction, source metadata at enqueue, actual
  conversion state/progress, cancellation, retry and late callback handling
  remain covered by the functional suite.

| Taste rendered gate, all three widths | FAIL | WARN |
| --- | ---: | ---: |
| Início | 0 | 0 |
| Sites | 0 | 0 |
| Downloads | 0 | 1 |
| Biblioteca | 0 | 1 |
| Ajustes | 0 | 0 |

The two warnings are desktop `hero-void` measurements for a genuinely empty
queue/library, the same justified first-run condition as 0.2.0. Empty lists keep
their action and explanation; fake rows are not introduced to fill the window.
No inspector failure or allowance was hidden. The 0.2.0 before home also had
zero failures/warnings, so its numerical gate is unchanged while the task order
and browsing capability are substantially different.

Evidence:

- `.taste-skill/before-0.3.0/`: before home at three widths.
- `.taste-skill/upgrade-0.3.0/direction.json`: dealt direction and seed.
- `.taste-skill/after-0.3.0/{home,sites,downloads,library,settings}/`: actual
  inspector measurements and screenshots at all three widths.
- `.taste-skill/after-0.3.0/light/`: the five light routes at all three widths.
- `.taste-skill/ui-smoke.mjs` and `ui-smoke-results.json`: 43 functional checks.
- `.taste-skill/ui-review.mjs` and `ui-review-results.json`: light/overflow/motion.
- `.taste-skill/tests/mp3-*.png`: actual format, conversion and retry states.

## Visual critique

The before and after home fold images, all fifteen dark route fold images, and
the phone light home/catalog/settings images were opened and reviewed. The
search action now leads the home and is the first frequent job; the source
selector and quick sites answer where to go next. Each route keeps matching
canvas edges, one readable title and folded navigation. Light and dark surfaces
retain readable controls. Real zero counts stay zero; missing storage stays a
dash. Counts follow the filtered rows and the conversion bar follows its stated
percentage. There are no chart legends to reconcile.

The first review exposed long placeholder labels clipping at phone width;
shorter labels now fit without shrinking field text. Source capability copy
separates extraction actions from browser-only entries. The MP3 format/retry
sheets fit the phone, retain visible reasons/actions, and dismiss older toasts
before opening. The familiar media-tool structure remains intentional; it is
not a claim of visual identity or full functional parity with Snaptube.

Final internal scores: design 7.5, usability 8.0, creativity 7.0, content 8.0.
The product-specific interaction is stronger, while the overall visual language
is deliberately restrained. The remaining desktop empty-list space is the main
visible limitation.

## Device limits

CSS and Chrome verify safe-area declarations, viewport behavior, input sizes,
hover gating, semantics, overflow and reduced motion. A real physical phone was
not used in this frontend pass. Sticky touch hover, keyboard behavior, safe-area
feel and gesture latency still require hardware confirmation; the parent APK QA
records the isolated Android emulator checks separately. This report does not
claim every site can be downloaded or that browser shortcuts are extractor
integrations. No external photographs, logos or Snaptube assets were used.
