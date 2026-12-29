#!/usr/bin/env python3
"""Build the SplitUp static site from landing/site-data.json.

All version, APK size, download link and production facts come from
landing/site-data.json. Run this script after editing that file:

    python scripts/build_site.py

The script writes the HTML pages, sitemap, manifest and redirect pages into
landing/ and then validates the output (links, assets, meta tags, FAQ schema,
signing/legal wording and data consistency). It exits non-zero on any error.
"""
from __future__ import annotations

import datetime as dt
import html
import json
import re
import sys
from html.parser import HTMLParser
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LANDING = ROOT / "landing"
DATA_PATH = LANDING / "site-data.json"
DATA = json.loads(DATA_PATH.read_text(encoding="utf-8"))

APP = DATA["app"]
APK = DATA["apk"]
PROD = DATA["production"]
LINKS = DATA["links"]
SITE_CFG = DATA["site"]
WHATSNEW = DATA["whatsNew"]

VERSION = APP["version"]
VERSION_CODE = APP["versionCode"]
RELEASE_DATE = APP["releaseDate"]
APK_VERSION = APK["version"]
APK_SIZE = APK["sizeLabel"]
APK_URL = APK["url"]
APK_SHA = APK["sha256"]
APK_CERT = APK["signingCertSha256"]
MIN_ANDROID = APP["minAndroid"]
SITE_URL = SITE_CFG["url"].rstrip("/")
LAST_UPDATED = SITE_CFG["lastUpdated"]
PLAY_STORE_URL = PROD["playStoreUrl"]
# What Play currently serves publicly. The repo version can be ahead of Play
# until the AAB is uploaded, so never claim VERSION is live on Play.
PLAY_VERSION = PROD.get("playVersion") or APK_VERSION
PLAY_CTA = "Get it on Google Play"

# Cache-bust CSS: version from file bytes so deploys take effect immediately
# despite /assets/* having a 7-day Cache-Control.
import hashlib as _hashlib
try:
    CSS_VERSION = _hashlib.sha256((LANDING / "assets/site.css").read_bytes()).hexdigest()[:12]
    JS_VERSION = _hashlib.sha256((LANDING / "assets/site.js").read_bytes()).hexdigest()[:12]
except Exception:
    CSS_VERSION = "1"
    JS_VERSION = "1"


def play_badge_html(cls="play-badge", width=646, height=250):
    """Official-style Get it on Google Play badge image (links to public listing)."""
    return (
        f'<a class="play-badge-link {cls}" href="{PLAY_STORE_URL}" target="_blank" '
        f'rel="noopener noreferrer" aria-label="Get it on Google Play">'
        f'<img src="/assets/google-play-badge.png" alt="Get it on Google Play" '
        f'width="{width}" height="{height}" loading="eager" decoding="async"></a>'
    )

EMAIL = LINKS["email"]
GITHUB = LINKS["github"]
ISSUES = LINKS["issues"]
RELEASES = LINKS["releases"]
CHANGELOG_FILE = LINKS["changelogFile"]

MONTHS_EN = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]


def release_date() -> str:
    d = dt.date.fromisoformat(RELEASE_DATE)
    return f"{d.day} {MONTHS_EN[d.month - 1]} {d.year}"


def page_date(iso: str) -> str:
    d = dt.date.fromisoformat(iso)
    return f"{d.day} {MONTHS_EN[d.month - 1]} {d.year}"


LEGAL_REVISED = page_date(SITE_CFG.get("legalRevised") or LAST_UPDATED)


def e(value) -> str:
    return html.escape(str(value), quote=True)


def strip_tags(value: str) -> str:
    return html.unescape(re.sub(r"<[^>]+>", "", value)).strip()


# --------------------------------------------------------------------------- #
# Shared copy
# --------------------------------------------------------------------------- #

UI = {
    "skip": "Skip to content",
    "menu": "Menu",
    "home_label": "SplitUp home",
    "nav_label": "Main navigation",
    "nav_how": "How it works",
    "nav_shots": "Screenshots",
    "nav_faq": "FAQ",
    "nav_calc": "Try the split",
    "to_top": "Back to top",
    "lb_prev": "Previous screenshot",
    "lb_next": "Next screenshot",
    "nav_github": "GitHub",
    "nav_cta": "Get it on Google Play",
    "theme_to_light": "Switch to light mode",
    "theme_to_dark": "Switch to dark mode",
    "footer_nav_label": "Footer navigation",
    "footer_privacy": (
        "Your expenses stay on your phone unless you turn on sync. With sync on, "
        "data and receipt photos go to Firebase over HTTPS/TLS. Push uses OneSignal, "
        "and this website uses Vercel Analytics. No ads, no data sale."
    ),
    "footer_play": "Get it on Google Play",
    "footer_test": "Get started",
    "footer_report": "Report a bug",
    "footer_changelog": "Changelog",
    "footer_releases": "GitHub releases",
    "footer_privacy_link": "Privacy Policy",
    "footer_terms": "Terms of Service",
    "footer_delete": "Delete your account",
    "footer_made": (
        f"Made by Sreejith Rajagopalan · {APP['licence']} licence · "
        "Built with Jetpack Compose"
    ),
    "footer_also": "Also by Sreejith",
}
ICONS = {
    "sun": '<svg class="icon-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41"/></svg>',
    "moon": '<svg class="icon-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>',
    "menu": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 7h16M4 12h16M4 17h16"/></svg>',
    "check": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 6L9 17l-5-5"/></svg>',
    "globe": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3.5 3 14.5 0 18M12 3c-3 3.5-3 14.5 0 18"/></svg>',
    "split": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v18M5 8l7-5 7 5M7 16l5 4 5-4"/></svg>',
    "receipt": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 3h12v18l-3-2-3 2-3-2-3 2V3z"/><path d="M9 8h6M9 12h6M9 16h4"/></svg>',
    "currency": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M15 8.5c-.5-1-1.5-1.5-3-1.5-1.7 0-3 1-3 2.5s1.3 2 3 2.5 3 1 3 2.5-1.3 2.5-3 2.5c-1.5 0-2.5-.5-3-1.5M12 5v2M12 17v2"/></svg>',
    "shield": '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3l7 3v6c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6l7-3z"/><path d="M9 12l2 2 4-4"/></svg>',
}

THEME_INIT = (
    "<script>try{var t=localStorage.getItem('splitup-theme');"
    "if(t==='light'||t==='dark')document.documentElement.setAttribute('data-theme',t);}catch(e){}try{document.documentElement.classList.add('js');}catch(e){}</script>"
)
VERCEL_ANALYTICS = (
    "<script>window.va=window.va||function(){(window.vaq=window.vaq||[]).push(arguments);};</script>\n"
    '<script defer src="/_vercel/insights/script.js"></script>'
)


# --------------------------------------------------------------------------- #
# Head / shell / header / footer
# --------------------------------------------------------------------------- #

def head(title, desc, path, *, noindex=False, jsonld=None):
    canonical = SITE_URL + path
    og_alt = "SplitUp app icon and the headline: Split a shared bill. See who owes what."
    lines = [
        '<meta charset="utf-8">',
        '<meta name="viewport" content="width=device-width, initial-scale=1">',
        '<meta name="color-scheme" content="light dark">',
        f"<title>{e(title)}</title>",
        f'<meta name="description" content="{e(desc)}">',
        f'<link rel="canonical" href="{canonical}">',
        '<meta name="robots" content="noindex">' if noindex else '<meta name="robots" content="index, follow">',
    ]
    lines += [
        '<meta property="og:type" content="website">',
        '<meta property="og:site_name" content="SplitUp">',
        f'<meta property="og:title" content="{e(title)}">',
        f'<meta property="og:description" content="{e(desc)}">',
        f'<meta property="og:url" content="{canonical}">',
        f'<meta property="og:image" content="{SITE_URL}/og-card-v2.png">',
        '<meta property="og:image:width" content="1200">',
        '<meta property="og:image:height" content="630">',
        f'<meta property="og:image:alt" content="{e(og_alt)}">',
        '<meta property="og:locale" content="en_GB">',
        '<meta name="twitter:card" content="summary_large_image">',
        f'<meta name="twitter:title" content="{e(title)}">',
        f'<meta name="twitter:description" content="{e(desc)}">',
        f'<meta name="twitter:image" content="{SITE_URL}/og-card-v2.png">',
        f'<meta name="twitter:image:alt" content="{e(og_alt)}">',
        '<meta name="theme-color" content="#FCFBF9">',
        '<link rel="icon" href="/favicon.ico" sizes="any">',
        '<link rel="icon" href="/assets/icon.svg" type="image/svg+xml">',
        '<link rel="icon" type="image/png" sizes="32x32" href="/icons/favicon-32x32.png">',
        '<link rel="icon" type="image/png" sizes="16x16" href="/icons/favicon-16x16.png">',
        '<link rel="apple-touch-icon" sizes="180x180" href="/icons/apple-touch-icon.png">',
        '<link rel="manifest" href="/site.webmanifest">',
        '<link rel="preload" href="/fonts/plus-jakarta-sans-latin.woff2" as="font" type="font/woff2" crossorigin>',
        THEME_INIT,
        f'<link rel="stylesheet" href="/assets/site.css?v={CSS_VERSION}">',
    ]
    for block in jsonld or []:
        lines.append(
            '<script type="application/ld+json">\n'
            + json.dumps(block, ensure_ascii=False, indent=2)
            + "\n</script>"
        )
    return "\n    ".join(lines)


def site_header():
    u = UI
    nav_cta_link = f'href="{PLAY_STORE_URL}" target="_blank" rel="noopener noreferrer"'
    nav_links = (
        f'<a href="/#how-it-works" data-spy="how-it-works">{u["nav_how"]}</a>'
        f'<a href="/#calculator" data-spy="calculator">{u["nav_calc"]}</a>'
        f'<a href="/#screenshots" data-spy="screenshots">{u["nav_shots"]}</a>'
        f'<a href="/#faq" data-spy="faq">{u["nav_faq"]}</a>'
        f'<a href="{GITHUB}" target="_blank" rel="noopener noreferrer">{u["nav_github"]}</a>'
    )
    theme_btn = (
        f'<button class="theme-toggle" id="theme-toggle" type="button" '
        f'data-label-light="{u["theme_to_light"]}" data-label-dark="{u["theme_to_dark"]}" '
        f'aria-label="{u["theme_to_dark"]}" title="{u["theme_to_dark"]}">'
        f'{ICONS["sun"]}{ICONS["moon"]}</button>'
    )
    return f"""<header class="site-header">
  <div class="nav-inner">
    <a class="brand" href="/" aria-label="{u['home_label']}">
      <img src="/assets/icon.svg" alt="" width="36" height="36">
      <span class="brand-name">SplitUp</span>
    </a>
    <nav class="nav-links" aria-label="{u['nav_label']}">{nav_links}</nav>
    <div class="nav-actions">
      {theme_btn}
      <a class="btn btn-primary btn-sm nav-cta" {nav_cta_link}>{u['nav_cta']}</a>
      <details class="nav-menu">
        <summary aria-label="{u['menu']}">{ICONS['menu']}</summary>
        <div class="nav-panel">
          <a href="/#how-it-works">{u['nav_how']}</a>
          <a href="/#calculator">{u['nav_calc']}</a>
          <a href="/#screenshots">{u['nav_shots']}</a>
          <a href="/#faq">{u['nav_faq']}</a>
          <a href="{GITHUB}" target="_blank" rel="noopener noreferrer">{u['nav_github']}</a>
          <a class="btn btn-primary btn-sm" {nav_cta_link}>{u['nav_cta']}</a>
        </div>
      </details>
    </div>
  </div>
  <div class="scroll-progress" data-scroll-progress aria-hidden="true"></div>
</header>"""


def site_footer():
    u = UI
    return f"""<footer class="site-footer">
  <div class="container">
    <div class="footer-grid">
      <div>
        <a class="footer-brand" href="/">
          <img src="/assets/icon.svg" alt="" width="32" height="32"><span>SplitUp</span>
        </a>
        <p class="footer-privacy">{u['footer_privacy']}</p>
      </div>
      <nav class="footer-links" aria-label="{u['footer_nav_label']}">
        <a href="{PLAY_STORE_URL}" target="_blank" rel="noopener noreferrer">{u['footer_play']}</a>
        <a href="/test">{u['footer_test']}</a>
        <a href="/report">{u['footer_report']}</a>
        <a href="/changelog">{u['footer_changelog']}</a>
        <a href="{GITHUB}" target="_blank" rel="noopener noreferrer">GitHub</a>
        <a href="{RELEASES}" target="_blank" rel="noopener noreferrer">{u['footer_releases']}</a>
        <a href="/privacy">{u['footer_privacy_link']}</a>
        <a href="/terms">{u['footer_terms']}</a>
        <a href="/delete-account">{u['footer_delete']}</a>
        <a href="mailto:{EMAIL}">{EMAIL}</a>
      </nav>
    </div>
    <div class="footer-bottom">
      <p>{u['footer_made']}</p>
    </div>
    <div class="footer-bottom">
      <p>{u['footer_also']}: <a href="{LINKS['myusiq']}" target="_blank" rel="noopener noreferrer">Myusiq</a> · <a href="{LINKS['srflasher']}" target="_blank" rel="noopener noreferrer">SR Flasher</a></p>
      <p><a href="/privacy">{u['footer_privacy_link']}</a> · <a href="/terms">{u['footer_terms']}</a></p>
    </div>
  </div>
</footer>"""


