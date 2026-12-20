"""Compare the final Toolkit APK with the public user guide before publishing."""

import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import sys
import zipfile


GUIDE = "docs/USER_GUIDE.md"


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def apk_version(apk, aapt2):
    result = subprocess.run(
        [aapt2, "dump", "badging", str(apk.absolute())],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=60,
    )
    if result.returncode:
        raise ValueError("aapt2 could not read the APK manifest.")
    packages = re.findall(r"^package: (.*)$", result.stdout, re.MULTILINE)
    if len(packages) != 1:
        raise ValueError("Expected one APK package entry.")
    fields = dict(re.findall(r"(\w+)='([^']*)'", packages[0]))
    if fields.get("name") != "app.inairos.toolkit":
        raise ValueError("Expected an INAIR OS Toolkit APK.")
    if not fields.get("versionName") or not fields.get("versionCode", "").isdigit():
        raise ValueError("APK versionName or versionCode is missing or invalid.")
    return fields["versionName"], fields["versionCode"]


def check_guide(guide, version, build):
    labels = [line for line in guide.splitlines() if line.startswith("**Version ")]
    if len(labels) != 1 or labels[0] not in guide.split("\n## ", 1)[0].splitlines():
        raise ValueError("Expected one version and build label at the top of the user guide.")
    match = re.fullmatch(r"\*\*Version ([^*]+) · Build ([0-9]+)\*\*(?: · .*)?", labels[0])
    if not match:
        raise ValueError("Malformed user guide version label.")
    if match.groups() != (version, build):
        raise ValueError(f"Guide is {match[1]} build {match[2]}. APK is {version} build {build}.")


def check_archive(path, guide):
    with zipfile.ZipFile(path) as archive:
        if archive.namelist().count(GUIDE) != 1:
            raise ValueError(f"Expected exactly one {GUIDE} in the documentation ZIP.")
        # Ignore line-ending differences between a Windows checkout and a Git export.
        archived = archive.read(GUIDE).decode("utf-8-sig").replace("\r\n", "\n")
    if archived != guide:
        raise ValueError("The ZIP contains a different user guide. Regenerate the ZIP.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="Exact APK selected for publication")
    parser.add_argument("--guide", type=Path, default=Path(GUIDE), help="Exported docs/USER_GUIDE.md")
    parser.add_argument("--docs-zip", type=Path, help="Also check the documentation ZIP being shared")
    parser.add_argument("--aapt2", default="aapt2", help="Android SDK Build Tools aapt2 executable")
    args = parser.parse_args()
    try:
        digest = sha256(args.apk)
        version, build = apk_version(args.apk, args.aapt2)
        guide = args.guide.read_text(encoding="utf-8-sig")
        check_guide(guide, version, build)
        if args.docs_zip:
            check_archive(args.docs_zip, guide)
        if sha256(args.apk) != digest:
            raise ValueError("APK changed during verification. Check the final file again.")
    except (OSError, ValueError, subprocess.TimeoutExpired, zipfile.BadZipFile, RuntimeError) as error:
        print(f"STOP before publishing. {error}", file=sys.stderr)
        return 1
    checked = "APK, guide and documentation ZIP" if args.docs_zip else "APK and guide"
    print(f"PASS for {version} build {build}. {checked} match.")
    print(f"APK SHA-256 {digest}")
    print(f"<!-- toolkit-build: {build} -->")
    return 0


if __name__ == "__main__":
    sys.exit(main())
