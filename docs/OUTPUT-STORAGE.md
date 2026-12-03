# Download folders and file copies

On Android10(API29) and newer, Slasher saves completed MP3 files in `Music/Slasher` and MP4 files in `Movies/Slasher`. These public files survive uninstalling the app. Choose **Settings → Downloads → Destination folder** to use a folder supplied by Android or another document provider. Android8–9 requires this folder choice before publication; Slasher does not write through an ungranted storage path.

Slasher completes conversion and MP3 tags/artwork before copying to the destination. A failed or revoked folder grant leaves the completed private stage available. Choose another folder or **Save again** in Downloads to retry publication without fetching or converting the source again. Private stages are app data and do not survive uninstalling Slasher.

A document provider can require a network connection. A readable cloud copy can be played while its provider is available, but Slasher does not label it available offline. Folder grants and output locations belong to the device.

Use **Save a copy** beside an existing MP3/MP4 in Files to publish a separate copy in the selected destination. The original stays where it was. Playlists and lyric adjustments retain the same recording identity. Imported private lyric text remains a device baseline until the user explicitly adopts it into their account.

Removing a completed download from the list keeps its bytes unless **Delete file too** is explicitly selected. That delete targets the selected published copy. Removing a download never authorizes deleting an unrelated or replaced file.

MediaStore files use Android's hidden pending state during publication. Document providers do not all support a hidden pending file or atomic rename: an external file manager can briefly show the new document while it is being copied. Slasher indexes it only after the bytes have been verified, preserves the original/stage and cleans only the recorded new document on failure.

Validation uses synthetic files and a protected test DocumentsProvider. The owned API34 emulator has verified actual folder grants/revocation, native picker cancellation, public-file retention after uninstall, copy recovery and local/cloud availability. Physical Samsung/other provider validation remains part of release testing.