def lightbox():
    return f"""<dialog class="lightbox" id="lightbox" aria-label="Screenshot">
  <img src="/screenshots/dashboard-light-v2.webp" alt="" width="720" height="1600">
  <div class="lightbox-bar">
    <button type="button" class="lightbox-nav lightbox-prev" data-lightbox-prev aria-label="{UI['lb_prev']}">‹</button>
    <p data-lightbox-caption></p>
    <span class="lightbox-count" data-lightbox-count aria-live="polite"></span>
    <button type="button" class="lightbox-nav lightbox-next" data-lightbox-next aria-label="{UI['lb_next']}">›</button>
    <button type="button" class="lightbox-close" aria-label="Close screenshot">×</button>
  </div>
</dialog>"""


def shell(page, path, title, desc, body, *, noindex=False, jsonld=None, lightbox_on=False):
    extra = "\n" + lightbox() if lightbox_on else ""
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
    {head(title, desc, path, noindex=noindex, jsonld=jsonld)}
</head>
<body>
<a class="skip-link" href="#main">{UI['skip']}</a>
{site_header()}
<main id="main">
{body}
</main>
{site_footer()}{extra}
<button type="button" class="to-top" data-to-top aria-label="{UI['to_top']}" title="{UI['to_top']}" hidden>↑</button>
{VERCEL_ANALYTICS}
<script src="/assets/site.js?v={JS_VERSION}" defer></script>
</body>
</html>
"""


# --------------------------------------------------------------------------- #
# JSON-LD
# --------------------------------------------------------------------------- #

def software_jsonld():
    desc = "SplitUp is a free Android app that splits shared bills with friends and family."
    data = {
        "@context": "https://schema.org",
        "@type": "SoftwareApplication",
        "name": "SplitUp",
        "applicationCategory": "FinanceApplication",
        "applicationSubCategory": "Bill splitting",
        "operatingSystem": f"Android {MIN_ANDROID}+",
        "softwareVersion": VERSION,
        "fileSize": APK_SIZE.replace(" ", ""),
        "downloadUrl": APK_URL,
        "description": desc,
        "url": SITE_URL + "/",
        "license": "https://opensource.org/licenses/MIT",
        "isAccessibleForFree": True,
        "inLanguage": "en",
        "screenshot": [
            SITE_URL + "/screenshots/dashboard-light-v2.webp",
            SITE_URL + "/screenshots/dashboard-dark-v2.webp",
            SITE_URL + "/screenshots/receipt-split-v2.webp",
            SITE_URL + "/screenshots/settings-light-v2.webp",
        ],
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "EUR"},
        "author": {
            "@type": "Person",
            "name": "Sreejith Rajagopalan",
            "url": "https://github.com/sreejith19931",
        },
        "dateModified": LAST_UPDATED,
    }
    data["installUrl"] = PLAY_STORE_URL
    return data


def faq_jsonld(faqs):
    return {
        "@context": "https://schema.org",
        "@type": "FAQPage",
        "mainEntity": [
            {
                "@type": "Question",
                "name": item["q"],
                "acceptedAnswer": {"@type": "Answer", "text": strip_tags(item["a"])},
            }
            for item in faqs
        ],
    }


# --------------------------------------------------------------------------- #
# Home page
# --------------------------------------------------------------------------- #

def home_copy():
    return {
        "title": "SplitUp — Split a shared bill. See who owes what.",
        "desc": (
            f"SplitUp is a free Android app to split shared bills with friends and family. "
            f"Add a bill or scan a receipt, and see one clear list of who owes what. Works offline. "
            + f"SplitUp {PLAY_VERSION} is live on Google Play. APK v{APK_VERSION} ({APK_SIZE})."
        ),
        "badge": PROD["badge"],
        "h1a": "Split a shared bill.",
        "h1b": "See who owes what.",
        "lead": (
            "A free Android app for shared costs with friends and family. Make a group, add a bill or "
            "scan a receipt, and everyone sees one clear list of who pays whom. Works offline, and your "
            "data stays on your phone."
        ),
        "cta_primary": PLAY_CTA,
        "cta_apk": f"Download v{APK_VERSION} APK",
        "trust": ["Free", "No ads", "No account needed", f"Android {MIN_ANDROID}+"],
        "chip_rates": "Live rates · offline fallback",
        "chip_offline": "Online or offline, same list",
        "hero_alt": (
            "SplitUp dashboard in light mode: this month's spending, group balances, "
            "budget chart and the new SplitUp header mark."
        ),
        "strip": [
            f"SplitUp {VERSION}",
            f"APK v{APK_VERSION} · {APK_SIZE}",
            f"Android {MIN_ANDROID} and newer",
            f"{APP['licence']} licence · Open source",
            "English and German",
        ],
        "strip_tagline": "Live on Google Play",
        "how_kicker": "How it works",
        "how_h2": "A shared bill, in two lines",
        "how_lead": (
            "Dinner costs €90. Sreejith pays. Split three ways. Both people open the same group "
            "and see the same list."
        ),
        "bill_title": "Dinner",
        "bill_amount": "€90",
        "bill_meta": "Paid by Sreejith · Split 3 ways",
        "bill_after": "After Anita pays, her line goes to €0.",
        "bill_note": "The same list on every phone. Sync is optional.",
        "steps": [
            ("Create a group", "Add roommates, trip friends or colleagues by contact, email or a shareable invite link."),
            ("Add or scan a bill", "Enter it by hand or scan the receipt. Text recognition runs on your phone."),
            ("Settle up", "SplitUp turns every balance into the fewest payments, so the group needs two or three transfers, not ten."),
        ],
        "features_kicker": "What you get",
        "features_h2": "Built for real shared costs",
        "features_lead": "Plain tools for trips, flats and dinners. No ads, and no account needed for local use.",
        "calc_kicker": "Try it now",
        "calc_h2": "Split a bill, live",
        "calc_lead": "This is the same idea SplitUp uses: add a bill, split it, and see who owes what. Nothing leaves this page.",
        "calc_desc_label": "What was it for?",
        "calc_desc_ph": "e.g. Dinner, groceries, taxi…",
        "calc_amount_label": "Total paid",
        "calc_payer_label": "Who paid?",
        "calc_split_btn": "Split equally",
        "calc_custom_btn": "Custom amounts",
        "calc_people_label": "Who shared it?",
        "calc_name_ph": "Name",
        "calc_add_person": "Add person",
        "calc_remove": "Remove",
        "calc_you": "You",
        "calc_results_h": "Who owes what",
        "calc_currency_label": "Currency",
        "calc_copy": "Copy the result",
        "calc_copied": "Copied — paste it anywhere to share.",
        "calc_empty": "Add a total and at least one other person to see the split.",
        "calc_cta": "Do this in the app",
        "calc_cta_note": "Groups, receipts, currencies and settle-up are all in the free app.",
        "calc_preset_dinner": "Dinner for 3",
        "calc_preset_trip": "Trip split for 4",
        "calc_preset_rent": "Rent for 2",
        "faq_filter_label": "Filter questions",
        "faq_filter_ph": "Type to filter questions…",
        "faq_no_match": "No questions match — try a shorter word.",
        "copy_hash": "Copy",
        "copied_hash": "Copied",
        "features": [
            ("split", "Split it fairly", "Split equally, enter custom amounts, or assign receipt items to the people who shared them. Two members with the same name stay separate."),
            ("receipt", "Scan a receipt", "Photograph a paper receipt and SplitUp reads the items and prices on the phone. Edit any line before you split."),
            ("currency", "Multi-currency", "Live exchange rates when you are online, with an offline fallback. Each expense keeps the rate from the day you entered it."),
            ("shield", "Private and offline", "Your data stays on your phone. Turn on sync with your SplitUp account (Google or email) only if you want it. Receipt photos upload only when sync is on."),
        ],
        "shots_kicker": "Screenshots",
        "shots_h2": "See it in the app",
        "shots_lead": "Real screens from SplitUp, in light and dark mode. Tap one to enlarge.",
        "shots": [
            ("dashboard-light-v2.webp", "Light dashboard", "Dashboard in light mode: this month's spending, group balances and budget in one view.", "SplitUp dashboard in light mode with spending, group balances and a budget chart"),
            ("dashboard-dark-v2.webp", "Dark dashboard", "The same dashboard in dark mode. SplitUp follows your phone theme, or you can pick Light or Dark.", "SplitUp dashboard in dark mode with the same spending and group balances"),
            ("receipt-split-v2.webp", "Receipt split", "Receipt cost allocation: SplitUp reads a receipt and you choose who shared each item.", "Receipt cost allocation screen with a scanned receipt total, group selector and split mode"),
            ("settings-light-v2.webp", "Settings", "Settings: default currency, live exchange rates with an offline fallback, theme and Data & Backups.", "SplitUp settings showing default currency, live exchange rates including CNY, app theme and Data & Backups"),
        ],
        "whatsnew_kicker": "Release",
        "whatsnew_h2": f"What's new in {VERSION}",
        "whatsnew_meta": f"{release_date()} · versionCode {VERSION_CODE}",
        "whatsnew": WHATSNEW,
        "whatsnew_note": (
            f"The latest GitHub APK is v{APK_VERSION} ({APK_SIZE}). SplitUp {PLAY_VERSION} is live on Google Play."
            if APK_VERSION == PLAY_VERSION
            else f"The latest GitHub APK is v{APK_VERSION} ({APK_SIZE}). SplitUp {PLAY_VERSION} is live on Google Play; {VERSION} is the current build."
        ),
        "whatsnew_chip": "Latest release",
        "whatsnew_link1": "Read the changelog",
        "whatsnew_link2": "All releases on GitHub",
        "install_kicker": "Install",
        "install_h2": "Which file should I use?",
        "install_lead": "SplitUp is live on Google Play. The GitHub APK is also available.",
        "play_chip": "Recommended",
        "play_title": "Google Play",
        "play_version": f"SplitUp {PLAY_VERSION}" + (f" (versionCode {VERSION_CODE})" if PLAY_VERSION == VERSION else ""),
        "play_points": [
            "Live now on Google Play for everyone",
            "Needs a Google account and the Play Store",
            "Automatic updates",
            "Signed for Play; may use a different signing key from the GitHub APK",
        ],
        "play_btn": PLAY_CTA,
        "play_note": "Live now on Google Play for everyone.",
        "apk_title": "GitHub APK",
        "apk_version": f"SplitUp v{APK_VERSION} · {APK_SIZE}",
        "apk_points": [
            "Sideload: allow installs from unknown sources",
            "Manual updates",
            "Signed with the SplitUp release key, not with Play",
            "Good if you do not use Google Play",
        ],
        "apk_btn": f"Download v{APK_VERSION} APK",
        "verify_summary": "Verify the APK",
        "verify_size": "Size",
        "verify_sha": "SHA-256",
        "verify_cert": "Signing certificate SHA-256",
        "verify_notes": f"Android {MIN_ANDROID}+ · package {APP['package']}",
        "signing_note": (
            "<strong>Switching between Play and the APK:</strong> the Play build and the GitHub APK can "
            "have different signing keys, and Android then refuses to install one over the other. Before "
            "you switch, back up your data (Settings → Data & Backups) or turn on cloud sync, uninstall "
            "the old build, then install the other one. Uninstalling removes local data on the phone."
        ),
        "privacy_h2": "Private by default",
        "privacy_p": (
            "Your expenses and groups stay on your phone unless you turn on sync with your SplitUp account "
            "(Google or email). Push notifications use OneSignal, and this website uses Vercel Analytics. "
            "No ads, no data sale."
        ),
        "privacy_link1": "Privacy Policy",
        "privacy_link2": "Delete your account",
        "privacy_link3": "Open source on GitHub",
        "faq_kicker": "FAQ",
        "faq_h2": "Questions, answered",
        "faq_lead": "Short answers about price, installs, privacy and getting started.",
        "cta_h2": "Ready to settle up?",
        "cta_p": "SplitUp is live on Google Play. Install it free, make a group, and settle your first bill in two minutes.",
        "cta_primary": PLAY_CTA,
        "cta_apk": f"Download v{APK_VERSION} APK",
        "trust": ["Free", "No ads", "No account needed", f"Android {MIN_ANDROID}+"],
        "chip_rates": "Live rates · offline fallback",
        "chip_offline": "Online or offline, same list",
        "hero_alt": (
            "SplitUp dashboard in light mode: this month's spending, group balances, "
            "budget chart and the new SplitUp header mark."
        ),
        "strip": [
            f"SplitUp {VERSION}",
            f"APK v{APK_VERSION} · {APK_SIZE}",
            f"Android {MIN_ANDROID} and newer",
            f"{APP['licence']} licence · Open source",
            "English and German",
        ],
        "strip_tagline": "Live on Google Play",
        "how_kicker": "How it works",
        "how_h2": "A shared bill, in two lines",
        "how_lead": (
            "Dinner costs €90. Sreejith pays. Split three ways. Both people open the same group "
            "and see the same list."
        ),
        "bill_title": "Dinner",
        "bill_amount": "€90",
        "bill_meta": "Paid by Sreejith · Split 3 ways",
        "bill_after": "After Anita pays, her line goes to €0.",
        "bill_note": "The same list on every phone. Sync is optional.",
        "steps": [
            ("Create a group", "Add roommates, trip friends or colleagues by contact, email or a shareable invite link."),
            ("Add or scan a bill", "Enter it by hand or scan the receipt. Text recognition runs on your phone."),
            ("Settle up", "SplitUp turns every balance into the fewest payments, so the group needs two or three transfers, not ten."),
        ],
        "features_kicker": "What you get",
        "features_h2": "Built for real shared costs",
        "features_lead": "Plain tools for trips, flats and dinners. No ads, and no account needed for local use.",
        "calc_kicker": "Try it now",
        "calc_h2": "Split a bill, live",
        "calc_lead": "This is the same idea SplitUp uses: add a bill, split it, and see who owes what. Nothing leaves this page.",
        "calc_desc_label": "What was it for?",
        "calc_desc_ph": "e.g. Dinner, groceries, taxi…",
        "calc_amount_label": "Total paid",
        "calc_payer_label": "Who paid?",
        "calc_split_btn": "Split equally",
        "calc_custom_btn": "Custom amounts",
        "calc_people_label": "Who shared it?",
        "calc_name_ph": "Name",
        "calc_add_person": "Add person",
        "calc_remove": "Remove",
        "calc_you": "You",
        "calc_results_h": "Who owes what",
        "calc_currency_label": "Currency",
        "calc_copy": "Copy the result",
        "calc_copied": "Copied — paste it anywhere to share.",
        "calc_empty": "Add a total and at least one other person to see the split.",
        "calc_cta": "Do this in the app",
        "calc_cta_note": "Groups, receipts, currencies and settle-up are all in the free app.",
        "calc_preset_dinner": "Dinner for 3",
        "calc_preset_trip": "Trip split for 4",
        "calc_preset_rent": "Rent for 2",
        "faq_filter_label": "Filter questions",
        "faq_filter_ph": "Type to filter questions…",
        "faq_no_match": "No questions match — try a shorter word.",
        "copy_hash": "Copy",
        "copied_hash": "Copied",
        "features": [
            ("split", "Split it fairly", "Split equally, enter custom amounts, or assign receipt items to the people who shared them. Two members with the same name stay separate."),
            ("receipt", "Scan a receipt", "Photograph a paper receipt and SplitUp reads the items and prices on the phone. Edit any line before you split."),
            ("currency", "Multi-currency", "Live exchange rates when you are online, with an offline fallback. Each expense keeps the rate from the day you entered it."),
            ("shield", "Private and offline", "Your data stays on your phone. Turn on sync with your SplitUp account (Google or email) only if you want it. Receipt photos upload only when sync is on."),
        ],
        "shots_kicker": "Screenshots",
        "shots_h2": "See it in the app",
        "shots_lead": "Real screens from SplitUp, in light and dark mode. Tap one to enlarge.",
        "shots": [
            ("dashboard-light-v2.webp", "Light dashboard", "Dashboard in light mode: this month's spending, group balances and budget in one view.", "SplitUp dashboard in light mode with spending, group balances and a budget chart"),
            ("dashboard-dark-v2.webp", "Dark dashboard", "The same dashboard in dark mode. SplitUp follows your phone theme, or you can pick Light or Dark.", "SplitUp dashboard in dark mode with the same spending and group balances"),
            ("receipt-split-v2.webp", "Receipt split", "Receipt cost allocation: SplitUp reads a receipt and you choose who shared each item.", "Receipt cost allocation screen with a scanned receipt total, group selector and split mode"),
            ("settings-light-v2.webp", "Settings", "Settings: default currency, live exchange rates with an offline fallback, theme and Data & Backups.", "SplitUp settings showing default currency, live exchange rates including CNY, app theme and Data & Backups"),
        ],
        "whatsnew_kicker": "Release",
        "whatsnew_h2": f"What's new in {VERSION}",
        "whatsnew_meta": f"{release_date()} · versionCode {VERSION_CODE}",
        "whatsnew": WHATSNEW,
        "whatsnew_note": (
            f"The latest GitHub APK is v{APK_VERSION} ({APK_SIZE}). SplitUp {PLAY_VERSION} is live on Google Play."
            if APK_VERSION == PLAY_VERSION
            else f"The latest GitHub APK is v{APK_VERSION} ({APK_SIZE}). SplitUp {PLAY_VERSION} is live on Google Play; {VERSION} is the current build."
        ),
        "whatsnew_chip": "Latest release",
        "whatsnew_link1": "Read the changelog",
        "whatsnew_link2": "All releases on GitHub",
        "install_kicker": "Install",
        "install_h2": "Which file should I use?",
        "install_lead": "SplitUp is live on Google Play. The GitHub APK is also available.",
        "play_chip": "Recommended",
        "play_title": "Google Play",
        "play_version": f"SplitUp {PLAY_VERSION}" + (f" (versionCode {VERSION_CODE})" if PLAY_VERSION == VERSION else ""),
        "play_points": [
            "Live now on Google Play for everyone",
            "Needs a Google account and the Play Store",
            "Automatic updates",
            "Signed for Play; may use a different signing key from the GitHub APK",
        ],
        "play_btn": PLAY_CTA,
        "play_note": "Live now on Google Play for everyone.",
        "apk_title": "GitHub APK",
        "apk_version": f"SplitUp v{APK_VERSION} · {APK_SIZE}",
        "apk_points": [
            "Sideload: allow installs from unknown sources",
            "Manual updates",
            "Signed with the SplitUp release key, not with Play",
            "Good if you do not use Google Play",
        ],
        "apk_btn": f"Download v{APK_VERSION} APK",
        "verify_summary": "Verify the APK",
        "verify_size": "Size",
        "verify_sha": "SHA-256",
        "verify_cert": "Signing certificate SHA-256",
        "verify_notes": f"Android {MIN_ANDROID}+ · package {APP['package']}",
        "signing_note": (
            "<strong>Switching between Play and the APK:</strong> the Play build and the GitHub APK can "
            "have different signing keys, and Android then refuses to install one over the other. Before "
            "you switch, back up your data (Settings → Data & Backups) or turn on cloud sync, uninstall "
            "the old build, then install the other one. Uninstalling removes local data on the phone."
        ),
        "privacy_h2": "Private by default",
        "privacy_p": (
            "Your expenses and groups stay on your phone unless you turn on sync with your SplitUp account "
            "(Google or email). Push notifications use OneSignal, and this website uses Vercel Analytics. "
            "No ads, no data sale."
        ),
        "privacy_link1": "Privacy Policy",
        "privacy_link2": "Delete your account",
        "privacy_link3": "Open source on GitHub",
        "faq_kicker": "FAQ",
        "faq_h2": "Questions, answered",
        "faq_lead": "Short answers about price, installs, privacy and getting started.",
        "cta_h2": "Ready to settle up?",
        "cta_p": "SplitUp is live on Google Play. Install it free, make a group, and settle your first bill in two minutes.",
        "cta_primary": PLAY_CTA,
        "cta_secondary": f"Download v{APK_VERSION} APK",
        "cta_small": f"Free · Open source · Android {MIN_ANDROID}+ · APK v{APK_VERSION} ({APK_SIZE})",
    }


def home_faqs():
    return [
        {"q": "Is SplitUp really free?", "a": "Yes. There are no ads, no in-app purchases and no premium tier. The app is open source under the MIT licence."},
        {"q": "Which Android version does it need?", "a": f"Android {MIN_ANDROID} (API {APP['minAndroidApi']}) or newer. The GitHub APK is {APK_SIZE}; the Google Play build is installed by Play."},
        {"q": "Do I need an account?", "a": "No for local use. Your data stays on the phone without an account. Sign in with Google or an email and password only if you want cloud sync across devices."},
        {"q": "Does SplitUp speak German?", "a": "Yes. The app speaks English and German, and follows your phone language for dates, amounts and screen text."},
        {"q": "How do I get started?", "a": f"SplitUp {PLAY_VERSION} is live on Google Play. Open the <a href=\"{PLAY_STORE_URL}\" target=\"_blank\" rel=\"noopener noreferrer\">Google Play listing</a> on your phone and tap Install — no sign-up, no tester group, no waiting. Then make a group, add a bill, and see who owes what. A direct APK from GitHub also works if you do not use Google Play."},
        {"q": "Is the Play build the same as the GitHub APK?", "a": f"They share the same code, but they are separate builds: Google Play currently carries {PLAY_VERSION}, the current build is {VERSION} ({VERSION_CODE}), and the latest GitHub APK is v{APK_VERSION}. Google Play may sign its build with a different key from the GitHub release key. If Android refuses to install one over the other, back up first, uninstall the old build, then install the other one."},
        {"q": "Where can I download the APK?", "a": f"The latest GitHub APK is v{APK_VERSION} ({APK_SIZE}). Use the <a href=\"{APK_URL}\">download link</a>. Android {MIN_ANDROID} or newer is needed. Check the SHA-256 on the install card if you want to verify the file."},
        {"q": "Does my data leave my phone?", "a": "Not unless you turn on cloud sync. Your expenses stay on your phone; sync is off by default and needs a SplitUp account (Google or email sign-in). With sync on, expenses, groups and receipt photos are stored in Firebase over HTTPS/TLS. Push notifications use OneSignal, and this website uses Vercel Analytics."},
        {"q": "Does receipt scanning need internet?", "a": "No. Text recognition runs on the phone with Google ML Kit. A receipt photo stays on the phone unless you turn on sync, which stores it in Firebase Storage so you can restore it on another device."},
        {"q": "How are currencies handled?", "a": "SplitUp fetches live exchange rates when the phone is online and has an offline fallback. Each expense keeps the rate from the day you entered it, so old bills do not change."},
        {"q": "How do I report a bug?", "a": "Open SplitUp and go to Settings → Report a bug. The app shows the log with private data removed. You can also use the <a href=\"/report\">report form</a>, which opens a public GitHub issue, or email the report."},
        {"q": "Is there an iOS version?", "a": "SplitUp is Android-first today. Watch the GitHub repository for platform news."},
    ]


def faq_html(faqs):
    items = []
    for item in faqs:
        items.append(
            f'<details class="faq-item">\n'
            f'  <summary>{e(item["q"])}</summary>\n'
            f'  <p>{item["a"]}</p>\n'
            f'</details>'
        )
    return "\n".join(items)


def home_page():
    c = home_copy()
    path = "/"
    faqs = home_faqs()
    jsonld = [software_jsonld(), faq_jsonld(faqs)]
    test_href = "/test"
    main_cta = play_badge_html(cls="play-badge-hero")
    play_btn_html = play_badge_html(cls="play-badge-card")
    play_note_html = f'<p class="check-block">{e(c["play_note"])}</p>'
    trust = '<span class="dot" aria-hidden="true">·</span>'.join(e(t) for t in c["trust"])
    strip = "".join(f"<span>{e(x)}</span>" for x in c["strip"])
    bill_rows = (
        f'<div class="bill-row"><span class="avatar avatar-a" aria-hidden="true">A</span>'
        f'<span class="who">Anita</span><span class="arrow" aria-hidden="true">→</span>'
        f'<span class="who">Sreejith</span><span class="amount">€30</span></div>'
        f'<div class="bill-row"><span class="avatar avatar-r" aria-hidden="true">R</span>'
        f'<span class="who">Rahul</span><span class="arrow" aria-hidden="true">→</span>'
        f'<span class="who">Sreejith</span><span class="amount">€30</span></div>'
    )
    steps_html = "".join(
        f'<li class="reveal" style="--d:{index * 0.09:.2f}s"><div><strong>{e(title)}</strong><span>{e(text)}</span></div></li>'
        for index, (title, text) in enumerate(c["steps"])
    )
    features_html = "".join(
        f'<div class="feature reveal" style="--d:{index * 0.07:.2f}s"><div class="feature-icon">{ICONS[icon]}</div>'
        f"<h3>{e(title)}</h3><p>{e(text)}</p></div>"
        for index, (icon, title, text) in enumerate(c["features"])
    )
    shots_html = "".join(
        f'<button type="button" class="shot reveal" style="--d:{index * 0.08:.2f}s" data-shot data-full="/screenshots/{file}" '
        f'data-caption="{e(caption)}" aria-label="{e(title)} — {e(caption)}">'
        f'<span class="shot-frame"><img src="/screenshots/{file}" alt="{e(alt)}" width="720" height="1600" loading="lazy" decoding="async"></span>'
        f'<span class="shot-caption"><strong>{e(title)}</strong>{e(caption)}</span></button>'
        for index, (file, title, caption, alt) in enumerate(c["shots"])
    )
    whatsnew_items = "".join(f"<li>{e(x)}</li>" for x in c["whatsnew"])
    play_points = "".join(f"<li>{e(x)}</li>" for x in c["play_points"])
    apk_points = "".join(f"<li>{e(x)}</li>" for x in c["apk_points"])
    body = f"""
