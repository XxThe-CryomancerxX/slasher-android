# Slasher release workflow

Follow this workflow whenever you build a versioned Slasher APK for delivery. The project owner has authorized the build, commit, push, and release upload steps in both repositories.

1. Update the version code, changelog, and installation guide. Build the APK, run the checks for that version, and verify its package identity, signature, and SHA-256 checksum.
2. Commit and push the matching source changes to [slasher-android](https://github.com/XxThe-CryomancerxX/slasher-android). Use a commit message that describes the changes and record the exact commit used for the build.
3. Attach the same verified APK, source archive, and checksums to versioned GitHub releases in [slasher-android](https://github.com/XxThe-CryomancerxX/slasher-android) and [slasher-updates](https://github.com/XxThe-CryomancerxX/slasher-updates). Include the changes, fixes, setup or migration requirements, and matching source commit in both release descriptions. Store the APK as a release asset.
4. Keep private previews as drafts in both repositories. Publish a stable update once its release checks pass, including live backend and migration checks when authentication changes. Attach `slasher-update.json` to the stable release in `slasher-updates` and mark that release as latest. Keep every previous release available.
5. Verify the pushed source commit, the uploaded assets in both repositories, and the stable update feed. Report the version, commit, release links, and any pending verification.

Keep signing keys, server credentials, and private connection files out of Git and release assets.
