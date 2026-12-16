#!/usr/bin/env python3
import re
import os
import sys


def get_gradle_version():
    gradle_path = "app/build.gradle.kts"
    with open(gradle_path, "r", encoding="utf-8") as f:
        content = f.read()
    match = re.search(r'versionName\s*=\s*"([^"]+)"', content)
    if match:
        return match.group(1)
    raise ValueError("versionName not found in build.gradle.kts")


def get_gradle_version_code():
    gradle_path = "app/build.gradle.kts"
    with open(gradle_path, "r", encoding="utf-8") as f:
        content = f.read()
    match = re.search(r'versionCode\s*=\s*(\d+)', content)
    if match:
        return match.group(1)
    raise ValueError("versionCode not found in build.gradle.kts")


def get_latest_changelog():
    changelog_path = "CHANGELOG.md"
    with open(changelog_path, "r", encoding="utf-8") as f:
        content = f.read()

    # Accept any version tag (1.4, 1.6.1-alpha, ...) so alpha-suffixed headings
    # do not get skipped.
    match = re.search(r'##\s+\[([\w\.\-]+)\](.*?)(?=\n##\s+\[|\Z)', content, re.DOTALL)
    if match:
        version = match.group(1)
        section_text = match.group(2)
        # Top-level bullets only: column-0 "- " lines.
        bullets = [line[2:].strip() for line in section_text.splitlines()
                   if line.startswith("- ")]
        return version, bullets
    raise ValueError("Latest changelog section not found")


def require_match(pattern, content, label):
    if not re.search(pattern, content):
        raise RuntimeError(f"sync_release_version.py: no match for {label}")


def update_readme(version, bullets):
    readme_path = "README.md"
    if not os.path.exists(readme_path):
        return
    with open(readme_path, "r", encoding="utf-8") as f:
        content = f.read()
    require_match(r'\[\!\[Version\].*?\]\(https://github\.com/[^)]+/releases\)', content, "README version badge")
    require_match(r'##\s+⚡\s+What\'s\s+New\s+in\s+v', content, "README What's New heading")

    content = re.sub(
        r'\[\!\[Version\].*?\]\(https://github\.com/[^)]+/releases\)',
        f'[![Version](https://img.shields.io/badge/Version-{version}-blue.svg)](https://github.com/sreejith19931/SplitUp/releases)',
        content
    )

    bullet_md = "\n".join([f"- {b}" for b in bullets])
    new_whats_new = f"## ⚡ What's New in v{version}\n\n{bullet_md}"

    content = re.sub(
        r'##\s+⚡\s+What\'s\s+New\s+in\s+v[\d\.\-a-zA-Z]+.*?(?=\n---|\n##|\Z)',
        new_whats_new,
        content,
        flags=re.DOTALL
    )

    with open(readme_path, "w", encoding="utf-8") as f:
        f.write(content)
    print(f"Updated README.md for version {version}")