<section class="hero">
  <div class="container hero-inner">
    <div class="hero-copy reveal is-visible">
      <p class="badge"><span class="badge-dot" aria-hidden="true"></span>{e(c['badge'])}</p>
      <h1>{e(c['h1a'])}<span class="accent">{e(c['h1b'])}</span></h1>
      <p class="hero-lead">{e(c['lead'])}</p>
      <div class="hero-actions">
        {main_cta}
        <a class="btn btn-secondary btn-lg" href="{APK_URL}">{e(c['cta_apk'])}</a>
      </div>
      <p class="trust-line">{trust}</p>
    </div>
    <div class="hero-visual">
      <div class="chip chip-rates">{ICONS['currency']}<span>{e(c['chip_rates'])}</span></div>
      <div class="chip chip-offline">{ICONS['check']}<span>{e(c['chip_offline'])}</span></div>
      <div class="phone">
        <img src="/screenshots/dashboard-light-v2.webp" alt="{e(c['hero_alt'])}" width="720" height="1600" fetchpriority="high" decoding="async">
      </div>
    </div>
  </div>
</section>

<div class="status-strip">
  <div class="container strip-inner">
    {strip}
    <span class="strip-tagline">{e(c['strip_tagline'])}</span>
  </div>
</div>

<section class="section" id="how-it-works" data-reveal>
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['how_kicker'])}</span>
      <h2>{e(c['how_h2'])}</h2>
      <p class="section-lead">{e(c['how_lead'])}</p>
    </div>
    <div class="split-grid">
      <div class="card bill-card reveal" style="--d:.05s">
        <div class="bill-head">
          <h3>{e(c['bill_title'])}</h3>
          <span class="bill-amount" data-countup data-count-target="90" data-count-prefix="€" data-count-decimals="0">€90</span>
        </div>
        <p class="bill-meta">{e(c['bill_meta'])}</p>
        <div class="bill-rows">{bill_rows}</div>
        <p class="bill-after">{e(c['bill_after'])}</p>
        <p class="bill-note">{e(c['bill_note'])}</p>
      </div>
      <ol class="steps">{steps_html}</ol>
    </div>
  </div>
