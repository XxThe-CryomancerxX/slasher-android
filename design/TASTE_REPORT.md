# Slasher — Taste design and verification report

## Brief and direction

Slasher is an original Android media manager with four working destinations: Início, Downloads, Biblioteca and Ajustes. The UI is bundled HTML/CSS/JavaScript inside the native Android app; it is not a skin applied to the Snaptube APK. No Snaptube code, images, fonts, icons or animation assets were reused.

Taste Skill app-screen workflow was used, not the marketing-page workflow. `draw.mjs --app --kind community --theme dark --screens home,list,settings` offered `data-terminal` and `true-black-flat`. **True-black-flat**, seed **1496758946**, was chosen because this is a personal media app used on a phone, including evening sessions. No direction or shell redraws were made.

The dealt move is retained: true black ground, neutral lightness steps, no resting shadows, active navigation identified by brighter text, and a primary action inverted to white. The ruled T-frame becomes four labeled bottom destinations on phones and tablets. The layout uses equal 29 px desktop gutters, 24 px tablet gutters and 20 px phone gutters.

The face is Slasher's original paired-slash mark, a media-native black ground, and the stream URL's `//` echoed by the wordmark. The signature interaction is turning a pasted media link into a real format choice and then a download in the queue. The dealt lime data hue was replaced with a restrained coral (`#ea7351`, accessible darker counterpart `#ae4429` in light mode); it appears on storage usage and download progress only. Buttons and navigation remain neutral. No imagery is fabricated to fill an empty media library.

Inter is actually bundled and loaded offline at weights 400/500/600 from the upstream Google Fonts Inter distribution. Source: https://github.com/google/fonts/tree/main/ofl/inter. Its SIL Open Font License is bundled at `app/src/main/assets/fonts/OFL.txt`, and the app's About copy credits it. No stock pictures or clips were used; the screenshots therefore need no photograph credits.

## Data and jobs

- The app shows downloads with source URL, title, MIME type, status, byte progress, output URI and failure reason.
- The library shows native-accessible media titles, URIs, MIME types, byte sizes and added dates.
- Real new installations have zero downloads and can have no accessible media before permission/import.
- Counts are computed from the returned arrays, not handwritten. Filtered counts follow the filtered list.
- The frequent job, adding a URL, is on the first home screen. Paste, format selection and queue placement are real bridge actions.
- File import is available without assuming full media-library permission.
- Library search, audio/video filtering and ordering operate on real returned files.
- Cancel and retry match the DownloadManager implementation. There is no pretend pause/resume control.
- Theme, Wi-Fi-only, completion alerts and simultaneous-download settings use native persisted values.
- No account, vault, cleaner or fabricated media controls are shown. Version 0.2.0
  adds an explicit MP3 conversion format and actual conversion progress.

| Screen | First question | Main answer/action |
|---|---|---|
| Início | What can I save or open next? | URL input, format lookup, native browser and recent real media |
| Downloads | What is happening to my files? | Filtered queue, actual byte progress, cancel/retry/open/remove |
| Biblioteca | Which of my files can I play? | Search/filter/sort, native playback/share, import or explicit permission request |
| Ajustes | How should Slasher use this device? | Persisted appearance, download policy and file-access controls |

The browser-only preview has an empty library and queue. Native-only actions explain that the Android app is required; they never claim a download, import or permission succeeded. Preview theme preferences can be stored locally. There is **no production sample dataset to replace**. Named files used by the smoke test exist only in `.taste-skill/ui-smoke.mjs` and never ship in the app assets.

## Checks actually run

Commands were run against the final source assets; no bundler/minifier changes these assets before packaging:

- `node --check app/src/main/assets/app.js` — passed.
- Taste `lint.mjs --app app/src/main/assets` — **0 FAIL, 0 WARN**.
- Taste `inspect.mjs --app` on each hash route at **1440×900, 768×1024 and 390×844**. Reports and screenshot sheets are under `.taste-skill/inspect/{home,downloads,library,settings}/`.
- Every final fold screenshot and every page sheet for all three widths was opened and visually reviewed.
- Real headless Chrome UI smoke test: **14 of 14 assertions passed**, including native-bridge calls, filter-derived counts, local search, theme save, unsafe URL rejection, rendering a hostile file title as text, real format selection, extension-preserving enqueue filename and phone overflow. Test native data are a separate fixture, not production records. Results: `.taste-skill/ui-smoke-results.json`.

| Final dark-screen gate | FAIL | WARN | Notes |
|---|---:|---:|---|
| Início | 0 | 0 | Font loaded, no horizontal overflow or low-contrast findings |
| Downloads | 0 | 1 | `hero-void` at desktop width only: first-run queue is empty |
| Biblioteca | 0 | 1 | `hero-void` at desktop width only: first-run library is empty |
| Ajustes | 0 | 0 | All controls/sections readable at each width |

