#!/usr/bin/env python3
"""Sync release facts into README.md and landing/site-data.json, then rebuild the site.

Facts come from app/build.gradle.kts (versionName/versionCode), the newest
numeric section of CHANGELOG.md, and the latest published GitHub release that
has an .apk asset (for the APK fallback URL, size and SHA-256). Closed-test
state is edited by hand in landing/site-data.json — never claim it is live
before it is.

Run locally after a release:

    python scripts/sync_release_version.py

It regenerates every page with scripts/build_site.py and fails if validation
finds stale values or broken links.

Check mode (no writes, used by CI):

    python scripts/sync_release_version.py --check

Check mode verifies that Gradle, CHANGELOG.md, README.md, site-data.json and
the generated landing pages agree. It still reads the GitHub release list to
check APK facts when the network is available; a network failure is a warning
because the checked-in facts are what would ship.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import html
import json
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GRADLE_PATH = ROOT / "app/build.gradle.kts"
CHANGELOG_PATH = ROOT / "CHANGELOG.md"
README_PATH = ROOT / "README.md"
SITE_DATA_PATH = ROOT / "landing/site-data.json"
REPO = "sreejith19931/SplitUp"

VERSION_RE = re.compile(
    r"^##\s+\[(\d[\w.\-]*)\]\s*-\s*([0-9-]+)(?:\s*\(versionCode\s+(\d+)\))?(.*?)(?=\n##\s+\[|\Z)",
    re.DOTALL | re.MULTILINE,
)


def read_gradle():
    content = GRADLE_PATH.read_text(encoding="utf-8")
    version = re.search(r'versionName\s*=\s*"([^"]+)"', content)
    code = re.search(r"versionCode\s*=\s*(\d+)", content)
    if not version or not code:
        raise ValueError("versionName/versionCode not found in app/build.gradle.kts")
    return version.group(1), int(code.group(1))


def read_latest_changelog():
    """Return (version, date, versionCode, bullets) for the newest numeric entry."""
    content = CHANGELOG_PATH.read_text(encoding="utf-8")
    for match in VERSION_RE.finditer(content):
        version = match.group(1)
        date = match.group(2)
        code = int(match.group(3)) if match.group(3) else None
        bullets = [line[2:].strip() for line in match.group(4).splitlines() if line.startswith("- ")]
        return version, date, code, bullets
    raise ValueError("No numeric changelog section found in CHANGELOG.md")


def require(pattern, content, label):
    if not re.search(pattern, content, re.MULTILINE):
        raise RuntimeError(f"sync_release_version.py: no match for {label}")


def replace_row(content, label, value):
    pattern = re.compile(r"^\|\s*" + re.escape(label) + r"\s*\|.*\|$", re.MULTILINE)
    if not pattern.search(content):
        raise RuntimeError(f"sync_release_version.py: README has no '{label}' table row")
    return pattern.sub(f"| {label} | {value} |", content, count=1)


def update_readme(version, code, date, bullets, data):
    if not README_PATH.exists():
        return
    content = README_PATH.read_text(encoding="utf-8")
    require(r"\[!\[Version\].*?\]\(https://github\.com/[^)]+/releases\)", content, "README version badge")
    require(r"^##\s+[^\n]*What's\s+New\s+in\s+v", content, "README What's New heading")
    for label in ("Current build", "Latest published APK", "APK SHA-256", "Google Play"):
        require(r"^\|\s*" + re.escape(label) + r"\s*\|", content, f"README '{label}' row")

    content = re.sub(
        r"\[!\[Version\].*?\]\(https://github\.com/[^)]+/releases\)",
        f"[![Version](https://img.shields.io/badge/Version-{version}-blue.svg)](https://github.com/{REPO}/releases)",
        content,
    )

    apk = data["apk"]
    ct = data["closedTest"]
    content = replace_row(content, "Current build", f"{version} (version code {code})")
    content = replace_row(
        content,
        "Latest published APK",
        f"[{apk['fileName']}]({apk['url']}) - {apk['sizeLabel']}",
    )
    content = replace_row(content, "APK SHA-256", f"`{apk['sha256']}`")
    if ct.get("playTrackLive"):
        play = (
            f"Closed test live on Google Play - [join the test]({ct['playOptInUrl']}) "
            f"(fallback: [splitup-testers group]({ct['groupUrl']}))"
        )
    else:
        play = f"Closed test not live yet - [join the tester group]({ct['groupUrl']})"
    content = replace_row(content, "Google Play", play)

    bullet_md = "\n".join(f"- {b}" for b in bullets)
    new_whats_new = f"## What's New in v{version}\n\n{bullet_md}\n"
    # Keep the heading anchored to its own line: a greedy `.*?` from the first
    # `## ` in the file would swallow every section above What's New.
    content = re.sub(
        r"^##\s+[^\n]*What's\s+New\s+in\s+v[\d\.\-a-zA-Z]+[^\n]*\n.*?(?=\n---|\n##|\Z)",
        lambda _m: new_whats_new,
        content,
        flags=re.DOTALL | re.MULTILINE,
    )
    README_PATH.write_text(content, encoding="utf-8", newline="\n")
    print(f"Updated README.md for version {version}")


def fetch_latest_apk_release():
    """Return (tag, asset dict) for the newest published release with an .apk asset."""
    url = f"https://api.github.com/repos/{REPO}/releases?per_page=20"
    req = urllib.request.Request(url, headers={
        "Accept": "application/vnd.github+json",
        "User-Agent": "splitup-release-sync",
    })
    with urllib.request.urlopen(req, timeout=20) as resp:
        releases = json.load(resp)
    for release in releases:
        if release.get("draft") or release.get("prerelease"):
            continue
        for asset in release.get("assets", []):
            name = asset.get("name", "")
            if name.lower().endswith(".apk"):
                return release["tag_name"].lstrip("v"), asset
    return None, None


def sha256_of_url(url):
    req = urllib.request.Request(url, headers={"User-Agent": "splitup-release-sync"})
    digest = hashlib.sha256()
    with urllib.request.urlopen(req, timeout=120) as resp:
        while True:
            chunk = resp.read(1024 * 1024)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def apk_facts_from_release(apk_version, asset, previous_sha, previous_version):
    size_bytes = int(asset["size"])
    facts = {
        "version": apk_version,
        "fileName": asset["name"],
        "url": asset["browser_download_url"],
        "sizeBytes": size_bytes,
        "sizeLabel": f"{size_bytes / (1024 * 1024):.1f} MB",
    }
    digest = asset.get("digest") or ""
    if digest.startswith("sha256:"):
        facts["sha256"] = digest.split(":", 1)[1]
    elif apk_version == previous_version and re.fullmatch(r"[0-9a-f]{64}", previous_sha or ""):
        # Same APK as before and GitHub gave no digest: keep the known-good hash.
        facts["sha256"] = previous_sha
    else:
        # A different APK with no digest from GitHub: never keep the old file's
        # hash. Download the asset once and compute it.
        print(f"GitHub gave no digest for {asset['name']}; downloading to compute SHA-256...")
        facts["sha256"] = sha256_of_url(asset["browser_download_url"])
    return facts


def update_site_data(version, code, changelog_version, changelog_date, bullets):
    data = json.loads(SITE_DATA_PATH.read_text(encoding="utf-8"))
    data["app"]["version"] = version
    data["app"]["versionCode"] = code
    if changelog_version == version and changelog_date:
        data["app"]["releaseDate"] = changelog_date
        data["site"]["lastUpdated"] = changelog_date
        if bullets:
            data["whatsNew"] = bullets[:4]

    try:
        apk_version, asset = fetch_latest_apk_release()
        if apk_version and asset:
            old = data["apk"]
            data["apk"].update(apk_facts_from_release(
                apk_version, asset, old.get("sha256"), old.get("version")
            ))
            print(f"APK source: GitHub release v{apk_version} ({asset['name']}, {asset['size']} bytes)")
    except Exception as exc:  # network can fail in CI; keep the last known APK facts
        print(f"WARNING: could not read GitHub releases for APK facts: {exc}", file=sys.stderr)

    SITE_DATA_PATH.write_text(
        json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n"
    )
    print(f"Updated landing/site-data.json for app {version} ({code})")
    return data


def rebuild_site():
    result = subprocess.run([sys.executable, str(ROOT / "scripts/build_site.py")], cwd=str(ROOT))
    if result.returncode != 0:
        raise RuntimeError("scripts/build_site.py failed")


def verify_whats_new_html(version):
    """Fail if the generated home page does not show the synced What's New block."""
    home = (ROOT / "landing/index.html").read_text(encoding="utf-8")
    data = json.loads(SITE_DATA_PATH.read_text(encoding="utf-8"))
    heading = html.escape(f"What's new in {version}", quote=True)
    require(re.escape(heading), home, "landing/index.html What's New heading")
    for bullet in data.get("whatsNew", []):
        item = f"<li>{html.escape(str(bullet), quote=True)}</li>"
        if item not in home:
            raise RuntimeError(
                "sync_release_version.py: no match for What's New item in landing/index.html: "
                + str(bullet)
            )
    print(f"Verified What's New in landing/index.html matches {version} and {len(data.get('whatsNew', []))} items")