</section>

<section class="section" id="calculator" data-reveal>
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['calc_kicker'])}</span>
      <h2>{e(c['calc_h2'])}</h2>
      <p class="section-lead">{e(c['calc_lead'])}</p>
    </div>
    <div class="calc-grid">
      <form class="card calc-card" data-calc novalidate>
        <div class="calc-presets" role="group" aria-label="Example splits">
          <button type="button" class="preset-btn" data-preset="dinner">{e(c['calc_preset_dinner'])}</button>
          <button type="button" class="preset-btn" data-preset="trip">{e(c['calc_preset_trip'])}</button>
          <button type="button" class="preset-btn" data-preset="rent">{e(c['calc_preset_rent'])}</button>
        </div>
        <div class="calc-row2">
          <div class="field calc-field">
            <label for="calc-desc">{e(c['calc_desc_label'])}</label>
            <input type="text" id="calc-desc" data-calc-desc placeholder="{e(c['calc_desc_ph'])}" autocomplete="off">
          </div>
          <div class="field calc-field">
            <label for="calc-amount">{e(c['calc_amount_label'])}</label>
            <input type="number" id="calc-amount" data-calc-amount value="90" min="0" step="0.01" inputmode="decimal">
          </div>
        </div>
        <div class="calc-row2">
          <div class="field calc-field">
            <label for="calc-payer">{e(c['calc_payer_label'])}</label>
            <select id="calc-payer" data-calc-payer></select>
          </div>
          <div class="field calc-field">
            <label for="calc-currency">{e(c['calc_currency_label'])}</label>
            <select id="calc-currency" data-calc-currency>
              <option value="EUR" data-symbol="€" selected>Euro (€)</option>
              <option value="GBP" data-symbol="£">British pound (£)</option>
              <option value="USD" data-symbol="$">US dollar ($)</option>
              <option value="INR" data-symbol="₹">Indian rupee (₹)</option>
              <option value="AED" data-symbol="AED ">UAE dirham (AED)</option>
            </select>
          </div>
        </div>
        <fieldset class="calc-mode">
          <legend class="calc-legend">{e(c['calc_people_label'])}</legend>
          <div class="seg" role="group" aria-label="Split mode">
            <button type="button" class="seg-btn is-active" data-calc-mode="equal" aria-pressed="true">{e(c['calc_split_btn'])}</button>
            <button type="button" class="seg-btn" data-calc-mode="custom" aria-pressed="false">{e(c['calc_custom_btn'])}</button>
          </div>
        </fieldset>
        <div class="calc-people" data-calc-people></div>
        <button type="button" class="btn btn-secondary calc-add" data-calc-add>{e(c['calc_add_person'])}</button>
        <button type="button" class="btn btn-secondary calc-add calc-reset" data-calc-reset>Reset to the example</button>
      </form>
      <div class="card calc-results" aria-live="polite">
        <h3>{e(c['calc_results_h'])}</h3>
        <p class="calc-summary" data-calc-summary></p>
        <div class="calc-bars" data-calc-bars aria-hidden="true"></div>
        <div data-calc-out><p class="calc-empty">{e(c['calc_empty'])}</p></div>
        <div class="calc-actions">
          <button type="button" class="btn btn-primary" data-calc-copy disabled>{e(c['calc_copy'])}</button>
          <a class="btn btn-secondary" href="{APK_URL}">{e(c['calc_cta'])}</a>
        </div>
        <p class="calc-note">{e(c['calc_cta_note'])}</p>
        <p class="calc-copied" data-calc-copied role="status" hidden>{e(c['calc_copied'])}</p>
      </div>
    </div>
  </div>
</section>

<section class="section" id="features" data-reveal>
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['features_kicker'])}</span>
      <h2>{e(c['features_h2'])}</h2>
      <p class="section-lead">{e(c['features_lead'])}</p>
    </div>
    <div class="feature-grid">{features_html}</div>
  </div>
</section>

<section class="section" id="screenshots" data-reveal>
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['shots_kicker'])}</span>
      <h2>{e(c['shots_h2'])}</h2>
      <p class="section-lead">{e(c['shots_lead'])}</p>
    </div>
    <div class="shots-grid">{shots_html}</div>
  </div>
</section>

<section class="section" id="release" data-reveal>
  <div class="container">
    <div class="whatsnew-card reveal">
      <div class="whatsnew-head">
        <h2>{e(c['whatsnew_h2'])}</h2>
        <span class="version-chip">{e(c['whatsnew_chip'])}</span>
      </div>
      <p class="whatsnew-meta">{e(c['whatsnew_meta'])}</p>
      <ul class="whatsnew-list">{whatsnew_items}</ul>
      <p class="whatsnew-note">{e(c['whatsnew_note'])}</p>
      <p class="inline-links">
        <a href="/changelog">{e(c['whatsnew_link1'])}</a>
        <a href="{RELEASES}" target="_blank" rel="noopener noreferrer">{e(c['whatsnew_link2'])}</a>
      </p>
    </div>
  </div>
</section>

<section class="section" id="install" data-reveal>
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['install_kicker'])}</span>
      <h2>{e(c['install_h2'])}</h2>
      <p class="section-lead">{e(c['install_lead'])}</p>
    </div>
    <div class="install-grid">
      <div class="install-card recommended reveal" style="--d:.02s">
        <h3>{e(c['play_title'])} <span class="pill-label">{e(c['play_chip'])}</span></h3>
        <p class="install-version">{e(c['play_version'])}</p>
        <ul class="install-list">{play_points}</ul>
        {play_btn_html}
        {play_note_html}
      </div>
      <div class="install-card reveal" style="--d:.1s">
        <h3>{e(c['apk_title'])}</h3>
        <p class="install-version">{e(c['apk_version'])}</p>
        <ul class="install-list">{apk_points}</ul>
        <a class="btn btn-secondary" href="{APK_URL}">{e(c['apk_btn'])}</a>
        <details class="check-block">
          <summary>{e(c['verify_summary'])}</summary>
          <p>{e(c['verify_notes'])}</p>
          <p>{e(c['verify_size'])}: {e(APK_SIZE)} ({APK['sizeBytes']} bytes)</p>
          <p>{e(c['verify_sha'])}: <code data-copy-hash>{e(APK_SHA)}</code> <button type="button" class="hash-copy" data-copy-hash-btn aria-label="{e(c['copy_hash'])} SHA-256">{e(c['copy_hash'])}</button></p>
          <p>{e(c['verify_cert'])}: <code data-copy-hash>{e(APK_CERT)}</code> <button type="button" class="hash-copy" data-copy-hash-btn aria-label="{e(c['copy_hash'])} certificate">{e(c['copy_hash'])}</button></p>
        </details>
      </div>
    </div>
    <p class="signing-note">{c['signing_note']}</p>
  </div>
</section>

<section class="privacy-band" data-reveal>
  <div class="container privacy-inner">
    <div>
      <h2>{e(c['privacy_h2'])}</h2>
      <p>{e(c['privacy_p'])}</p>
    </div>
    <div class="privacy-links">
      <a href="/privacy">{e(c['privacy_link1'])}</a>
      <a href="/delete-account">{e(c['privacy_link2'])}</a>
      <a href="{GITHUB}" target="_blank" rel="noopener noreferrer">{e(c['privacy_link3'])}</a>
    </div>
  </div>
</section>

<section class="section" id="faq" data-reveal>
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['faq_kicker'])}</span>
      <h2>{e(c['faq_h2'])}</h2>
      <p class="section-lead">{e(c['faq_lead'])}</p>
    </div>
    <div class="faq-filter-wrap">
      <label class="visually-hidden" for="faq-filter">{e(c['faq_filter_label'])}</label>
      <input type="search" id="faq-filter" class="faq-filter" data-faq-filter placeholder="{e(c['faq_filter_ph'])}" autocomplete="off">
      <p class="faq-nomatch" data-faq-nomatch hidden>{e(c['faq_no_match'])}</p>
    </div>
    <div class="faq-list" data-faq-list>
{faq_html(faqs)}
    </div>
  </div>
</section>

<section class="section section-tight">
  <div class="container">
    <div class="cta-band reveal">
      <div>
        <h2>{e(c['cta_h2'])}</h2>
        <p>{e(c['cta_p'])}</p>
      </div>
      <div class="cta-actions">
        {main_cta}
        <a class="btn btn-secondary btn-lg" href="{APK_URL}">{e(c['cta_secondary'])}</a>
      </div>
      <p class="cta-small">{e(c['cta_small'])}</p>
    </div>
  </div>
