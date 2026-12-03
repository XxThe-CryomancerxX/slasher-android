# Portable backup format1

Slasher portable backups are ZIP archives. Metadata uses bounded JSONL records; the manifest declares the version, account scope, exact counts, entry lengths and SHA256 hashes. References use canonical YouTube IDs or file/legacy hashes. Local addresses, permission grants, download jobs/offline pins, credentials, signed artwork/CDN URLs and device audio preferences are excluded. Only personal lyric overrides are portable; a shared automatic/legacy lyric sidecar requires explicit personal adoption first.

Including media and covers is explicit. MP3/MP4 bytes are copied without conversion. Backups are unencrypted ZIP files in this version; password protection is not offered. Store the archive in a location you trust.

Enforced resource limits:500000 metadata records,512KiB per record,256MiB metadata,4MiB manifest,10000 attached files,4GiB per file and16GiB total uncompressed content. Exceeding a limit fails the operation; data is never silently truncated. Restore needs private staging space plus room for published copies. A provider that cannot report a stable file size cannot supply a portable media attachment.

Restore validates every entry, its declared length/hash, supported schema, canonical paths, IDs, references and listening lineages before merging metadata in one Room transaction. Another account or guest import needs an explicit choice. Existing library entities remain during a merge; matching listening buckets use their latest cumulative revision. Historical writer/month IDs stay stable and the installation gets a new active writer. Restored playback queues are paused. Corrupt/interrupted imports preserve the original library.
