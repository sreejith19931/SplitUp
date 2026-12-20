#!/usr/bin/env python3
"""Sync release facts into README.md and landing/site-data.json, then rebuild the site.

Facts come from app/build.gradle.kts (versionName/versionCode), the latest
section of CHANGELOG.md, and the latest published GitHub release that has an
.apk asset (for the APK fallback URL, size and SHA-256). Closed-test state is
edited by hand in landing/site-data.json — never claim it is live before it is.

Run locally after a release:

    python scripts/sync_release_version.py

It regenerates every page with scripts/build_site.py and fails if validation
finds stale values or broken links.
"""
from __future__ import annotations

import datetime as dt
import html
import json
import os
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


def read_gradle():
    content = GRADLE_PATH.read_text(encoding="utf-8")
    version = re.search(r'versionName\s*=\s*"([^"]+)"', content)
    code = re.search(r"versionCode\s*=\s*(\d+)", content)
    if not version or not code:
        raise ValueError("versionName/versionCode not found in app/build.gradle.kts")
    return version.group(1), int(code.group(1))


def read_latest_changelog():
    content = CHANGELOG_PATH.read_text(encoding="utf-8")
    match = re.search(r"##\s+\[([\w.\-]+)\]\s*-\s*([0-9-]+)(?:\s*\(versionCode\s+\d+\))?(.*?)(?=\n##\s+\[|\Z)", content, re.DOTALL)
    if not match:
        raise ValueError("Latest changelog section not found")
    version = match.group(1)
    date = match.group(2)
    bullets = [line[2:].strip() for line in match.group(3).splitlines() if line.startswith("- ")]
    return version, date, bullets


def require_match(pattern, content, label):
    if not re.search(pattern, content):
        raise RuntimeError(f"sync_release_version.py: no match for {label}")


def update_readme(version, bullets):
    if not README_PATH.exists():
        return
    content = README_PATH.read_text(encoding="utf-8")
    require_match(r"\[!\[Version\].*?\]\(https://github\.com/[^)]+/releases\)", content, "README version badge")
    require_match(r"##\s+⚡\s+What's\s+New\s+in\s+v", content, "README What's New heading")

    content = re.sub(
        r"\[!\[Version\].*?\]\(https://github\.com/[^)]+/releases\)",
        f"[![Version](https://img.shields.io/badge/Version-{version}-blue.svg)](https://github.com/{REPO}/releases)",
        content,
    )
    bullet_md = "\n".join(f"- {b}" for b in bullets)
    new_whats_new = f"## ⚡ What's New in v{version}\n\n{bullet_md}\n"
    content = re.sub(
        r"##\s+⚡\s+What's\s+New\s+in\s+v[\d\.\-a-zA-Z]+.*?(?=\n---|\n##|\Z)",
        new_whats_new,
        content,
        flags=re.DOTALL,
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


def update_site_data(version, code):
    data = json.loads(SITE_DATA_PATH.read_text(encoding="utf-8"))
    changelog_version, changelog_date, bullets = read_latest_changelog()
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
            size_bytes = int(asset["size"])
            digest = asset.get("digest") or ""
            data["apk"].update({
                "version": apk_version,
                "fileName": asset["name"],
                "url": asset["browser_download_url"],
                "sizeBytes": size_bytes,
                "sizeLabel": f"{size_bytes / (1024 * 1024):.1f} MB",
            })
            if digest.startswith("sha256:"):
                data["apk"]["sha256"] = digest.split(":", 1)[1]
            print(f"APK source: GitHub release v{apk_version} ({asset['name']}, {size_bytes} bytes)")
    except Exception as exc:  # network can fail in CI; keep the last known APK facts
        print(f"WARNING: could not read GitHub releases for APK facts: {exc}", file=sys.stderr)

    SITE_DATA_PATH.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"Updated landing/site-data.json for app {version} ({code})")


def rebuild_site():
    result = subprocess.run([sys.executable, str(ROOT / "scripts/build_site.py")], cwd=str(ROOT))
    if result.returncode != 0:
        raise RuntimeError("scripts/build_site.py failed")


def verify_whats_new_html(version):
    """Fail if the generated home page does not show the synced What's New block."""
    home = (ROOT / "landing/index.html").read_text(encoding="utf-8")
    data = json.loads(SITE_DATA_PATH.read_text(encoding="utf-8"))
    heading = html.escape(f"What's new in {version}", quote=True)
    require_match(re.escape(heading), home, "landing/index.html What's New heading")
    for bullet in data.get("whatsNew", []):
        item = f"<li>{html.escape(str(bullet), quote=True)}</li>"
        if item not in home:
            raise RuntimeError(
                "sync_release_version.py: no match for What's New item in landing/index.html: "
                + str(bullet)
            )
    print(f"Verified What's New in landing/index.html matches {version} and {len(data.get('whatsNew', []))} items")


def main():
    try:
        version, code = read_gradle()
        update_site_data(version, code)
        changelog_version, _, bullets = read_latest_changelog()
        if changelog_version == version:
            update_readme(version, bullets)
        else:
            print(
                f"README not updated: CHANGELOG.md latest section is {changelog_version}, "
                f"gradle version is {version}.",
                file=sys.stderr,
            )
        rebuild_site()
        verify_whats_new_html(version)
        print("Version synchronization completed successfully.")
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
