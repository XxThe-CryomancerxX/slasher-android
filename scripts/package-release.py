#!/usr/bin/env python3
"""Package an already-built release APK and its corresponding Slasher sources.

Run the Gradle build/checks first, then run this script from any directory.
Only Python's standard library and Android SDK aapt/apksigner are required.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from urllib.parse import urlsplit
import zipfile


ROOT = Path(__file__).resolve().parents[1]
ROOT_FILES = (
    ".gitignore", "README.md", "LICENSE", "THIRD_PARTY_NOTICES.md",
    "CLONE_SPEC.md", "build.gradle", "settings.gradle", "gradle.properties",
    "gradlew", "gradlew.bat", "app/build.gradle",
)
OPTIONAL_PUBLIC_DOCS = ("CHANGELOG.md", "docs/SLASHER-ACCOUNT-BACKEND.md")
SKIP_PARTS = {
    ".git", ".gradle", "build", "dist", "node_modules", "__pycache__",
    ".android-qa", ".venv", "venv",
}
REPORT_SUFFIXES = {".md", ".json", ".txt", ".xml", ".png", ".jpg", ".jpeg", ".webp"}
SCRIPT_SUFFIXES = {".py", ".mjs", ".js", ".java", ".sh", ".md", ".json"}
SECRET_SUFFIXES = {".keystore", ".jks", ".key", ".pem"}
ZIP_TIME = (1980, 1, 1, 0, 0, 0)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def run(command):
    result = subprocess.run(command, cwd=ROOT, text=True, capture_output=True)
    if result.returncode:
        raise ValueError(
            f"Command failed: {' '.join(map(str, command))}\n"
            f"{result.stdout}{result.stderr}"
        )
    return result.stdout


def local_sdk():
    properties = ROOT / "local.properties"
    if properties.is_file():
        match = re.search(r"^sdk\.dir\s*[=:]\s*(.+)$", properties.read_text(), re.M)
        if match:
            # Android writes escaped colons/backslashes/spaces in Java properties.
            return Path(re.sub(r"\\([\\: =])", r"\1", match.group(1).strip()))
    return None


def find_tool(name, sdk):
    if sdk:
        build_tools = sdk / "build-tools"
        candidates = list(build_tools.glob(f"*/{name}"))
        # Prefer the highest numeric SDK build-tools version, including 34 vs 9.
        candidates.sort(
            key=lambda p: tuple(int(n) for n in re.findall(r"\d+", p.parent.name)),
            reverse=True,
        )
        for candidate in candidates:
            if candidate.is_file() and os.access(candidate, os.X_OK):
                return str(candidate)
    executable = shutil.which(name)
    if executable:
        return executable
    raise ValueError(f"Cannot find {name}; set ANDROID_HOME or pass --sdk")


def apk_metadata(apk, sdk):
    badging = run([find_tool("aapt", sdk), "dump", "badging", str(apk)])
    package_line = re.search(r"^package: (.+)$", badging, re.M)
    if not package_line:
        raise ValueError("aapt did not report an APK package")
    package = dict(re.findall(r"(\w+)='([^']*)'", package_line.group(1)))
    version = package["versionName"]
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", version):
        raise ValueError(f"Version is unsafe for a distribution filename: {version!r}")
    debuggable = bool(re.search(r"^application-debuggable(?:\s|$)", badging, re.M))
    if debuggable:
        raise ValueError("Refusing to package an APK with android:debuggable=true")

    gradle = (ROOT / "app/build.gradle").read_text()
    expected = {
        "applicationId": package["name"],
        "versionName": version,
        "versionCode": package["versionCode"],
    }
    for name, value in expected.items():
        match = re.search(rf"\b{name}\s+['\"]?([^'\"\s]+)", gradle)
        if not match or match.group(1) != value:
            raise ValueError(f"APK {name} does not match app/build.gradle; rebuild release")

    signature = run([
        find_tool("apksigner", sdk), "verify", "--verbose", "--print-certs", str(apk),
    ])
    schemes = dict(re.findall(
        r"^Verified using (v[\d.]+) scheme[^:]*: (true|false)$", signature, re.M,
    ))
    signer_dns = re.findall(r"^Signer #\d+ certificate DN: (.+)$", signature, re.M)
    signer_hashes = re.findall(
        r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)$", signature, re.M,
    )
    if not schemes or not any(value == "true" for value in schemes.values()):
        raise ValueError("apksigner did not report a verified APK signature scheme")
    if not signer_hashes or len(signer_dns) != len(signer_hashes):
        raise ValueError("apksigner did not report complete signer certificates")
    sdk_min = re.search(r"^sdkVersion:'(\d+)'$", badging, re.M)
    sdk_target = re.search(r"^targetSdkVersion:'(\d+)'$", badging, re.M)
    if not sdk_min or not sdk_target:
        raise ValueError("aapt did not report numeric minimum/target SDK versions")
    return {
        "package": package["name"],
        "versionName": version,
        "versionCode": int(package["versionCode"]),
        "minSdk": int(sdk_min.group(1)),
        "targetSdk": int(sdk_target.group(1)),
        "androidDebuggable": debuggable,
        "signatureVerified": True,
        "signatureSchemes": {name: value == "true" for name, value in schemes.items()},
        "signers": [
            {"certificateDn": dn, "certificateSha256": digest.lower()}
            for dn, digest in zip(signer_dns, signer_hashes)
        ],
    }


def source_files(include_reports=True):
    files = {ROOT / name for name in ROOT_FILES}
    files.update(ROOT / name for name in OPTIONAL_PUBLIC_DOCS if (ROOT / name).is_file())
    # Complete application/build inputs and retained upstream sources/notices.
    for folder in ("app/src", "app/schemas", "gradle", "third_party"):
        files.update((ROOT / folder).rglob("*"))
    for folder in ("docs", "design", "qa", "evidence") if include_reports else ():
        files.update(
            p for p in (ROOT / folder).rglob("*") if p.suffix.lower() in REPORT_SUFFIXES
        )
    files.update(p for p in (ROOT / "scripts").rglob("*")
                 if p.suffix.lower() in SCRIPT_SUFFIXES and (include_reports or p.suffix != ".json"))
    # Keep the UI harness, reports and small feature captures without inspector caches.
    for name in ("direction.json", "ui-smoke.mjs", "ui-smoke-results.json",
                 "ui-review.mjs", "ui-review-results.json"):
        path = ROOT / ".taste-skill" / name
        if path.is_file():
            files.add(path)
    files.update(
        p for p in (ROOT / ".taste-skill/tests").rglob("*")
        if p.suffix.lower() in REPORT_SUFFIXES | SCRIPT_SUFFIXES
    )
    if include_reports:
        for pattern in ("final-*", "before-*", "after-*", "upgrade-*"):
            for folder in (ROOT / ".taste-skill").glob(pattern):
                files.update(p for p in folder.rglob("*") if p.suffix.lower() in REPORT_SUFFIXES)
    else:
        files = {p for p in files if ".taste-skill" not in p.parts}
    selected = []
    for path in sorted(files, key=lambda p: p.relative_to(ROOT).as_posix()):
        relative = path.relative_to(ROOT)
        if set(relative.parts) & SKIP_PARTS or path.suffix.lower() in SECRET_SUFFIXES:
            continue
        if path.is_symlink():
            raise ValueError(f"Source archive cannot contain symlinks: {relative}")
        if path.is_file():
            selected.append(path)
    required = (*ROOT_FILES, "gradle/wrapper/gradle-wrapper.jar",
                "gradle/wrapper/gradle-wrapper.properties", "app/src/main/AndroidManifest.xml",
                "app/src/main/java/com/slasher/app/Mp3Converter.java")
    for name in required:
        if ROOT / name not in selected:
            raise ValueError(f"Missing required source/build input: {name}")
    return selected


def write_source_zip(destination, version, files):
    prefix = f"Slasher-{version}-source"
    with zipfile.ZipFile(destination, "w", compression=zipfile.ZIP_DEFLATED,
                         compresslevel=9) as archive:
        for path in files:
            relative = path.relative_to(ROOT).as_posix()
            entry = zipfile.ZipInfo(f"{prefix}/{relative}", date_time=ZIP_TIME)
            entry.create_system = 3
            entry.compress_type = zipfile.ZIP_DEFLATED
            # Normalize writable bits while retaining executable build/scripts.
            executable = relative == "gradlew" or bool(path.stat().st_mode & 0o111)
            entry.external_attr = (0o100755 if executable else 0o100644) << 16
            archive.writestr(entry, path.read_bytes(), compresslevel=9)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path,
                        default=ROOT / "app/build/outputs/apk/release/app-release.apk",
                        help="already-built release APK (default: app release output)")
    parser.add_argument("--output-dir", type=Path, default=ROOT / "dist",
                        help="distribution directory (default: project dist/)")
    parser.add_argument("--sdk", type=Path, help="Android SDK root containing build-tools/")
    parser.add_argument("--expected-signer", action="append", default=[],
                        help="approved SHA-256 signing certificate fingerprint, repeat for multiple signers")
    parser.add_argument("--update-apk-url", help="public HTTPS URL of this APK on the release host")
    parser.add_argument("--update-notes-file", type=Path, help="optional UTF-8 notes shown in the app")
    args = parser.parse_args()
    apk = args.apk.resolve()
    if not apk.is_file():
        parser.error(f"APK does not exist: {apk}; run :app:assembleRelease first")
    sdk = args.sdk
    if not sdk:
        configured = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        sdk = Path(configured) if configured else local_sdk()
    try:
        metadata = apk_metadata(apk, sdk)
        expected = {fingerprint.lower().replace(":", "") for fingerprint in args.expected_signer}
        if args.update_apk_url and not expected:
            raise ValueError("Release update requires --expected-signer from the approved stable APK")
        actual = {signer["certificateSha256"].lower() for signer in metadata["signers"]}
        if expected and actual != expected:
            raise ValueError("APK signer does not match the approved stable release")
        files = source_files(include_reports=not args.update_apk_url)
        version = metadata["versionName"]
        apk_name = f"Slasher-{version}.apk"
        zip_name = f"Slasher-{version}-source.zip"
        if args.update_notes_file and not args.update_apk_url:
            raise ValueError("--update-notes-file requires --update-apk-url")
        if args.update_apk_url:
            url = urlsplit(args.update_apk_url)
            if (url.scheme != "https" or not url.hostname or url.username is not None
                    or url.fragment or len(args.update_apk_url) > 4096
                    or re.search(r"\s", args.update_apk_url)
                    or url.path.rsplit("/", 1)[-1] != apk_name):
                raise ValueError(f"Provide a public HTTPS URL ending in /{apk_name}")
            notes = args.update_notes_file.read_text(encoding="utf-8").strip() if args.update_notes_file else ""
            if len(notes.encode("utf-16-le")) > 8_000:
                raise ValueError("Update notes exceed 4,000 characters")
        output = args.output_dir.resolve()
        output.mkdir(parents=True, exist_ok=True)
        # Stage all artifacts before replacing this version's distribution files.
        with tempfile.TemporaryDirectory(prefix=".slasher-package-", dir=output) as temp:
            staging = Path(temp)
            staged_apk, staged_zip = staging / apk_name, staging / zip_name
            shutil.copyfile(apk, staged_apk)
            write_source_zip(staged_zip, version, files)
            metadata = {
                "file": apk_name,
                "bytes": staged_apk.stat().st_size,
                "sha256": sha256(staged_apk),
                **metadata,
                "source": {
                    "file": zip_name,
                    "bytes": staged_zip.stat().st_size,
                    "sha256": sha256(staged_zip),
                    "files": len(files),
                },
            }
            staged_metadata = staging / "release.json"
            staged_metadata.write_text(json.dumps(metadata, indent=2) + "\n")
            checksums = {}
            # Recompute retained releases too, so older artifacts remain verifiable.
            for pattern in ("Slasher-*.apk", "Slasher-*-source.zip"):
                for path in output.glob(pattern):
                    if path.is_file() and path.name not in (apk_name, zip_name):
                        checksums[path.name] = sha256(path)
            checksums[apk_name] = metadata["sha256"]
            checksums[zip_name] = metadata["source"]["sha256"]
            staged_checksums = staging / "SHA256SUMS"
            staged_checksums.write_text("".join(
                f"{checksums[name]}  {name}\n" for name in sorted(checksums)
            ))
            artifacts = [staged_apk, staged_zip, staged_metadata, staged_checksums]
            if args.update_apk_url:
                if metadata["bytes"] > 256 * 1024 * 1024:
                    raise ValueError("APK exceeds the 256 MiB limit for in-app updates")
                feed = staging / "slasher-update.json"
                feed.write_text(json.dumps({
                    "schema": 1, "packageName": metadata["package"],
                    "versionCode": metadata["versionCode"], "versionName": version,
                    "minSdk": metadata["minSdk"], "apk": args.update_apk_url,
                    "size": metadata["bytes"], "sha256": metadata["sha256"], "notes": notes,
                }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
                artifacts.append(feed)
            for path in artifacts:
                path.replace(output / path.name)
        print(json.dumps(metadata, indent=2))
        print(f"Packaged {len(files)} source files into {output / zip_name}")
        print(f"Verified APK: {output / apk_name}")
    except (ValueError, OSError, KeyError) as error:
        parser.exit(1, f"Packaging failed: {error}\n")


if __name__ == "__main__":
    main()
