# Evidence for Snaptube's MP3 method

This is a bounded, read-only inspection of the supplied Snaptube APK. It records
interfaces and declarations, not copied implementation. No Snaptube library,
source, pseudocode, media or UI asset is used by Slasher.

## Conclusion

The package contains a **local M4A/AAC-to-MP3 conversion facility**: a native JNI
entry explicitly named `M4a2Mp3Task_convertM4aToMp3`, local decoder/transcoder
interfaces, PCM-data callbacks, and the Shine-named MP3 encoding API. The resource
table also declares MP3-conversion progress and an insufficient-space-to-convert
error. These are directly observed static declarations. [E1–E4, R1]

The strongest supported architectural inference is:

`M4A/AAC media input → local audio decoding → PCM samples → local MP3 encoding`

This supports implementing the same **kind of local conversion pipeline** in
Slasher using independently obtained components. It does not establish the
complete acquisition sequence for a particular YouTube link, nor prove that
every Snaptube MP3 action takes this path. No Snaptube runtime/network capture
was made. A claim that Slasher uses Snaptube's exact extractor, endpoint,
upstream encoder version, codec parameters or private implementation would be
**UNKNOWN** and must not be made.

## Artifact identity

- APK: `snaptube-youtube-downloader-and-mp3-converter-7-63-0-76330710.apk`
- Package version: `7.63.0.76330710`, as previously recorded in `CLONE_SPEC.md`.
- APK SHA-256:
  `ea437607ec5e00f9f246e8fa858f914641dbda3a19a32d881c7a929aba593d50`
- Inspected member: `lib/arm64-v8a/libmp3cvt.so`
- Member SHA-256:
  `496f38770a2bd73782a3d25cb922452970a585369412c0f37f1c3096374e839d`
- Member size: 673,096 bytes. REA identified ELF, arm64, 64-bit, little-endian.
- The member was read into a temporary analysis path under
  `/tmp/slasher-snaptube-mp3-analysis/`, never into the Slasher source or assets.

Addresses below are ELF symbol values for this exact member, not Android
resource IDs or runtime addresses after loading/ASLR.

## Actual REA evidence

| ID | Operation and Evidence ID | Coverage |
|---|---|---|
| E1 | `inspect_native_exports`, parent `ev_ca8b9f8f574fe64d019f34af20b69438bd610031b6651ee55aba6ba68b059883` | 829 dynamic-symbol entries examined; 749 exported definitions; zero issues reported |
| E2 | Selected JNI exports, view `ev_113be3e57805cc30e29cbf639f474a1e45b1246fc634f1c84e803246fa58b755` | Both exact-name matches returned |
| E3 | Selected decoder/transcoder exports, view `ev_515065b0e28a51311694da439a9dc567797e4243f37889b2c5d9d5b64ebfdba9` | Seven exact-name matches returned |
| E4 | Selected Shine/transcode exports, view `ev_eb9a3c4804920748c0ab8f477a2aa5073f9bcf6c3cbd273ea67273e8b1ebbdb3` | Six exact-name matches returned |

REA's explicit limitation applies to every row: dynamic exports do not prove
runtime reachability, loading or calls. Exhausting the selected export matches
does not establish the complete app call graph.