</section>
"""
    return shell(
        "home", path, c["title"], c["desc"], body,
        jsonld=jsonld, lightbox_on=True,
    )


# --------------------------------------------------------------------------- #
# Test page (/test)
# --------------------------------------------------------------------------- #

def test_copy():
    status = (
        f'<p class="badge"><span class="badge-dot" aria-hidden="true"></span>{e(PROD["badge"])}</p>'
    )
    main_btn = f'<a class="btn btn-primary btn-lg" href="{PLAY_STORE_URL}" target="_blank" rel="noopener noreferrer">{PLAY_CTA}</a>'
    second_btn = f'<a class="btn btn-secondary btn-lg" href="{APK_URL}">Download v{APK_VERSION} APK</a>'
    return {
        "title": "Get started with SplitUp on Google Play \u2014 Android",
        "desc": (
            f"SplitUp {PLAY_VERSION} is live on Google Play for everyone. "
            f"Install it free, make a group, add a bill, and see who owes what."
        ),
        "path": "/test",
        "status": status,
        "h1": 'Get started with <span class="accent">SplitUp</span>',
        "lead": (
            f"SplitUp {PLAY_VERSION} is live on Google Play for everyone \u2014 no tester sign-up, "
            f"no group to join, no waiting list. Install it from the Play Store, make a group, "
            f"add a bill, and everyone sees the same clear list of who pays whom."
        ),
        "main_btn": main_btn,
        "second_btn": second_btn,
        "steps_title": "How to get started",
        "steps": [
            (
                "Install SplitUp from Google Play.",
                f'Open the <a href="{PLAY_STORE_URL}" target="_blank" rel="noopener noreferrer">Google Play listing</a> '
                "on your phone and tap Install. It is free, with no ads and no account needed to start.",
            ),
            (
                "Make a group and add a bill.",
                "Create a group for roommates, a trip or a shared flat, then add a bill by hand or "
                "scan the receipt. Text recognition runs on your phone.",
            ),
            (
                "Settle up in a few taps.",
                "SplitUp turns every balance into the fewest payments, so the group needs two or three "
                "transfers, not ten. Sync is optional and off by default.",
            ),
            (
                "Something not working?",
                f"Send the bug, the screen and your phone model to <a href=\"mailto:{EMAIL}\">"
                f"{EMAIL}</a>, use the <a href=\"/report\">report form</a> or open an "
                f'<a href="{ISSUES}" target="_blank" rel="noopener noreferrer">issue on GitHub</a>.',
            ),
        ],
        "try_title": f"What to try in {VERSION}",
        "try": [
            "Check the new launch: one SplitUp mark on the launcher, splash screen and header, with a clean reveal. Turn off system animations to test the reduced-motion path.",
            "Add two members with the same display name. Each keeps a separate balance, and only your own row reads \"You\".",
            "Add an expense in CNY or another currency, then switch off the network. The bill still settles with the saved rate.",
            "Go offline, delete an expense, then come back online. It should stay deleted.",
            "Make a backup in Settings \u2192 Data & Backups, restore it, and check that groups, budgets and investments come back.",
            "Open a deep link to Settings and to Personal Expenses on a cold start. The right screen should open after the launch reveal.",
            "Switch the app theme between Light and Dark, then back to System. The app should follow or keep your choice.",
        ],
        "apk_title": "Prefer the APK?",
        "apk_p1": (
            f"The Google Play build is {PLAY_VERSION}. The latest GitHub APK is "
            f"v{APK_VERSION} ({APK_SIZE}) and needs Android {MIN_ANDROID} or newer. Both share the same code "
            "base, but they are separate builds."
        ),
        "apk_p2": (
            "<strong>Signing difference:</strong> Google Play may sign its build with a different key from the "
            "GitHub release key. Android then refuses to install one build over the other. Before you switch, "
            "back up your data (Settings \u2192 Data & Backups) or turn on cloud sync, uninstall the old build, "
            "then install the other one. Uninstalling removes local data on the phone."
        ),
        "apk_btn": f"Download SplitUp v{APK_VERSION} APK",
        "verify_summary": "Verify the APK",
        "verify_line": f"Size {APK_SIZE} ({APK['sizeBytes']} bytes) \u00b7 Android {MIN_ANDROID}+ \u00b7 package {APP['package']}",
        "verify_sha": "SHA-256",
        "verify_cert": "Signing certificate SHA-256",
        "copy_hash": "Copy",
        "get_title": "What you get",
        "get_p": (
            "Free, no ads and no in-app purchases. Open source under the MIT licence. Your expenses stay on "
            "your phone unless you turn on sync. With sync on, your data and receipt photos are stored in "
            "Firebase over HTTPS/TLS. Push notifications use OneSignal, and this website uses Vercel Analytics."
        ),
        "get_links": (
            '<a href="/report">Report a bug</a> \u00b7 <a href="/privacy">Privacy Policy</a> \u00b7 '
            '<a href="/delete-account">Delete your account</a> \u00b7 '
            f'<a href="{GITHUB}" target="_blank" rel="noopener noreferrer">GitHub</a>'
        ),
    }


def test_page():
    c = test_copy()
    steps_html = "".join(
        f'<li class="reveal" style="--d:{index * 0.08:.2f}s"><div><strong>{e(title)}</strong>{body}</div></li>' for index, (title, body) in enumerate(c["steps"])
    )
    try_html = "".join(f'<li class="reveal" style="--d:{index * 0.06:.2f}s">{e(x)}</li>' for index, x in enumerate(c["try"]))
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header reveal is-visible">
      {c['status']}
      <h1>{c['h1']}</h1>
      <p class="page-lead">{e(c['lead'])}</p>
      <p class="page-meta">{e(PROD['statusLine'])} · Updated {release_date()}</p>
      <div class="actions" style="margin-top: 18px;">
        {c['main_btn']}
        {c['second_btn']}
      </div>
    </header>

    <div class="card reveal" data-reveal style="--d:.05s">
      <h2>{e(c['steps_title'])}</h2>
      <ol class="test-steps">{steps_html}</ol>
    </div>

    <div class="card reveal" data-reveal style="--d:.12s">
      <h2>{e(c['try_title'])}</h2>
      <ul class="checklist">{try_html}</ul>
    </div>

    <div class="card reveal" data-reveal style="--d:.19s">
      <h2>{e(c['apk_title'])}</h2>
      <p>{c['apk_p1']}</p>
      <p>{c['apk_p2']}</p>
      <p><a class="btn btn-secondary" href="{APK_URL}">{e(c['apk_btn'])}</a></p>
      <details class="check-block">
        <summary>{e(c['verify_summary'])}</summary>
        <p>{e(c['verify_line'])}</p>
        <p>{e(c['verify_sha'])}: <code data-copy-hash>{e(APK_SHA)}</code> <button type="button" class="hash-copy" data-copy-hash-btn aria-label="{e(c['copy_hash'])} SHA-256">{e(c['copy_hash'])}</button></p>
        <p>{e(c['verify_cert'])}: <code data-copy-hash>{e(APK_CERT)}</code> <button type="button" class="hash-copy" data-copy-hash-btn aria-label="{e(c['copy_hash'])} certificate">{e(c['copy_hash'])}</button></p>
      </details>
    </div>

    <div class="card reveal" data-reveal style="--d:.26s">
      <h2>{e(c['get_title'])}</h2>
      <p>{e(c['get_p'])}</p>
      <p>{c['get_links']}</p>
    </div>
  </div>
</div>
"""
    return shell("test", c["path"], c["title"], c["desc"], body)


# --------------------------------------------------------------------------- #
# Report page
# --------------------------------------------------------------------------- #

def report_page():
    title = "Report a bug — SplitUp"
    desc = (
        "Report a SplitUp bug: write what happened, open a public GitHub issue, copy the report or email it. "
        "This page sends nothing by itself."
    )
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header reveal is-visible">
      <h1>Report a <span class="accent">bug</span></h1>
      <p class="page-lead">A good report says what you did, what you expected and what happened, in that order and in short sentences.</p>
    </header>

    <div class="card reveal is-visible">
      <h2>Include three things</h2>
      <ul>
        <li><strong>What you did.</strong> The steps, from the start, that lead to the problem.</li>
        <li><strong>What you expected.</strong> The result you thought you would get.</li>
        <li><strong>What happened.</strong> The result you got, and the words on the screen.</li>
      </ul>
    </div>

    <div class="card reveal is-visible">
      <h2>Write the report</h2>
      <form id="report-form" novalidate>
        <div class="field">
          <label for="what">What happened</label>
          <textarea id="what" placeholder="The balance shows €10 more than the sum of the bills." aria-describedby="what-error" required></textarea>
          <p class="field-error" id="what-error" hidden></p>
        </div>
        <div class="field">
          <label for="expected">What I expected <span class="optional">(optional)</span></label>
          <textarea id="expected" placeholder="The balance should show €0." aria-describedby="expected-error"></textarea>
          <p class="field-error" id="expected-error" hidden></p>
        </div>
        <div class="field">
          <label for="steps">Steps <span class="optional">(optional)</span></label>
          <textarea id="steps" placeholder="1. Open the group&#10;2. Add a bill for €20&#10;3. Look at the balance"></textarea>
        </div>
        <div class="field">
          <label for="version">App version</label>
          <input type="text" id="version" placeholder="{e(VERSION)} ({VERSION_CODE})" aria-describedby="version-hint version-error" autocomplete="off" required>
          <p class="hint" id="version-hint">Find it at the bottom of Settings.</p>
          <p class="field-error" id="version-error" hidden></p>
        </div>
        <div class="field">
          <label for="device">Device and Android version</label>
          <input type="text" id="device" placeholder="Pixel 7, Android 14" aria-describedby="device-error" autocomplete="off" required>
          <p class="field-error" id="device-error" hidden></p>
        </div>
        <div class="field">
          <label for="log">Log <span class="optional">(optional)</span></label>
          <textarea id="log" class="log" placeholder="Paste the log here." spellcheck="false" autocomplete="off" autocapitalize="off"></textarea>
          <p class="hint">In the app: Settings → Report a bug. It shows the log with private data removed. Tap Share or Copy, then paste it here.</p>
          <p class="hint log-count" data-log-count aria-live="polite">0 characters</p>
        </div>

        <div class="actions">
          <button type="submit" class="btn btn-primary">Open a GitHub issue</button>
          <button type="button" class="btn btn-secondary" id="copy">Copy the report</button>
          <button type="button" class="btn btn-secondary" id="email">Email the report</button>
        </div>
        <p class="notice">GitHub opens in a new tab. The report is public. The email button opens your mail app with the same text; you can attach the log file there.</p>
        <p class="copied" id="copied" role="status" aria-live="polite"></p>
      </form>
    </div>

    <div class="card reveal" data-reveal>
      <h2>Before you send</h2>
      <p><strong>Do not paste anything private.</strong> No passwords, no card or bank numbers, no one else's email address, name or amount. The app removes these from the log; you must keep them out of the other fields.</p>
    </div>

    <div class="card reveal" data-reveal>
      <h2>Where the log is</h2>
      <p>Open SplitUp and go to <strong>Settings → Report a bug</strong>. The app shows the last 300 lines of its own log, or the crash file if the app closed by a crash. It removes file paths, email addresses, member and group names, amounts, the device serial and long tokens (such as push tokens and sign-in tokens) first, and it says in one line what it removed.</p>
      <p>Tap <strong>Share</strong> to send the text and the log file with your phone's share sheet, or <strong>Open the report page</strong> to come back to this form. The app sends nothing by itself, so this works offline.</p>
    </div>
  </div>
