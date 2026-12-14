# Third-party software

Slasher is a new implementation. No Snaptube implementation code, APK members,
icons, fonts or media assets are reused in the application. The original APK is
an analysis input and is excluded from Slasher distributions.

Slasher source is licensed under GPL-3.0-or-later; see LICENSE. When distributing
the APK, provide its corresponding source and build instructions as well.

## AndroidX Media3

- ExoPlayer, HLS and DASH modules, version 1.11.1.
- Source https://github.com/androidx/media
- License Apache 2.0.

## NewPipe Extractor

- Version: v0.26.5
- Source: https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.26.5
- Artifact: com.github.teamnewpipe:NewPipeExtractor:v0.26.5
- License: GPL-3.0-or-later, as declared by the upstream project.
- Used for public media metadata and stream discovery. This library is not
  Snaptube code. Service compatibility depends on upstream sites and may change.

## Android desugaring library

- Artifact: com.android.tools:desugar_jdk_libs_nio:2.1.5
- Source: https://github.com/google/desugar_jdk_libs
- Upstream licenses include the GNU GPL v2 with Classpath Exception and notices
  for the OpenJDK-derived library. See the upstream repository's LICENSE and
  ASSEMBLY_EXCEPTION files. Android build tooling supplies the runtime subset.

## UI font and transitive dependencies

Inter and Bricolage Grotesque are bundled under the SIL Open Font License 1.1.
Their license texts are included next to the fonts. The Bricolage Grotesque
source is available at https://github.com/ateliertriay/bricolage.
Additional notices and source links are recorded with the final dependency inventory.
Android's system components are provided by the device.

## Google identity and Credential Manager

- `androidx.credentials:credentials:1.3.0` and
  `androidx.credentials:credentials-play-services-auth:1.3.0`:
  Apache License 2.0, as declared in their published Google Maven POMs.
  Source: https://android.googlesource.com/platform/frameworks/support/+/androidx-main/credentials/
- `com.google.android.libraries.identity.googleid:googleid:1.1.1` and Google
  Play services authentication (`play-services-auth:21.1.1` and its declared
  transitive Google components): Android Software Development Kit License,
  as declared by the published Google Maven POMs.
  Terms: https://developer.android.com/studio/terms
  API: https://developers.google.com/identity/android-credential-manager/android/reference/client/identity_googleid/classes
- Kotlin standard library and AndroidX support components are supplied through
  these dependencies under their upstream licenses (including Apache License 2.0).
  Kotlin source: https://github.com/JetBrains/kotlin
- These components provide the native Google account picker. Slasher does not
  embed an OAuth client secret, store Google ID tokens, or include a Google
  account in the installable package.

## jump3r / Java LAME

- Artifact: de.sciss:jump3r:1.0.5 (Maven Central).
- Source: `third_party/source/jump3r-1.0.5-sources.jar`; upstream
  https://git.iem.at/sciss/jump3r (see published POM).
- License: LGPL-2.1-or-later per published artifact; license text bundled in
  `third_party/licenses/jump3r-LGPL-2.1.txt` and the APK.
- Slasher uses the core encoder with Android's media decoder; unused desktop
  sound wrappers are not invoked. Real MP3 encoding is performed locally.