| Address | Observed export | Supported interpretation | Evidence |
|---|---|---|---|
| `0x46740` | `Java_com_snaptube_taskManager_M4a2Mp3Task_convertM4aToMp3` | Native conversion entry is packaged under an M4A-to-MP3 task name | E2 |
| `0x46868` | `Java_com_snaptube_taskManager_M4a2Mp3Task_cancelConvert` | Packaged conversion interface has a cancellation entry | E2 |
| `0x4396c` | `_ZN9transcode9Transcode16transcodeMP4fileElPcS1_iiiPfi` | MP4-file transcoder entry is packaged | E4 |
| `0x42f2c` | `_ZN9transcode9Transcode16transcodeAACfileEPcS1_iiPfiii` | AAC-file transcoder entry is packaged | E4 |
| `0x42688` | `_ZN7decoder15transMP4_threadEPv` | MP4 decoding thread entry is packaged | E3 |
| `0x160a0` | `NeAACDecDecode` | AAC decoder-named API is packaged | E3 |
| `0x43bf8` | `_ZN9transcode9Transcode16onPrepareEncoderEPKciii` | Transcoder exposes encoder-preparation callback | E3 |
| `0x442c0` | `_ZN9transcode9Transcode17onDecodeDataReadyEPKsi` | Callback exposes decoded short-sample data and length | E3 |
| `0x42218` | `_ZN7encoder13encode_threadEPv` | Separate encoder-thread interface is packaged | E3 |
| `0x444e0` | `_ZN9transcode9Transcode16onDecodeProgressEi` | Decode-progress callback is packaged | E3 |
| `0x40858` | `shine_initialise` | Shine-named encoder initialization is packaged | E4 |
| `0x40c4c` | `shine_encode_buffer_interleaved` | Shine-named interleaved PCM encoding entry is packaged | E4 |
| `0x40d18` | `shine_flush` | Shine-named encoder flushing entry is packaged | E4 |
| `0x40d30` | `shine_close` | Shine-named encoder cleanup entry is packaged | E4 |
| `0x481c8` | `Java_com_snaptube_taskManager_M4ANativeLib_convertDASH2MPEG` | An additional DASH-to-MPEG-named interface exists; its runtime relationship to MP3 remains UNKNOWN | E3 |

## Supplemental string/resource evidence

These are ordinary-tool artifact observations, not REA runtime results. R1 refers
to the exact APK's default string table already indexed by `CLONE_SPEC.md`.

| Locator | Observed declaration | Limit |
|---|---|---|
| R1 `string/converting_mp3_progress`, `0x7f110163` | MP3 conversion percentage text | Does not prove which selected format triggers conversion |
| R1 `string/converting`, `0x7f110162` | Conversion state label | Actual transition/ordering UNKNOWN |
| R1 `string/convert_media_file_warning`, `0x7f110161` | Insufficient space to convert | Space calculation and exact trigger UNKNOWN |
| R1 `string/mp3_160k_discription`, `0x7f110383` | MP3 160K option description | Actual output bitrate/channel/sample-rate configuration UNKNOWN |
| R1 `string/music_fast_discription`, `0x7f1103b4` | M4A 128K option description | Availability and source-selection rules UNKNOWN |
| `libmp3cvt.so` file offset `0x9239b` | `onConvertProgress` | Callback-name string, not an observed callback |
| `libmp3cvt.so` file offset `0x9242f` | `onConvertComplete` | Callback-name string, not an observed completion |
| `libmp3cvt.so` file offset `0x92018` | Diagnostic names MP3 encoding-thread parameters | Supports local decode/encode architecture; exact execution UNKNOWN |

The last three offsets came from a bounded ASCII-string scan of the exact member
with Python and were corroborated against its symbol table with `readelf`.
No function bodies, assembly or pseudocode were copied or used for Slasher.

## Provider and observation limits

`inspect_android_package` was attempted through REA. It returned
`capability_unavailable`, provider `jadx`, because `REA_JADX_MCP_JAR` was not
configured with the required caller-supplied headless JADX JAR. No Java call
graph or method body was recovered. Unlike earlier session-policy rejections
recorded in `CLONE_SPEC.md`, this attempt reached REA and failed for a missing
provider prerequisite. It was not repeated unchanged, and no setup was modified.

Native-export inspection is a target-free REA operation; no active native
debugger/disassembler session or target process was opened. The original app was
not installed, launched, instrumented or connected to a service in this analysis.

Remaining UNKNOWN:

- The exact YouTube extraction/deciphering mechanism or fallback services.
- Whether source audio is downloaded before conversion, streamed during
  conversion, or supplied by a different cache/source in any particular flow.
- Every network endpoint, request/response schema and MP3 server involvement.
- The complete dispatch/call graph, stream-selection priorities and retries.
- Exact encoder source revision, bitrate mode, sample rate, channel count,
  resampling, tags, artwork, quality tuning and output byte identity.
- Runtime cancellation, partial-file cleanup, storage reserve and failure rules.

Therefore the defensible Slasher implementation is a new, testable
source-audio → decode → genuine MP3 encode pipeline with explicit progress,
cancellation and errors. It should not claim an unobserved exact Snaptube method
or silently rename M4A/WebM bytes to `.mp3`.