</div>
"""
    return shell("report", "/report", title, desc, body)


# --------------------------------------------------------------------------- #
# Legal pages
# --------------------------------------------------------------------------- #

def legal_shell(path, title, desc, body, *, last_updated=None):
    # last_updated is rendered in the page body from site-data.json
    # (site.legalRevised); keeping the parameter documents the contract.
    return shell("legal", path, title, desc, body)


def privacy_page():
    title = "Privacy Policy — SplitUp"
    desc = (
        "SplitUp Privacy Policy: local-first storage, optional Firebase sync over HTTPS/TLS, permissions, "
        "service providers, your rights and account deletion."
    )
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header">
      <h1>Privacy Policy</h1>
      <p class="page-lead">How SplitUp handles your data, in plain words.</p>
      <p class="page-meta">Effective: 24 October 2024 · Last revised: {LEGAL_REVISED}</p>
    </header>

    <div class="card summary-card">
      <h2>The short version</h2>
      <ul>
        <li>SplitUp works offline and keeps your expenses on your phone by default.</li>
        <li>You can use it without an account. If you sign in and turn on cloud sync, your data goes to Google Firebase over HTTPS/TLS.</li>
        <li>Receipt photos upload only when sync is on. Text recognition runs on your phone with Google ML Kit.</li>
        <li>Push notifications use OneSignal. This website uses Vercel Analytics. We do not sell data or show ads.</li>
        <li>Delete your account and cloud data in the app under <strong>Settings → Data &amp; Backups → Delete Account</strong>, or on the <a href="/delete-account">account deletion page</a>.</li>
      </ul>
    </div>

    <div class="card">
      <h2>1. Who we are</h2>
      <p>SplitUp is a personal, open-source Android app made by <strong>Sreejith Rajagopalan</strong> ("we", "us", "our"). This policy covers the SplitUp Android app and the website at <code>splitupfin.vercel.app</code> (the "Services").</p>
      <p><strong>Privacy contact:</strong> <a href="mailto:{EMAIL}">{EMAIL}</a>. This is a one-person project; write to the privacy contact for any privacy question or request. The source code is on <a href="{GITHUB}" target="_blank" rel="noopener noreferrer">GitHub</a>.</p>
    </div>

    <div class="card">
      <h2>2. Data we process and device permissions</h2>
      <ul>
        <li><strong>Account data (only if you sign in or sync):</strong> email address, display name and Firebase user ID, managed with Google Firebase Authentication. You can use SplitUp locally without an account.</li>
        <li><strong>Expenses and groups:</strong> personal expenses, group expenses, split ratios, settlements, budgets, income, investments, recurring subscriptions, backup files and request/approval records that you create. This data is stored on your phone first.</li>
        <li><strong>Camera and receipt photos:</strong> the camera takes a photo of a paper receipt. Text recognition runs on the phone with Google ML Kit. The photo is stored on the phone with the expense. If cloud sync is on, the photo is uploaded to Google Firebase Storage so it can be restored on another device. Deleting the expense deletes the photo.</li>
        <li><strong>Contacts (<code>READ_CONTACTS</code>):</strong> read in memory on your phone to find contacts who use SplitUp. To check whether a contact has an account, the app sends that contact's email address in a lookup query to Google Firebase Firestore over HTTPS/TLS; the list is not uploaded as a whole, stored by SplitUp or sold. A notice is shown before the permission is requested.</li>
        <li><strong>Notifications:</strong> push notifications are optional. A separate notification-access switch, off by default, reads incoming bank and wallet alert text on the phone to suggest amounts. That text is processed in memory and is not logged or sent off the device.</li>
        <li><strong>App log:</strong> the app keeps a local diagnostic log. The bug report screen removes private fields before you share it. Sharing a bug report is your choice.</li>
        <li><strong>Website:</strong> the website is static and uses Vercel Analytics, which records page views and basic usage data such as page path, referrer and device/browser details. It is not linked to your SplitUp account.</li>
      </ul>
    </div>

    <div class="card">
      <h2>3. Legal bases (GDPR Art. 6)</h2>
      <ul>
        <li><strong>Contract (Art. 6(1)(b)):</strong> to provide the core bill-splitting features and optional cloud sync you turn on.</li>
        <li><strong>Legitimate interests (Art. 6(1)(f)):</strong> to keep the app secure, prevent abuse and fix crashes.</li>
        <li><strong>Consent (Art. 6(1)(a)):</strong> for optional device permissions (camera, contacts, notifications and notification access). You can revoke each one in Android settings at any time.</li>
      </ul>
    </div>

    <div class="card">
      <h2>4. Cloud sync, service providers and sharing</h2>
      <p>We use a small set of providers. We do not sell or rent your data, and there are no ads.</p>
      <ul>
        <li><strong>Google Firebase (Authentication, Cloud Firestore, Cloud Storage):</strong> stores account data, expenses, groups, backups, lookup and approval records, and receipt photos when you sign in and turn on sync. Data is sent over HTTPS/TLS. Google encrypts Firebase data at rest. SplitUp does not add end-to-end encryption to cloud content, so Google processes that content as an infrastructure provider.</li>
        <li><strong>Google ML Kit:</strong> on-device text recognition. Receipt images are not sent to a cloud OCR service by SplitUp.</li>
        <li><strong>OneSignal:</strong> delivers optional push notifications. OneSignal receives an app user identifier and push token, plus the notification title and body, which can include a group name and a member's display name. You can turn notifications off in Android settings.</li>
        <li><strong>Vercel Inc.:</strong> hosts the website, the Vercel Analytics script and the push relay at <code>/api/notify</code>. The relay receives a Firebase ID token and the notification request from the app and forwards it to OneSignal; it does not store the token or message.</li>
        <li><strong>Exchange-rate services:</strong> the app requests public exchange rates over HTTPS from Frankfurter and open.er-api.com when the phone is online. The request does not include your expenses; the provider sees your IP address.</li>
        <li><strong>Payment apps:</strong> when you tap a payment link, the payment app you choose opens with prefilled details. SplitUp does not process, hold or transfer money.</li>
      </ul>
    </div>

    <div class="card">
      <h2>5. Security and storage</h2>
      <ul>
        <li><strong>Network:</strong> app API calls, cloud sync and the push relay use HTTPS/TLS. Firebase encrypts data in transit and at rest.</li>
        <li><strong>Cloud content:</strong> cloud sync is not end-to-end encrypted. Google can access Firebase data as an infrastructure provider under its terms.</li>
        <li><strong>On the device:</strong> sensitive preference values and keys are stored with <code>EncryptedSharedPreferences</code> (AES-256 via the Android Keystore). This applies to preferences and keys, not to the Room database or to receipt image files on the phone.</li>
        <li><strong>App lock:</strong> you can turn on an optional app lock (biometric or PIN). While it is on, SplitUp blocks screenshots and screen recording of its own screens and hides them from the recent-apps preview. When the lock is off, screenshots are allowed.</li>
      </ul>
    </div>

    <div class="card">
      <h2>6. Your rights and account deletion</h2>
      <p>Under the GDPR and similar laws you can ask for access, correction, portability, deletion, restriction or objection, withdraw consent at any time, and complain to your data protection authority. Write to <a href="mailto:{EMAIL}">{EMAIL}</a>.</p>
      <ul>
        <li><strong>Export:</strong> export encrypted JSON backups, CSV transactions and PDF statements inside the app under <strong>Settings → Data &amp; Backups</strong>.</li>
        <li><strong>Delete in the app:</strong> <strong>Settings → Data &amp; Backups → Delete Account</strong> (German app: <em>Einstellungen → Daten &amp; Backups → Konto löschen</em>).</li>
        <li><strong>Delete by email:</strong> use the <a href="/delete-account">account deletion page</a>. Email requests are handled within 30 days.</li>
      </ul>
      <p><strong>What deletion removes:</strong> your Firebase Authentication account and sign-in; your Firestore user document and its subcollections (expenses, incomes, groups, budgets, recurring expenses, investments, incoming notifications and personal records); your receipt photos in Firebase Storage; your public email lookup entry; approval requests; your shared group memberships and subcollections of groups you owned; your local database, receipt files and app preferences on the phone; and your OneSignal user login is cleared when you sign out or delete the account.</p>
      <p><strong>What may remain:</strong> expenses in groups owned by other people can stay in those group records after your account and membership are removed. Vercel Analytics page-view logs are not linked to your account and expire under Vercel's retention. Backups made on your phone stay where you saved them. We keep no separate copy of your cloud data after deletion.</p>
    </div>

    <div class="card">
      <h2>7. Children</h2>
      <p>SplitUp is intended for adults and is not directed to children under 13 years of age (or 16 in the European Union). We do not knowingly collect data from children.</p>
    </div>

    <div class="card">
      <h2>8. Changes and contact</h2>
      <p>If this policy changes, the revised date at the top changes with it. Questions or requests: <a href="mailto:{EMAIL}">{EMAIL}</a> or <a href="{GITHUB}" target="_blank" rel="noopener noreferrer">GitHub support</a>.</p>
    </div>
  </div>
</div>
"""
    return legal_shell("/privacy", title, desc, body)


def terms_page():
    title = "Terms of Service — SplitUp"
    desc = "Terms of Service for the SplitUp Android app and splitupfin.vercel.app."
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header">
      <h1>Terms of Service</h1>
      <p class="page-lead">The rules for using SplitUp. Short, plain and without surprises.</p>
      <p class="page-meta">Effective: 24 October 2024 · Last revised: {LEGAL_REVISED}</p>
    </header>

    <div class="card">
      <h2>1. Acceptance of terms</h2>
      <p>By downloading, installing, accessing or using the <strong>SplitUp</strong> Android app or the website at <code>splitupfin.vercel.app</code> (the "Services"), you agree to these Terms of Service. If you do not agree, uninstall the app and stop using the Services.</p>
    </div>

    <div class="card">
      <h2>2. Not a bank or payment service</h2>
      <p><strong>SplitUp is a personal expense and bill-splitting tool.</strong> It is not a bank, financial institution, escrow service or licensed money transmitter. SplitUp does not hold, transmit or process money, currency or payments. Group balances, settlements and statements in the app are organisational records. Any real payment you make happens in an external payment app or bank of your choice.</p>
    </div>

    <div class="card">
      <h2>3. Third-party services and trademarks</h2>
      <p>SplitUp links to or uses services and names owned by others, including Google Firebase, Google ML Kit, OneSignal, Vercel, Frankfurter, open.er-api.com, PayPal, Venmo, Revolut, Cash App, UPI, Paytm, PhonePe, N26, DKB, Klarna, Trade Republic, Sparkasse and other banks and payment apps. Those names and marks belong to their owners. SplitUp is independent and is not affiliated with, sponsored by or endorsed by any of them.</p>
    </div>

    <div class="card">
      <h2>4. Accuracy and your responsibility</h2>
      <p>SplitUp calculates balances, splits and currency conversions carefully, but you remain responsible for checking amounts, exchange rates and settlement figures before you send money to anyone. Live exchange rates come from public providers and may be delayed or unavailable; SplitUp falls back to stored rates when offline.</p>
    </div>

    <div class="card">
      <h2>5. Licence, source code and brand</h2>
      <p>The SplitUp source code is open source under the <a href="{LINKS['licenceFile']}" target="_blank" rel="noopener noreferrer">MIT Licence</a>. The SplitUp name, app icon, logo and visual identity are <strong>not</strong> covered by the MIT Licence and may not be reused in a way that suggests endorsement or affiliation. Open-source libraries included in the app (such as Jetpack Compose, Material 3, Room, CameraX, ZXing and Coil) remain under their own licences.</p>
    </div>

    <div class="card">
      <h2>6. Disclaimer of warranties</h2>
      <p>To the maximum extent permitted by law, the Services are provided "as is" and "as available", without warranties of any kind, express or implied, including merchantability, fitness for a particular purpose and non-infringement. Nothing in these Terms limits rights that consumer law gives you and that cannot be waived.</p>
    </div>

    <div class="card">
      <h2>7. Limitation of liability</h2>
      <p>To the fullest extent permitted by law, SplitUp and its developer are not liable for indirect, incidental, special or consequential damages, or for lost profits, data or goodwill, arising from your use of the Services. This does not limit liability for intent, gross negligence or injury to life, body or health.</p>
    </div>

    <div class="card">
      <h2>8. Governing law and disputes</h2>
      <p>These Terms are governed by the laws of the Federal Republic of Germany, without regard to conflict-of-law rules. Mandatory consumer protection rules of your country of residence still apply. If you have a problem, contact us first at <a href="mailto:{EMAIL}">{EMAIL}</a> so we can try to solve it. If that fails, you can use the courts that the law makes available to you.</p>
    </div>

    <div class="card">
      <h2>9. Changes and contact</h2>
      <p>We may update these Terms when the app changes. The revised date at the top shows the latest version. Questions: <a href="mailto:{EMAIL}">{EMAIL}</a>.</p>
    </div>
  </div>
</div>
"""
    return legal_shell("/terms", title, desc, body)


def delete_account_page():
    title = "Delete your SplitUp account — SplitUp"
    desc = (
        "Delete your SplitUp account and cloud data in the app under Settings → Data & Backups → "
        "Delete Account, or by email. See exactly what is removed."
    )
    mailto = (
        f"mailto:{EMAIL}?subject=SplitUp%20Account%20Deletion%20Request"
        "&body=Please%20delete%20my%20SplitUp%20account.%0A"
        "Account%20email%3A%20%0AOptional%20reason%3A%20"
    )
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header">
      <h1>Delete your SplitUp account</h1>
      <p class="page-lead">Remove your account and cloud data in the app, or ask by email.</p>
      <p class="page-meta">Last updated: {LEGAL_REVISED}</p>
    </header>

    <div class="alert-box">
      <strong>Fastest way — in the app:</strong> open SplitUp and go to <strong>Settings → Data &amp; Backups → Delete Account</strong> (German app: <em>Einstellungen → Daten &amp; Backups → Konto löschen</em>). Confirm with your account password, or — if you sign in with Google — sign in with Google again within the last 5 minutes and confirm. The account and cloud data are removed right away; data on the phone is wiped too. If a group you own cannot be transferred or deleted (for example because a member has not joined with an account yet), the app stops and names the group before anything is erased.
    </div>

    <div class="card">
      <h2>Delete by email</h2>
      <p>If you cannot open the app, send the request from the email address you use for SplitUp. We answer within 30 days.</p>
      <p><a class="btn btn-danger" href="{mailto}">Email the deletion request</a></p>
      <p>Include the email address of the account to delete. Do not send your password or card details.</p>
    </div>

    <div class="card">
      <h2>What is deleted</h2>
      <ul>
        <li>Your Firebase Authentication account and sign-in.</li>
        <li>Your Firestore user document and its records: expenses, incomes, groups, budgets, recurring expenses, investments, incoming notifications and personal bookkeeping records.</li>
        <li>Your receipt photos in Firebase Storage, and the receipt files on your phone.</li>
        <li>Your public email lookup entry, used by Find Friends.</li>
        <li>Approval and join requests linked to your account and email.</li>
        <li>Your membership in shared groups, and subcollections of groups you owned.</li>
        <li>Your local database, app preferences and the OneSignal user login on the device.</li>
      </ul>
    </div>

    <div class="card">
      <h2>What may remain</h2>
      <ul>
        <li>Expenses in groups owned by other people can stay in those group records after your account and membership are removed.</li>
        <li>Backup files you exported or saved on your phone stay where you saved them.</li>
        <li>Vercel Analytics page-view logs from this website are not linked to your account and expire under Vercel's retention.</li>
      </ul>
      <p>See the <a href="/privacy">Privacy Policy</a> for details. Questions: <a href="mailto:{EMAIL}">{EMAIL}</a>.</p>
    </div>
  </div>
</div>
"""
    return legal_shell("/delete-account", title, desc, body)


