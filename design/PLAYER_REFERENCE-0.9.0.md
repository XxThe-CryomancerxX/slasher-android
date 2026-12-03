# Slasher0.9.0 player reference and evidence

The user supplied `player-reference-0.9.0.png` (1440×2918, SHA-256
`26c53283a84e539088759756b2cac9bf2fef0ddc06ce657bd8c62400fb0e94eb`).
This is visual reference evidence. It does not supply the original app binary,
component tree, blur implementation, playback engine or animation behavior.

## Observed composition and implementation decisions

| Visible in supplied image | Slasher implementation | Evidence boundary |
|---|---|---|
| Softened full-bleed cover field, darkening toward controls | Static, bounded off-main artwork preparation with a lower readability scrim | Visual observation; technique is our implementation, not recovered source |
| Collapse left, context title centered, menu right | Collapse, “Sua música”, real action menu | No claim that all library files were downloaded |
| Small real cover and song/artist close to the lower third | Actual current metadata/artwork, preserving long-title bounds | Reference is approximately65% metadata anchor; adapts to screen height |
| Timeline and time labels under the song | Existing native seek/progress with meaningful touch target | Source clock remains the actual playback engine |
| Large white play circle, previous/next, shuffle/repeat | Actual service actions, stateful controls | No simulated progress or decorative controls |
| Device/share/queue row | Actual routed media-device label when available; local fallback, share and queue | Available audio outputs are not treated as proof of the current route |
| Recommendation/save controls | Existing collection and lyrics actions | No fabricated recommendation or saved/liked state |

The explicit reference overrides the general Taste preference against gradients
for the audio artwork/scrim surface. Inter, clear hierarchy, touch feedback,
accessible targets and content correctness remain shared with the existing app.

## REA use and limits

REA opened the actual Slasher0.8.0 release APK and inspected its archive
inventory. Its SHA-256 is
`e8d9c76dcded2e2f986dd55b7be87bc25ef7019438aad92af553e1f67333e1e3`.
The complete retained Evidence is `qa/rea-player-0.9.0-evidence.json`;
`qa/rea-player-0.9.0-limitations.json` records the boundary. The APK is Slasher’s
shipped baseline, not the app that produced the screenshot. ZIP inventory does
not establish playback behavior or the reference’s code.

The REA Android decompiler was unavailable because its caller-supplied JADX MCP
JAR is not configured. No client or server configuration was changed. Supported
REA package inspection was used; implementation analysis of this repository is
ordinary source analysis.

REA also inspected the final 0.9.0 APK, SHA-256
`ce3d628c5794e0bacec8aec2a2562268343cc6e400858ee0c1c7e5cef0c527e7`,
and captured `qa/rea-player-0.9.0/screen.png` from emulator-5558 after the native
QA handoff. The PNG is 720×1600, 753,974 bytes, SHA-256
`c62da30d7437185076e94d08eec9b89736e2d1e2035636ccf4a02276f5af0c6b`.
The four-record final bundle is `qa/rea-release-0.9.0-evidence.json`.
REA reports that this single-frame capture has no independently established
artifact identity. The installed APK pull/hash in `qa/android-player-0.9.0.json`
and the resumed `com.slasher.app/.PlayerActivity` corroborate its Slasher context;
the screenshot itself does not prove playback behavior. The earlier candidate's
inventory remains explicitly named `before-rotation-fix`.

The final image was reviewed at its original resolution: real cover, readable
contrast, lower song row, white system icons and transport hierarchy are sound.
The source reference has different dimensions, artwork and text. No raw pixel
comparison or semantic similarity percentage is claimed.