def check(version, code, changelog_version, changelog_date, changelog_code, bullets, data):
    """Verify every release fact agrees without writing anything."""
    problems = []
    if changelog_version != version:
        problems.append(f"CHANGELOG.md newest entry is {changelog_version}, Gradle is {version}")
    if changelog_code is not None and changelog_code != code:
        problems.append(f"CHANGELOG.md newest versionCode is {changelog_code}, Gradle is {code}")
    if data["app"]["version"] != version:
        problems.append(f"site-data.json app.version is {data['app']['version']}, expected {version}")
    if data["app"]["versionCode"] != code:
        problems.append(f"site-data.json app.versionCode is {data['app']['versionCode']}, expected {code}")
    if changelog_version == version and changelog_date and data["app"]["releaseDate"] != changelog_date:
        problems.append(
            f"site-data.json app.releaseDate is {data['app']['releaseDate']}, expected {changelog_date}"
        )
    if changelog_version == version and bullets and data.get("whatsNew") != bullets[:4]:
        problems.append("site-data.json whatsNew does not match the first 4 bullets of the newest changelog entry")

    readme = README_PATH.read_text(encoding="utf-8") if README_PATH.exists() else ""
    if readme:
        if f"Version-{version}-blue" not in readme:
            problems.append(f"README.md version badge is not {version}")
        if f"| Current build | {version} (version code {code}) |" not in readme:
            problems.append(f"README.md Current build row is not {version} (version code {code})")
        if f"What's New in v{version}" not in readme:
            problems.append(f"README.md What's New heading is not v{version}")
        apk = data["apk"]
        if f"[{apk['fileName']}]({apk['url']}) - {apk['sizeLabel']}" not in readme:
            problems.append("README.md Latest published APK row does not match site-data.json apk")
        if f"`{apk['sha256']}`" not in readme:
            problems.append("README.md APK SHA-256 row does not match site-data.json apk.sha256")

    try:
        apk_version, asset = fetch_latest_apk_release()
        if apk_version and asset:
            apk = data["apk"]
            if apk["version"] != apk_version:
                problems.append(f"site-data.json apk.version is {apk['version']}, latest GitHub release is {apk_version}")
            if apk["url"] != asset["browser_download_url"]:
                problems.append("site-data.json apk.url does not match the latest GitHub release asset")
            digest = asset.get("digest") or ""
            if digest.startswith("sha256:") and apk["sha256"] != digest.split(":", 1)[1]:
                problems.append("site-data.json apk.sha256 does not match the GitHub release asset digest")
    except Exception as exc:
        print(f"WARNING: could not read GitHub releases for APK check: {exc}", file=sys.stderr)

    home = (ROOT / "landing/index.html").read_text(encoding="utf-8")
    if html.escape(f"What's new in {version}", quote=True) not in home:
        problems.append(f"landing/index.html does not show What's New in {version}")

    if problems:
        print("Release facts are out of sync:", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
        print("Run: python scripts/sync_release_version.py", file=sys.stderr)
        raise SystemExit(1)
    print(f"Release facts are in sync for {version} (version code {code}).")


def main(argv):
    try:
        check_only = "--check" in argv[1:]
        version, code = read_gradle()
        changelog_version, changelog_date, changelog_code, bullets = read_latest_changelog()
        if check_only:
            data = json.loads(SITE_DATA_PATH.read_text(encoding="utf-8"))
            check(version, code, changelog_version, changelog_date, changelog_code, bullets, data)
            return
        data = update_site_data(version, code, changelog_version, changelog_date, bullets)
        if changelog_version == version:
            update_readme(version, code, changelog_date, bullets, data)
        else:
            print(
                f"README not updated: CHANGELOG.md newest section is {changelog_version}, "
                f"gradle version is {version}.",
                file=sys.stderr,
            )
        rebuild_site()
        verify_whats_new_html(version)
        print("Version synchronization completed successfully.")
    except SystemExit:
        raise
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main(sys.argv)