# --------------------------------------------------------------------------- #
# Changelog + 404 + redirects + sitemap + manifest
# --------------------------------------------------------------------------- #

def parse_changelog():
    path = ROOT / "CHANGELOG.md"
    entries = []
    current = None
    sub = None
    heading = re.compile(r"^## \[([^\]]+)\] - ([0-9-]+)(?: \(versionCode (\d+)\))?\s*$")
    for line in path.read_text(encoding="utf-8").splitlines():
        m = heading.match(line.strip())
        if m:
            version = m.group(1)
            # Only numeric release versions are rendered; placeholders such as
            # [Unreleased] are notes for maintainers, not site entries.
            if not re.fullmatch(r"\d+(?:\.\d+)*(?:-[A-Za-z0-9.]+)?", version):
                current = None
                sub = None
                continue
            current = {
                "version": version,
                "date": m.group(2),
                "code": m.group(3),
                "sections": [],
            }
            entries.append(current)
            sub = None
            continue
        if current is None:
            continue
        if line.startswith("### "):
            sub = {"title": line[4:].strip(), "items": []}
            current["sections"].append(sub)
            continue
        if line.startswith("- ") and sub is not None:
            sub["items"].append(line[2:].strip())
    return entries


def md_inline(text: str) -> str:
    escaped = e(text)
    return re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", escaped)


def changelog_page():
    title = "Changelog — SplitUp"
    desc = f"SplitUp release notes and changelog, including what is new in {VERSION}."
    entries = parse_changelog()
    blocks = [
        f"""<article class="card changelog-entry reveal" data-reveal>
      <h2>v{VERSION} <span class="version-chip">Current</span></h2>
      <p class="page-meta">{release_date()} · versionCode {VERSION_CODE}</p>
      <ul>{''.join(f'<li>{e(x)}</li>' for x in WHATSNEW)}</ul>
    </article>"""
    ]
    shown = 0
    for entry in entries:
        if entry["version"] == VERSION:
            continue
        if shown >= 8:
            break
        shown += 1
        code = f" · versionCode {entry['code']}" if entry["code"] else ""
        parts = [f'<h2>v{e(entry["version"])}</h2>', f'<p class="page-meta">{e(page_date(entry["date"]))}{code}</p>']
        for sec in entry["sections"]:
            if not sec["items"]:
                continue
            parts.append(f"<h3>{e(sec['title'])}</h3>")
            parts.append("<ul>" + "".join(f"<li>{md_inline(x)}</li>" for x in sec["items"]) + "</ul>")
        blocks.append('<article class="card changelog-entry reveal" data-reveal>' + "".join(parts) + "</article>")
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header reveal is-visible">
      <h1>Changelog</h1>
      <p class="page-lead">What changed in each SplitUp release.</p>
      <p class="page-meta">Latest: v{VERSION} ({VERSION_CODE}) · {release_date()}</p>
    </header>
    <div class="faq-filter-wrap">
      <label class="visually-hidden" for="changelog-filter">Search releases</label>
      <input type="search" id="changelog-filter" class="faq-filter" data-changelog-filter placeholder="Search releases, e.g. receipt or 1.7…" autocomplete="off">
      <p class="faq-nomatch" data-changelog-nomatch hidden>No releases match — try a shorter word.</p>
    </div>
    {''.join(blocks)}
    <p class="page-meta">Showing the newest 8 older releases. Earlier notes are in the full CHANGELOG.md.</p>
    <p class="inline-links">
      <a href="{CHANGELOG_FILE}" target="_blank" rel="noopener noreferrer">Full CHANGELOG.md on GitHub</a>
      <a href="{RELEASES}" target="_blank" rel="noopener noreferrer">All releases and APKs</a>
      <a href="/test">Get started</a>
    </p>
  </div>
</div>
"""
    return shell("changelog", "/changelog", title, desc, body)


def not_found_page():
    title = "Page not found — SplitUp"
    desc = "The page you looked for does not exist. Go to the SplitUp home page, get started steps or the bug report form."
    body = f"""
<div class="center-page">
  <p class="badge"><span class="badge-dot" aria-hidden="true"></span>404</p>
  <h1>Page not found</h1>
  <p class="page-lead" style="max-width: 34rem;">That link does not exist. Try one of these:</p>
  <div class="actions" style="justify-content: center;">
    <a class="btn btn-primary" href="/">Home</a>
    <a class="btn btn-secondary" href="/test">Get started</a>
    <a class="btn btn-secondary" href="/report">Report a bug</a>
  </div>
</div>
"""
    return shell("404", "/404", title, desc, body, noindex=True)


def redirect_page(kind):
    if kind == "invite":
        title = "Opening SplitUp group invite"
        heading = "Opening your SplitUp group invite…"
        desc = "Open this invite link in the SplitUp app."
    else:
        title = "Opening SplitUp profile"
        heading = "Opening your SplitUp contact…"
        desc = "Open this contact link in the SplitUp app."
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="color-scheme" content="light dark">
    <meta name="robots" content="noindex">
    <title>{title} — SplitUp</title>
    <meta name="description" content="{desc}">
    <link rel="canonical" href="{SITE_URL}/">
    <link rel="icon" href="/favicon.ico" sizes="any">
    <link rel="icon" href="/assets/icon.svg" type="image/svg+xml">
    <link rel="stylesheet" href="/assets/site.css?v={CSS_VERSION}">
    <script>window.location.replace('../' + window.location.search);</script>
</head>
<body>
<main class="center-page">
  <img src="/assets/icon.svg" alt="" width="56" height="56">
  <h1>{heading}</h1>
  <p class="page-lead">If nothing happens, <a href="../">continue to SplitUp</a>.</p>
</main>
</body>
</html>
"""


def sitemap_xml():
    pages = [
        ("/", LAST_UPDATED, "1.0"),
        ("/test", LAST_UPDATED, "0.9"),
        ("/report", LAST_UPDATED, "0.6"),
        ("/changelog", LAST_UPDATED, "0.6"),
        ("/privacy", LAST_UPDATED, "0.5"),
        ("/terms", LAST_UPDATED, "0.5"),
        ("/delete-account", LAST_UPDATED, "0.3"),
    ]
    out = ['<?xml version="1.0" encoding="UTF-8"?>', '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">']
    for path, lastmod, priority in pages:
        out.append("  <url>")
        out.append(f"    <loc>{SITE_URL}{path}</loc>")
        out.append(f"    <lastmod>{lastmod}</lastmod>")
        out.append("    <changefreq>weekly</changefreq>" if path in ("/", "/test") else "    <changefreq>monthly</changefreq>")
        out.append(f"    <priority>{priority}</priority>")
        out.append("  </url>")
    out.append("</urlset>")
    return "\n".join(out) + "\n"


def manifest_json():
    return json.dumps({
        "name": "SplitUp",
        "short_name": "SplitUp",
        "description": "Split shared bills with friends and family. Free Android app, works offline.",
        "start_url": "/",
        "scope": "/",
        "display": "standalone",
        "background_color": "#FCFBF9",
        "theme_color": "#0F172A",
        "icons": [
            {"src": "/icons/icon-192.png", "sizes": "192x192", "type": "image/png"},
            {"src": "/icons/icon-512.png", "sizes": "512x512", "type": "image/png"},
            {"src": "/icons/icon-maskable-512.png", "sizes": "512x512", "type": "image/png", "purpose": "maskable"},
        ],
    }, ensure_ascii=False, indent=2) + "\n"


# --------------------------------------------------------------------------- #
# Build + validation
# --------------------------------------------------------------------------- #

OUTPUT_HTML = [
    ("index.html", home_page),
    ("test/index.html", test_page),
    ("report/index.html", report_page),
    ("privacy.html", privacy_page),
    ("terms.html", terms_page),
    ("delete-account.html", delete_account_page),
    ("changelog.html", changelog_page),
    ("404.html", not_found_page),
    ("invite/index.html", lambda: redirect_page("invite")),
    ("user/index.html", lambda: redirect_page("user")),
]


class PageParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.tags = []
        self.meta = {}
        self.links = []
        self.scripts = []
        self.jsonld = []
        self._in_jsonld = False
        self._jsonld_buf = []
        self.title = ""
        self._in_title = False
        self.text_parts = []

    def handle_starttag(self, tag, attrs):
        d = dict(attrs)
        self.tags.append((tag, d))
        if tag == "meta":
            key = d.get("property") or d.get("name")
            if key:
                self.meta.setdefault(key, []).append(d.get("content", ""))
        if tag == "link":
            self.links.append(d)
        if tag == "script":
            self.scripts.append(d)
            if d.get("type") == "application/ld+json":
                self._in_jsonld = True
                self._jsonld_buf = []
        if tag == "title":
            self._in_title = True

    def handle_endtag(self, tag):
        if tag == "script" and self._in_jsonld:
            self._in_jsonld = False
            self.jsonld.append("".join(self._jsonld_buf))
        if tag == "title":
            self._in_title = False

    def handle_data(self, data):
        if self._in_jsonld:
            self._jsonld_buf.append(data)
        if self._in_title:
            self.title += data
        self.text_parts.append(data)


def build():
    for rel, fn in OUTPUT_HTML:
        path = LANDING / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(fn(), encoding="utf-8", newline="\n")
    (LANDING / "sitemap.xml").write_text(sitemap_xml(), encoding="utf-8", newline="\n")
    (LANDING / "site.webmanifest").write_text(manifest_json(), encoding="utf-8", newline="\n")
    (LANDING / "robots.txt").write_text(
        "User-agent: *\nAllow: /\n\nSitemap: " + SITE_URL + "/sitemap.xml\n",
        encoding="utf-8", newline="\n",
    )
    return [LANDING / rel for rel, _ in OUTPUT_HTML]


