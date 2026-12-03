# Third-party source and notices

Slasher's application code is new code under GPL-3.0-or-later. These directories retain source and license notices for the open-source media extractor and its dependencies. They contain no Snaptube implementation or media/UI assets.

## Source archives

`source/NewPipeExtractor-v0.26.5.tar.gz` is the complete upstream source archive for the pinned release, including its build files and tests. The other source JARs contain the corresponding unchanged source files published for the pinned runtime dependencies. No source archive was executed while collecting it.

`DOWNLOADS.json` records exact download URLs, sizes and SHA-256 hashes. Build instructions for Slasher are in the root README. Dependency coordinates are in `app/build.gradle`, and extraction behavior/test boundaries are in `docs/EXTRACTION.md`.

| Component | Version | Source | Local notices |
|---|---|---|---|
| NewPipeExtractor, Team NewPipe | v0.26.5 | [release source](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.26.5) | `licenses/NewPipeExtractor-GPL-3.0.txt` |
| nanojson, The nanojson Authors / Team NewPipe | e9d656ddb49a412a5a0a5d5ef20ca7ef09549996 | [pinned source](https://github.com/TeamNewPipe/nanojson/tree/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996) | `licenses/nanojson-NOTICE.txt`, `licenses/Apache-2.0.txt` |
| jsoup, Jonathan Hedley | 1.22.2 | [pinned source](https://github.com/jhy/jsoup/tree/jsoup-1.22.2) | `licenses/jsoup-MIT.txt` |
| FindBugs jsr305 | 3.0.2 | [published source JAR](https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2-sources.jar) | `licenses/jsr305-NOTICE.txt`, `licenses/Apache-2.0.txt`, `licenses/CC-BY-2.5.html` |
| Protocol Buffers Java Lite, Google | 4.35.1 | [pinned source](https://github.com/protocolbuffers/protobuf/tree/v35.1) | `licenses/protobuf-BSD.txt` |
| Rhino and Rhino engine, Mozilla and contributors | 1.8.1 | [pinned source](https://github.com/mozilla/rhino/tree/Rhino1_8_1_Release) | `licenses/Rhino-MPL-2.0-and-notices.txt` |
| jump3r / Java LAME, Hanns Holger Rutz and LAME contributors | 1.0.5 | `source/jump3r-1.0.5-sources.jar`; [upstream](https://git.iem.at/sciss/jump3r) | `licenses/jump3r-LGPL-2.1.txt` |

The jsr305 POM declares Apache-2.0. Its four `javax.annotation.concurrent` source headers additionally retain Brian Goetz's 2005 attribution and a Creative Commons Attribution 2.5 notice; those original notices and legal code are included rather than discarded. Rhino's license text includes its additional upstream notices. Preserve the notices together with redistributed binaries/source.

The Android desugared runtime, build toolchain and bundled font have their own notices; see the root project notice file and the app's license screen for the final assembled list. Do not infer that this component table describes dependencies added after it was written.

`jump3r-DEPENDENCY.json` records the MP3 encoder artifact, source JAR, POM and
license provenance, with exact sizes and hashes. Its original source and license
are included in Slasher's corresponding source package; the LGPL notice is also
bundled in the APK.