def update_landing_page(version, bullets):
    landing_path = "landing/index.html"
    if not os.path.exists(landing_path):
        return
    with open(landing_path, "r", encoding="utf-8") as f:
        content = f.read()
    require_match(r'<span id="hero-version">', content, "landing hero-version")
    require_match(r'<span id="hero-download-text">', content, "landing hero-download-text")
    require_match(r'<span id="whats-new-title">', content, "landing whats-new-title")
    require_match(r'releases/download/v[\w\.\-]+/SplitUp\.v[\w\.\-]+\.apk', content, "landing download URL")
    require_match(r'<span id="release-notes-start" hidden></span>', content, "landing release-notes-start")
    require_match(r'<span id="release-notes-end" hidden></span>', content, "landing release-notes-end")

    # Hero version span: <span id="hero-version">SplitUp vX is out</span>
    content = re.sub(
        r'(<span id="hero-version">)SplitUp v[\w\.\-]+ is out(</span>)',
        rf'\g<1>SplitUp v{version} is out\g<2>',
        content
    )

    # Hero download label: <span id="hero-download-text">Download vX APK</span>
    content = re.sub(
        r'(<span id="hero-download-text">)Download v[\w\.\-]+ APK(</span>)',
        rf'\g<1>Download v{version} APK\g<2>',
        content
    )

    # Release section title: <span id="whats-new-title">What's New in vX</span>
    content = re.sub(
        r'(<span id="whats-new-title">)What\'s New in v[\w\.\-]+(</span>)',
        rf"\g<1>What's New in v{version}\g<2>",
        content
    )

    # Every GitHub download URL in static HTML/meta/JSON-LD.
    content = re.sub(
        r'releases/download/v[\w\.\-]+/SplitUp\.v[\w\.\-]+\.apk',
        f'releases/download/v{version}/SplitUp.v{version}.apk',
        content
    )

    # Visible "Download vX" / "Download SplitUp vX" labels.
    content = re.sub(
        r'Download SplitUp v[\w\.\-]+(?! APK)',
        f'Download SplitUp v{version}',
        content
    )
    content = re.sub(
        r'Download v[\w\.\-]+(?! APK| \(v| from)',
        f'Download v{version}',
        content
    )
    content = re.sub(
        r'Download the v[\w\.\-]+ APK',
        f'Download the v{version} APK',
        content
    )
    content = re.sub(
        r'The v[\w\.\-]+ APK',
        f'The v{version} APK',
        content
    )
    content = re.sub(
        r'"softwareVersion":\s*"[\w\.\-]+"',
        f'"softwareVersion": "{version}"',
        content
    )

    def li_html_for(bullet):
        parts = bullet.split(":", 1)
        if len(parts) == 2 and len(parts[0]) < 60:
            title, desc = parts[0].strip(), parts[1].strip()
            title = re.sub(r'^\*\*(.*)\*\*$', r'\1', title)
            return (
                '                <div class="release-item">\n'
                '                    <span class="release-icon">\u2726</span>\n'
                '                    <div class="release-text">\n'
                f'                        <strong>{title}</strong>\n'
                f'                        {desc}\n'
                '                    </div>\n'
                '                </div>\n'
            )
        return (
            '                <div class="release-item">\n'
            '                    <span class="release-icon">\u2726</span>\n'
            '                    <div class="release-text">\n'
            f'                        <strong>{bullet}</strong>\n'
            '                    </div>\n'
            '                </div>\n'
        )

    li_html = "".join(li_html_for(b) for b in bullets[:4])
    marker_pattern = re.compile(
        r'(<span id="release-notes-start" hidden></span>).*?(<span id="release-notes-end" hidden></span>)',
        re.DOTALL
    )
    content = marker_pattern.sub(
        lambda m: m.group(1) + "\n" + li_html + "                " + m.group(2),
        content
    )

    with open(landing_path, "w", encoding="utf-8") as f:
        f.write(content)
    print(f"Updated landing/index.html for version {version}")


def update_test_page(version):
    test_path = "landing/test/index.html"
    if not os.path.exists(test_path):
        return
    with open(test_path, "r", encoding="utf-8") as f:
        content = f.read()
    require_match(r'releases/download/v[\w\.\-]+/SplitUp\.v[\w\.\-]+\.apk', content, "landing/test download URL")
    require_match(r'Download SplitUp v[\w\.\-]+ APK', content, "landing/test download label")
    content = re.sub(
        r'releases/download/v[\w\.\-]+/SplitUp\.v[\w\.\-]+\.apk',
        f'releases/download/v{version}/SplitUp.v{version}.apk',
        content
    )
    content = re.sub(
        r'Download SplitUp v[\w\.\-]+ APK',
        f'Download SplitUp v{version} APK',
        content
    )
    with open(test_path, "w", encoding="utf-8") as f:
        f.write(content)
    print(f"Updated landing/test/index.html for version {version}")


def update_report_page(version, version_code):
    report_path = "landing/report/index.html"
    if not os.path.exists(report_path):
        return
    with open(report_path, "r", encoding="utf-8") as f:
        content = f.read()
    require_match(r'<input type="text" id="version" placeholder="', content, "landing/report version placeholder")
    content = re.sub(
        r'(<input type="text" id="version" placeholder=")[\w\.\-]+ \(\d+\)(">)',
        rf'\g<1>{version} ({version_code})\g<2>',
        content
    )
    with open(report_path, "w", encoding="utf-8") as f:
        f.write(content)
    print(f"Updated landing/report/index.html for version {version} ({version_code})")


if __name__ == "__main__":
    try:
        ver = get_gradle_version()
        code = get_gradle_version_code()
        changelog_ver, latest_bullets = get_latest_changelog()
        update_readme(ver, latest_bullets)
        update_landing_page(ver, latest_bullets)
        update_test_page(ver)
        update_report_page(ver, code)
        print("Version synchronization completed successfully.")
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