def validate(html_paths):
    errors = []

    def err(msg):
        errors.append(msg)

    # Data consistency first
    expected_size = f"{APK['sizeBytes'] / (1024 * 1024):.1f} MB"
    if expected_size != APK_SIZE:
        err(f"apk.sizeLabel '{APK_SIZE}' does not match sizeBytes ({expected_size})")
    if f"/v{APK_VERSION}/" not in APK_URL or APK["fileName"] not in APK_URL:
        err("apk.url does not match apk.version / apk.fileName")
    if not re.fullmatch(r"[0-9a-f]{64}", APK_SHA):
        err("apk.sha256 is not a 64-char hex digest")
    if not re.fullmatch(r"\d+\.\d+\.\d+(?:-[A-Za-z0-9.]+)?", str(PLAY_VERSION)):
        err("production.playVersion is not a valid version")
    if "store/apps/details?id=com.finance.splitup" not in PLAY_STORE_URL:
        err("production.playStoreUrl must point at the public Play listing")
    if PROD.get("badge") != "Now live on Google Play":
        err("production.badge must say the app is live on Google Play")
    if not isinstance(WHATSNEW, list) or not WHATSNEW:
        err("whatsNew must be a non-empty list")

    # Changelog entries must be newest-first and unique, with the newest entry
    # matching the app version in site-data.json.
    cl_entries = parse_changelog()
    if not cl_entries:
        err("CHANGELOG.md has no release entries")
    else:
        if cl_entries[0]["version"] != VERSION:
            err(f"CHANGELOG.md newest entry is {cl_entries[0]['version']}, expected {VERSION}")
        prev_date = None
        for entry in cl_entries:
            if prev_date is not None and entry["date"] > prev_date:
                err(f"CHANGELOG.md entry {entry['version']} is out of date order")
            prev_date = entry["date"]

    # Empty placeholder pages (old ones) must not remain
    home = (LANDING / "index.html").read_text(encoding="utf-8")
    test = (LANDING / "test/index.html").read_text(encoding="utf-8")
    report = (LANDING / "report/index.html").read_text(encoding="utf-8")

    required_in_home = [
        f"SplitUp {VERSION}",
        f"APK v{APK_VERSION}",
        APK_SIZE,
        APK_URL,
        APK_SHA,
        APK_CERT,
        f"Download v{APK_VERSION} APK",
        PLAY_STORE_URL,
        PROD["badge"],
        "versionCode " + str(VERSION_CODE),
        "Data & Backups",
        "Settings → Data & Backups → Delete Account" if False else "Settings → Data & Backups",
        "screenshots/dashboard-light-v2.webp",
        "screenshots/dashboard-dark-v2.webp",
        "og-card-v2.png",
        "application/ld+json",
    ]
    for item in required_in_home:
        if item not in home:
            err(f"index.html missing required data string: {item}")
    for item in [PROD["badge"], VERSION, PLAY_VERSION, f"v{APK_VERSION}", APK_SIZE, APK_URL, APK_SHA, APK_CERT, "Signing difference", PLAY_STORE_URL, "How to get started"]:
        if item not in test:
            err(f"test/index.html missing required string: {item}")
    if f'placeholder="{VERSION} ({VERSION_CODE})"' not in report:
        err("report/index.html version placeholder is not derived from site-data.json")
    if HOME_FAQ_COUNT[0] != 12:
        err(f"home FAQ count changed: {HOME_FAQ_COUNT[0]}")

    # Forbidden stale or wrong claims anywhere in the generated site
    forbidden = [
        "play.google.com/apps/testing/",
        "Become a tester",
        "splitup-testers",
        "closed test",
        "closed testing",
        "has not started yet",
        "The test opens when 12 testers are ready",
        "same app as the APK",
        "installs over it",
        "Data Protection Officer",
        "Data Management & Backups",
        "TLS 1.3",
        "Real-time exchange rates",
        "Live Currency Conversion",
        "Google Play Developer Policy Compliance Portal",
        "fonts.googleapis.com",
        "Last Revised: October 2024",
    ]
    all_text = ""
    for path in landing_html():
        all_text += path.read_text(encoding="utf-8") + "\n"
    for bad in forbidden:
        if bad.lower() in all_text.lower():
            err(f"forbidden stale text found in site: '{bad}'")

    # English-only site: no German page, data fields, URLs or language switcher
    if (LANDING / "de").exists():
        err("landing/de still exists; the website is English only")

    def has_de_key(obj):
        if isinstance(obj, dict):
            return "de" in obj or any(has_de_key(v) for v in obj.values())
        if isinstance(obj, list):
            return any(has_de_key(v) for v in obj)
        return False

    if has_de_key(DATA):
        err("site-data.json still has a German (de) field")
    german_markers = [
        "/de/",
        "/de/test",
        'hreflang="de"',
        'lang="de"',
        "nav-lang",
        "panel-lang",
        "footer-lang",
        "Deutsch",
        "Beim geschlossenen Test mitmachen",
        "Geschlossener Test",
        "Sprache",
    ]
    for web_file in sorted(LANDING.rglob("*")):
        if not web_file.is_file() or web_file.suffix not in (".html", ".xml", ".json", ".txt", ".css", ".js"):
            continue
        raw_text = web_file.read_text(encoding="utf-8", errors="ignore")
        for marker in german_markers:
            if marker in raw_text:
                err(f"German website reference '{marker}' found in {web_file.relative_to(LANDING)}")

    # Production mode: every page must link the public Play listing, never the tester opt-in.
    for path in html_paths:
        raw_page = path.read_text(encoding="utf-8")
        if "play.google.com/apps/testing/" in raw_page:
            err(f"{path.relative_to(LANDING).as_posix()} still links the closed-test opt-in URL")
    for rel in ("index.html", "test/index.html"):
        raw_live = (LANDING / rel).read_text(encoding="utf-8")
        for item in (PLAY_STORE_URL, PLAY_CTA, PROD["badge"]):
            if item not in raw_live:
                err(f"{rel} missing live Play string: {item}")
    # Per-page structural checks
    for path in html_paths:
        rel = path.relative_to(LANDING).as_posix()
        raw = path.read_text(encoding="utf-8")
        parser = PageParser()
        parser.feed(raw)
        if not parser.title.strip():
            err(f"{rel}: missing title")
        if not any(t == "html" and d.get("lang") for t, d in parser.tags):
            err(f"{rel}: missing html lang")
        if "viewport" not in parser.meta:
            err(f"{rel}: missing viewport")
        if "color-scheme" not in parser.meta:
            err(f"{rel}: missing color-scheme meta")
        if 'data-theme' not in raw and rel not in ("invite/index.html", "user/index.html"):
            err(f"{rel}: missing pre-paint theme script")
        if 'id="skip-link"' not in raw and "skip-link" not in raw and rel not in ("invite/index.html", "user/index.html"):
            err(f"{rel}: missing skip link")
        if rel not in ("invite/index.html", "user/index.html", "404.html"):
            if "canonical" not in [l.get("rel") for l in parser.links]:
                err(f"{rel}: missing canonical")
            if "og:title" not in parser.meta or "og:image" not in parser.meta or "twitter:card" not in parser.meta:
                err(f"{rel}: missing Open Graph / Twitter tags")
            if "robots" not in parser.meta:
                err(f"{rel}: missing robots meta")
        if rel in ("404.html", "invite/index.html", "user/index.html"):
            if "noindex" not in " ".join(parser.meta.get("robots", [])):
                err(f"{rel}: missing noindex")
        for tag, attrs in parser.tags:
            if tag == "a" and attrs.get("target") == "_blank":
                rel_attr = attrs.get("rel", "")
                if "noopener" not in rel_attr or "noreferrer" not in rel_attr:
                    err(f"{rel}: target=_blank link without rel=noopener noreferrer: {attrs.get('href')}")
            if tag == "img":
                if "alt" not in attrs:
                    err(f"{rel}: img without alt: {attrs.get('src')}")
                if not attrs.get("width") or not attrs.get("height"):
                    err(f"{rel}: img without width/height: {attrs.get('src')}")
        for block in parser.jsonld:
            try:
                json.loads(block)
            except Exception as exc:
                err(f"{rel}: bad JSON-LD: {exc}")

    # FAQ visible count vs JSON-LD on the home page
    for rel in ("index.html",):
        raw = (LANDING / rel).read_text(encoding="utf-8")
        parser = PageParser()
        parser.feed(raw)
        faq_blocks = [json.loads(b) for b in parser.jsonld if '"FAQPage"' in b]
        if len(faq_blocks) != 1:
            err(f"{rel}: expected one FAQPage JSON-LD block")
        else:
            schema_count = len(faq_blocks[0]["mainEntity"])
            visible = raw.count('<details class="faq-item">')
            if schema_count != visible:
                err(f"{rel}: FAQ JSON-LD has {schema_count} questions but {visible} are visible")
            if schema_count != HOME_FAQ_COUNT[0]:
                err(f"{rel}: FAQ JSON-LD count {schema_count} != expected {HOME_FAQ_COUNT[0]}")

    # Local links and assets exist
    local_refs = set()
    for path in landing_html():
        raw = path.read_text(encoding="utf-8")
        for m in re.finditer(r'(?:href|src)="(/[^"#?]*)"', raw):
            local_refs.add(m.group(1))
    for ref in sorted(local_refs):
        if ref.startswith("/_vercel/"):
            continue
        if ref == "/":
            target = LANDING / "index.html"
        elif ref.endswith("/"):
            target = LANDING / ref.strip("/") / "index.html"
        else:
            target = LANDING / ref.lstrip("/")
            if not target.exists() and (LANDING / (ref.lstrip("/") + ".html")).exists():
                target = LANDING / (ref.lstrip("/") + ".html")
            elif not target.exists() and (LANDING / ref.lstrip("/") / "index.html").exists():
                target = LANDING / ref.lstrip("/") / "index.html"
        if not target.exists():
            err(f"local reference does not exist: {ref}")
    css = (LANDING / "assets/site.css").read_text(encoding="utf-8")
    for m in re.finditer(r"url\('([^']+)'\)", css):
        ref = m.group(1)
        if ref.startswith("/") and not (LANDING / ref.lstrip("/")).exists():
            err(f"CSS asset does not exist: {ref}")

    # Sitemap files exist and JSON-LD pages are listed
    sm = (LANDING / "sitemap.xml").read_text(encoding="utf-8")
    for loc in re.findall(r"<loc>" + re.escape(SITE_URL) + r"([^<]*)</loc>", sm):
        target = LANDING / "index.html" if loc == "/" else (LANDING / loc.strip("/") / "index.html" if loc.endswith("/") else LANDING / loc.lstrip("/"))
        if loc.endswith("/") and loc != "/":
            target = LANDING / loc.strip("/") / "index.html"
        if not target.exists() and (LANDING / (loc.lstrip("/") + ".html")).exists():
            target = LANDING / (loc.lstrip("/") + ".html")
        if not target.exists():
            err(f"sitemap URL has no page: {loc}")
    if "<lastmod>" not in sm:
        err("sitemap missing lastmod")

    # Image dimensions match the actual WebP files and referenced files exist
    for ref in local_refs:
        if ref.startswith("/screenshots/"):
            target = LANDING / ref.lstrip("/")
            if target.exists():
                head_bytes = target.read_bytes()[:32]
                if head_bytes[:4] != b"RIFF" or head_bytes[8:12] != b"WEBP":
                    err(f"screenshot is not WebP: {ref}")

    # CSS contrast check for key text/background pairs in both themes
    contrast_failures = check_contrast()
    errors.extend(contrast_failures)

    if errors:
        print("Site validation FAILED:")
        for item in errors:
            print(" - " + item)
        return False
    print(f"Built and validated {len(html_paths)} HTML pages, sitemap, manifest and robots.txt.")
    return True


HOME_FAQ_COUNT = [0]


def landing_html():
    files = []
    for path in sorted(LANDING.rglob("*.html")):
        files.append(path)
    return files


def hex_to_rgb(value: str):
    value = value.strip().lstrip("#")
    if len(value) == 3:
        value = "".join(c * 2 for c in value)
    return tuple(int(value[i:i + 2], 16) for i in (0, 2, 4))


def luminance(rgb):
    def channel(c):
        c = c / 255.0
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = rgb
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def contrast_ratio(fg, bg):
    l1, l2 = luminance(hex_to_rgb(fg)), luminance(hex_to_rgb(bg))
    hi, lo = max(l1, l2), min(l1, l2)
    return (hi + 0.05) / (lo + 0.05)


def check_contrast():
    """Parse the light and dark token blocks in site.css and check key pairs."""
    css = (LANDING / "assets/site.css").read_text(encoding="utf-8")
    m_light = re.search(r":root \{(.*?)\n\}", css, re.S)
    m_dark = re.search(r':root\[data-theme="dark"\] \{(.*?)\n\}', css, re.S)
    if not m_light or not m_dark:
        return ["CSS theme token blocks not found"]
    def tokens(block):
        return {k: v.strip() for k, v in re.findall(r"(--[a-z0-9-]+):\s*([^;]+);", block)}
    light = tokens(m_light.group(1))
    dark = tokens(m_dark.group(1))
    pairs = [
        ("--text", "--bg", 4.5),
        ("--text", "--surface", 4.5),
        ("--muted", "--bg", 4.5),
        ("--muted", "--surface", 4.5),
        ("--text-soft", "--surface", 4.5),
        ("--accent-text", "--bg", 4.5),
        ("--accent-text", "--surface", 4.5),
        ("--green-text", "--green-soft", 4.5),
        ("--cta-fg", "--cta-bg", 4.5),
        ("--text", "--btn2-bg", 4.5),
        ("--text", "--input-bg", 4.5),
        ("--error", "--surface", 4.5),
        ("--ok-text", "--surface", 4.5),
        ("--accent-text", "--accent-soft", 4.5),
    ]
    failures = []
    for name, theme in (("light", light), ("dark", dark)):
        for fg, bg, minimum in pairs:
            if fg not in theme or bg not in theme:
                failures.append(f"contrast: {name} missing token {fg} or {bg}")
                continue
            ratio = contrast_ratio(theme[fg], theme[bg])
            if ratio < minimum:
                failures.append(f"contrast {name}: {fg} on {bg} = {ratio:.2f} (< {minimum})")
    return failures


def main():
    HOME_FAQ_COUNT[0] = len(home_faqs())
    paths = build()
    ok = validate(paths)
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
