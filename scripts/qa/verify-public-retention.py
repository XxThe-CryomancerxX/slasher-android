#!/usr/bin/env python3
"""Verify/clean only synthetic retention files after uninstall on the owned Slasher AVD."""
import hashlib, json, pathlib, re, subprocess
ROOT = pathlib.Path(__file__).resolve().parents[2]
ADB = "/home/gabrielcamargo/Android/Sdk/platform-tools/adb"
SERIAL = "emulator-5558"
def adb(*args, binary=False):
    result = subprocess.run([ADB, "-s", SERIAL, *args], capture_output=True)
    if result.returncode:
        raise RuntimeError(result.stderr.decode(errors="replace")[:600])
    return result.stdout if binary else result.stdout.decode(errors="replace")
assert adb("shell", "getprop", "ro.boot.qemu.avd_name").strip() == "slasher-011", "Only the owned synthetic AVD is supported"
logs = adb("logcat", "-d", "-v", "brief", "-s", "System.out")
pairs = {}; current = None
for line in logs.splitlines():
    match = re.search(r"SLASHER_RETENTION_URI=(content://media/external_primary/audio/media/\d+)", line)
    if match: current = match.group(1)
    match = re.search(r"SLASHER_RETENTION_NAME=(slasher-test-retention-[a-f0-9-]{36}\.mp3)", line)
    if match and current: pairs[current] = match.group(1); current = None
assert pairs, "No owned retention fixture was recorded"
installed = subprocess.run([ADB, "-s", SERIAL, "shell", "pm", "path", "com.slasher.app"], capture_output=True).stdout
if b"package:" in installed:
    assert "Success" in adb("uninstall", "com.slasher.app"), "Could not uninstall the owned test app"
assert not subprocess.run([ADB, "-s", SERIAL, "shell", "pm", "path", "com.slasher.app"], capture_output=True).stdout.strip(), "The app must be absent for this check"
expected = (ROOT / "app/src/androidTest/assets/synthetic-player.mp3").read_bytes()
expected_hash = hashlib.sha256(expected).hexdigest(); checked = []
for uri, name in pairs.items():
    row = adb("shell", "content", "query", "--uri", uri, "--projection", "_display_name:relative_path:_size")
    if "No result found" in row or not row.strip(): continue
    assert name in row and "Music/Slasher/" in row, "Refusing to read/delete an unrelated media row"
    body = adb("exec-out", "content", "read", "--uri", uri, binary=True)
    assert len(body) == len(expected) and hashlib.sha256(body).hexdigest() == expected_hash, "Retained media bytes differ from the generated fixture"
    deleted = adb("shell", "content", "delete", "--uri", uri)
    after = adb("shell", "content", "query", "--uri", uri, "--projection", "_display_name")
    assert "No result found" in after or not after.strip(), "Owned fixture cleanup did not remove the row"
    checked.append({"uri": uri, "name": name, "bytes": len(body), "sha256": expected_hash})
assert checked, "No retained fixture survived uninstall"
report = {"emulator": SERIAL, "appUninstalled": True, "retainedAndCleaned": checked}
out = ROOT / ".superpowers/sdd/2026-11-10-slasher-1.0/public-retention.json"
out.write_text(json.dumps(report, indent=2) + "\n")
print(f"PASS {len(checked)} synthetic public media files retained exact bytes after uninstall; owned fixtures cleaned")
