# Native player QA, 0.9.0

`../android-player-0.9.0.json` records each passing check with its tested APK SHA256. The final release is `ce3d628c5794e0bacec8aec2a2562268343cc6e400858ee0c1c7e5cef0c527e7`.

Player layout, native controls, queue and background playback were tested on candidate `98dea59d730d3d6384443f52e731fafd0010a218bbc6c8d3a19c2f03e65f99f9`. That candidate exposed a real rotation crash in a nullable numeric conditional in LyricsPanel. The final APK contains the explicit nullable-branch correction. Its installed bytes were pulled and checked, and the full affected lyrics flow was rerun successfully, including rotation. Other production files were unchanged between those two candidates.

The final APK passed adjacent lyric movement, drag interruption, explicit follow, backward seek, disabled-animator following, rotation, light-theme artwork and final portrait checks. Two MP3s were pulled after playback and lyric operations; both SHA256 values match the original fixture bytes and the earlier pulled baseline. Installation used `-r` and the media was not repushed for the final regression.

The final warm motion sample contains 129 observations. Active 81px lyric rows moved through 292px and 287px positions, showing a partial within-row movement. The earlier candidate captured three distinct positions on an active row. These are native accessibility observations on a software emulator, not a physical-device frame-rate measurement. Reduced-motion observations are recorded separately.

`final-portrait.png` is the final APK at original display settings, paused at 0:10 with embedded artwork. `light-theme.png`, `rotated-during-lyrics.png` and the top-level `lyrics-*` artifacts also use the final APK. `early-portrait.png`, `portrait.png`, `320dp.png`, `landscape.png`, `overflow.png` and `add-collection.png` use the earlier candidate. Raw narrow-display captures show emulator scaling; the final portrait uses the original resolution/density.

`attempt-98dea59d/` retains the old lyric evidence and actual rotation crash log. `baseline-98dea59d730d3d63.json` retains the pre-fix report. `attempt-ce3d628c-sampling/` retains the first final-APK sample that missed a three-position threshold. The other attempt JSON/XML files preserve observer startup recovery, uppercase native dialog labels and asynchronous control-preparation timing. Those harness issues are separated from the real application crash.

Only original synthetic 60-second 320kbps audio, embedded fixture art and original LRC text were used. Public lyric lookup and the old bundled main WebView were outside this run. The disposable emulator has no physical audio listening validation. No production test hook was added.