No inspector allowance was used to suppress failures. The two desktop empty-list whitespace warnings are consciously retained: an empty working queue/library keeps its shell and first action, rather than inventing rows, statistics, decorative pictures or unrelated content. The underlying list area fills with actual files as the user imports/downloads them. This is an intentional new-account state, not a failed reveal or missing content. On phones the empty-state action stays close to the title and filters.

The visual gates cover the default dark theme and first-run empty data. Light-theme persistence/render switching was exercised by the smoke test; it was not subjected to a separate full multi-route Taste inspection. Native Android behavior, stream extraction reliability and final packaged-APK testing belong to the Android validation report, not to these browser-only measurements.

## Critique and fixes

### ROUND 1

Seen in one second: Slasher's slash mark and the link-entry panel.

Idea (one sentence): The URL slash becomes Slasher's identity while the interface follows the saved file from link to queue to library.

Live thing: Native format lookup followed by enqueue; local library filters update actual native data.

Layout words by section: home=split link/device / sources=compact links / recent=list / queue=list / settings=label-and-controls.

Scores: design 7.0 · usability 7.5 · creativity 7.0 · content 8.0 → overall 7.3.

Caps applied: App-screen rules apply; marketing-page picture/motion floors do not. Creativity capped at 7 because the task-centered media layout uses familiar, deliberate conventions.

Top three problems (most visible first), each with screenshot and fix:

1. First-run device card had an internal dead band at desktop width (`home/desktop-fold.jpg`). Added a contextual library action and brought the usage/count blocks together; final home gate has no panel-void warning.
2. Phone support labels accumulated too much 11–12 px text (`home/mobile-fold.jpg`). Raised primary labels, copy and actions to 13–14 px, retaining small type for metadata; final tiny-text warning is gone.
3. Hidden route headings confused the inspector's first-heading lookup. Inactive route titles now use a non-heading node; only the active screen supplies its h1, preserving correct screen semantics and removing all no-title failures.

### ROUND 2 — final

Seen in one second: The labeled working screen and the one next action; on home, the URL field and inverted format button lead.

Idea (one sentence): Slasher's paired slash ties media links to a private, device-scoped listening/viewing library without borrowing the source app's visual identity.

Live thing: Link → available format → native queue; library search/filter/sort and immediate settings saves.

Layout words by section: home=balanced split / sources=paired links on phone / library=working list / downloads=queue / settings=stacked controls on phone.

Scores: design 7.5 · usability 8.0 · creativity 7.0 · content 8.0 → overall 7.6.

Caps applied: Creativity remains capped at 7 for a conventional media-tool layout; no claim of an award score or external review is made. App-screen first-run empty-state whitespace is defended above rather than filled with fake content.

Top three problems / limits (most visible first):

1. Phone device counts wrapped beside labels (`home/mobile-fold.jpg`). Fixed by stacking each count under its label while keeping the shared right edge; latest home screenshot/gate was rechecked.
2. Empty desktop Downloads and Biblioteca deliberately have large unused list areas. Their action and empty-state explanation are complete; the two measured warnings remain documented rather than hidden.
3. The identity is clear but restrained: the slash mark is the principal proprietary visual element. User media will add the product's own objects; no placeholder covers were added to simulate a mature library.

Final screenshot review found equal margins, no clipped controls, no text/button collisions, and folded navigation at tablet and phone widths. Settings descriptions wrap naturally without collapsing the control column. The home counts now stack cleanly at phone width. No entrance animation is required for app screens; motion is limited to press/focus feedback and the actual resolver loading indicator, with reduced-motion support.

## Scope limits

This design report does not imply parity with every Snaptube feature, successful extraction from every site, or verification of the source APK's UNKNOWN behaviors. The original specification remains an evidence document. Slasher's implemented UI exposes the independently built feature set and reports actual native errors without promising unavailable features.

## Version 0.2.0 final check — 2026-10-29

The existing true-black-flat direction and seed were retained. The Chrome smoke
harness now passes **29/29 checks**, including separate original/MP3 choices,
explicit source metadata at enqueue, conversion progress and cancellation,
stale resolver callbacks, and the real resolution retry action. Source lint
passes with **0 FAIL, 0 WARN**. A fresh home inspection at 1440, 768 and 390 px
also reports **0 FAIL, 0 WARN**, in `.taste-skill/final-0.2.0/`.

The three home fold screenshots and the three phone MP3-state screenshots were
opened and reviewed. The home URL action still leads; queue counts agree with
the filtered rows, conversion progress matches its label, and the original audio
and MP3 choices remain distinct. Margins align, navigation folds on phones, and
the sheets fit the phone viewport. No charts or legends are involved in these
states. The fixtures remain confined to the harness.

The first screenshots exposed an old queue confirmation toast covering a newly
opened format/error sheet. Opening a modal now dismisses that previous toast;
the new regression check passes, and fresh screenshots show the choices and
failure reason unobstructed. Files: `.taste-skill/tests/mp3-{converting,formats,error-retry}-390.png`.
The earlier multi-route inspection and its two justified desktop empty-list
warnings remain the baseline; only home and the MP3 states were rechecked in
this final round.
