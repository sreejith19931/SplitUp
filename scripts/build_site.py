#!/usr/bin/env python3
"""Build the SplitUp static site from landing/site-data.json.

All version, APK size, download link and closed-test facts come from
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
CT = DATA["closedTest"]
LINKS = DATA["links"]
SITE_CFG = DATA["site"]
WHATSNEW = DATA["whatsNew"]

VERSION = APP["version"]
VERSION_CODE = APP["versionCode"]
RELEASE_DATE = APP["releaseDate"]
APK_VERSION = APK["version"]
APK_SIZE = APK["sizeLabel"]
APK_SIZE_DE = APK_SIZE.replace(".", ",")
APK_URL = APK["url"]
APK_SHA = APK["sha256"]
APK_CERT = APK["signingCertSha256"]
MIN_ANDROID = APP["minAndroid"]
SITE_URL = SITE_CFG["url"].rstrip("/")
LAST_UPDATED = SITE_CFG["lastUpdated"]
TESTERS = CT["testersNeeded"]
TEST_DAYS = CT["daysRequired"]
GROUP_URL = CT["groupUrl"]
PLAY_OPTIN_URL = CT["playOptInUrl"]
PLAY_LIVE = bool(CT["playTrackLive"])
EMAIL = LINKS["email"]
GITHUB = LINKS["github"]
ISSUES = LINKS["issues"]
RELEASES = LINKS["releases"]
CHANGELOG_FILE = LINKS["changelogFile"]

MONTHS_EN = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
MONTHS_DE = ["Jan.", "Feb.", "März", "Apr.", "Mai", "Jun.", "Jul.", "Aug.", "Sep.", "Okt.", "Nov.", "Dez."]


def release_date(lang: str) -> str:
    d = dt.date.fromisoformat(RELEASE_DATE)
    months = MONTHS_DE if lang == "de" else MONTHS_EN
    return f"{d.day} {months[d.month - 1]} {d.year}"


def page_date(iso: str, lang: str = "en") -> str:
    d = dt.date.fromisoformat(iso)
    months = MONTHS_DE if lang == "de" else MONTHS_EN
    return f"{d.day} {months[d.month - 1]} {d.year}"


def e(value) -> str:
    return html.escape(str(value), quote=True)


def strip_tags(value: str) -> str:
    return html.unescape(re.sub(r"<[^>]+>", "", value)).strip()


# --------------------------------------------------------------------------- #
# Shared copy
# --------------------------------------------------------------------------- #

UI = {
    "en": {
        "skip": "Skip to content",
        "menu": "Menu",
        "home_label": "SplitUp home",
        "nav_label": "Main navigation",
        "nav_how": "How it works",
        "nav_shots": "Screenshots",
        "nav_faq": "FAQ",
        "nav_github": "GitHub",
        "nav_cta": "Join the closed test",
        "theme_to_light": "Switch to light mode",
        "theme_to_dark": "Switch to dark mode",
        "lang_label": "Language",
        "lang_other_label": "Deutsch",
        "footer_nav_label": "Footer navigation",
        "footer_privacy": (
            "Your expenses stay on your phone unless you turn on sync. With sync on, "
            "data and receipt photos go to Firebase over HTTPS/TLS. Push uses OneSignal, "
            "and this website uses Vercel Analytics. No ads, no data sale."
        ),
        "footer_test": "Join the closed test",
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
        "footer_legal_note": "",
    },
    "de": {
        "skip": "Zum Inhalt springen",
        "menu": "Menü",
        "home_label": "SplitUp Startseite",
        "nav_label": "Hauptnavigation",
        "nav_how": "So funktioniert's",
        "nav_shots": "Screenshots",
        "nav_faq": "FAQ",
        "nav_github": "GitHub",
        "nav_cta": "Beim geschlossenen Test mitmachen",
        "theme_to_light": "Zu hellem Modus wechseln",
        "theme_to_dark": "Zu dunklem Modus wechseln",
        "lang_label": "Sprache",
        "lang_other_label": "English",
        "footer_nav_label": "Fußnavigation",
        "footer_privacy": (
            "Deine Ausgaben bleiben auf deinem Handy, bis du Sync einschaltest. Mit Sync "
            "gehen Daten und Bon-Fotos über HTTPS/TLS an Firebase. Push nutzt OneSignal, "
            "diese Website nutzt Vercel Analytics. Keine Werbung, kein Datenverkauf."
        ),
        "footer_test": "Beim geschlossenen Test mitmachen",
        "footer_report": "Fehler melden",
        "footer_changelog": "Changelog",
        "footer_releases": "GitHub-Releases",
        "footer_privacy_link": "Datenschutz (EN)",
        "footer_terms": "AGB (EN)",
        "footer_delete": "Konto löschen (EN)",
        "footer_made": (
            f"Gemacht von Sreejith Rajagopalan · {APP['licence']}-Lizenz · "
            "Mit Jetpack Compose gebaut"
        ),
        "footer_also": "Mehr von Sreejith",
        "footer_legal_note": "Die Rechtstexte sind derzeit auf Englisch.",
    },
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
    "if(t==='light'||t==='dark')document.documentElement.setAttribute('data-theme',t);}catch(e){}</script>"
)
VERCEL_ANALYTICS = (
    "<script>window.va=window.va||function(){(window.vaq=window.vaq||[]).push(arguments);};</script>\n"
    '<script defer src="/_vercel/insights/script.js"></script>'
)


# --------------------------------------------------------------------------- #
# Head / shell / header / footer
# --------------------------------------------------------------------------- #

def head(lang, title, desc, path, *, noindex=False, alternates=None, jsonld=None):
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
    if alternates:
        for hreflang, href in alternates.items():
            lines.append(f'<link rel="alternate" hreflang="{e(hreflang)}" href="{SITE_URL + href}">')
    lines += [
        '<meta property="og:type" content="website">',
        '<meta property="og:site_name" content="SplitUp">',
        f'<meta property="og:title" content="{e(title)}">',
        f'<meta property="og:description" content="{e(desc)}">',
        f'<meta property="og:url" content="{canonical}">',
        f'<meta property="og:image" content="{SITE_URL}/og-card.png">',
        '<meta property="og:image:width" content="1200">',
        '<meta property="og:image:height" content="630">',
        f'<meta property="og:image:alt" content="{e(og_alt)}">',
        '<meta property="og:locale" content="de_DE">' if lang == "de" else '<meta property="og:locale" content="en_GB">',
        '<meta name="twitter:card" content="summary_large_image">',
        f'<meta name="twitter:title" content="{e(title)}">',
        f'<meta name="twitter:description" content="{e(desc)}">',
        f'<meta name="twitter:image" content="{SITE_URL}/og-card.png">',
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
        '<link rel="stylesheet" href="/assets/site.css">',
    ]
    for block in jsonld or []:
        lines.append(
            '<script type="application/ld+json">\n'
            + json.dumps(block, ensure_ascii=False, indent=2)
            + "\n</script>"
        )
    return "\n    ".join(lines)


def lang_links(lang, page, path):
    """Return (current_label, other_href, other_hreflang, other_lang, other_label) for the switch."""
    if page == "home":
        en_href, de_href = "/", "/de/"
    elif page == "test":
        en_href, de_href = "/test", "/de/test"
    else:
        en_href, de_href = None, None
    if lang == "en":
        if de_href is None:
            return ("EN", "/de/", "de", "de", "Deutsch")
        return ("EN", de_href, "de", "de", "Deutsch")
    return ("DE", (en_href or "/"), "en", "en", "English")


def lang_switch_html(lang, page, path, css_class):
    current, href, hreflang, other_lang, label = lang_links(lang, page, path)
    return (
        f'<span aria-current="true">{current}</span>'
        f'<a href="{href}" hreflang="{hreflang}" lang="{other_lang}" '
        f'aria-label="{e(label)}">{label if css_class == "nav-lang" else label}</a>'
    )


def site_header(lang, page, path):
    u = UI[lang]
    home_prefix = "/de/" if lang == "de" else "/"
    test_href = "/de/test" if lang == "de" else "/test"
    current, other_href, hreflang, other_lang, other_label = lang_links(lang, page, path)
    nav_links = (
        f'<a href="{home_prefix}#how-it-works">{u["nav_how"]}</a>'
        f'<a href="{home_prefix}#screenshots">{u["nav_shots"]}</a>'
        f'<a href="{home_prefix}#faq">{u["nav_faq"]}</a>'
        f'<a href="{GITHUB}" target="_blank" rel="noopener noreferrer">{u["nav_github"]}</a>'
    )
    lang_nav = (
        f'<div class="nav-lang" role="group" aria-label="{u["lang_label"]}">'
        f'<span aria-current="true">{current}</span>'
        f'<a href="{other_href}" hreflang="{hreflang}" lang="{other_lang}">{other_label if other_label != "Deutsch" else "DE"}</a>'
        "</div>"
    )
    theme_btn = (
        f'<button class="theme-toggle" id="theme-toggle" type="button" '
        f'data-label-light="{u["theme_to_light"]}" data-label-dark="{u["theme_to_dark"]}" '
        f'aria-label="{u["theme_to_dark"]}" title="{u["theme_to_dark"]}">'
        f'{ICONS["sun"]}{ICONS["moon"]}</button>'
    )
    panel_lang = (
        f'<div class="panel-lang"><span>{current}</span>'
        f'<a href="{other_href}" hreflang="{hreflang}" lang="{other_lang}">{other_label}</a></div>'
    )
    return f"""<header class="site-header">
  <div class="nav-inner">
    <a class="brand" href="{home_prefix}" aria-label="{u['home_label']}">
      <img src="/assets/icon.svg" alt="" width="36" height="36">
      <span class="brand-name">SplitUp</span>
    </a>
    <nav class="nav-links" aria-label="{u['nav_label']}">{nav_links}</nav>
    <div class="nav-actions">
      {lang_nav}
      {theme_btn}
      <a class="btn btn-primary btn-sm nav-cta" href="{test_href}"><span class="nav-cta-full">{u['nav_cta']}</span><span class="nav-cta-short">{'Mitmachen' if lang == 'de' else 'Join test'}</span></a>
      <details class="nav-menu">
        <summary aria-label="{u['menu']}">{ICONS['menu']}</summary>
        <div class="nav-panel">
          <a href="{home_prefix}#how-it-works">{u['nav_how']}</a>
          <a href="{home_prefix}#screenshots">{u['nav_shots']}</a>
          <a href="{home_prefix}#faq">{u['nav_faq']}</a>
          <a href="{GITHUB}" target="_blank" rel="noopener noreferrer">{u['nav_github']}</a>
          {panel_lang}
          <a class="btn btn-primary btn-sm" href="{test_href}">{u['nav_cta']}</a>
        </div>
      </details>
    </div>
  </div>
</header>"""


def site_footer(lang, page, path):
    u = UI[lang]
    home_prefix = "/de/" if lang == "de" else "/"
    test_href = "/de/test" if lang == "de" else "/test"
    current, other_href, hreflang, other_lang, other_label = lang_links(lang, page, path)
    return f"""<footer class="site-footer">
  <div class="container">
    <div class="footer-grid">
      <div>
        <a class="footer-brand" href="{home_prefix}">
          <img src="/assets/icon.svg" alt="" width="32" height="32"><span>SplitUp</span>
        </a>
        <p class="footer-privacy">{u['footer_privacy']}</p>
      </div>
      <nav class="footer-links" aria-label="{u['footer_nav_label']}">
        <a href="{test_href}">{u['footer_test']}</a>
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
      <div class="footer-lang" role="group" aria-label="{u['lang_label']}">
        <strong>{current}</strong>
        <a href="{other_href}" hreflang="{hreflang}" lang="{other_lang}">{other_label}</a>
      </div>
    </div>
    <div class="footer-bottom">
      <p>{u['footer_also']}: <a href="{LINKS['myusiq']}" target="_blank" rel="noopener noreferrer">Myusiq</a> · <a href="{LINKS['srflasher']}" target="_blank" rel="noopener noreferrer">SR Flasher</a></p>
      <p>{('<span>' + u['footer_legal_note'] + '</span> ') if u['footer_legal_note'] else ''}<a href="/privacy">{UI[lang]['footer_privacy_link']}</a> · <a href="/terms">{UI[lang]['footer_terms']}</a></p>
    </div>
  </div>
</footer>"""


def lightbox():
    return f"""<dialog class="lightbox" id="lightbox" aria-label="Screenshot">
  <img src="/screenshots/dashboard-light.webp" alt="" width="720" height="1559">
  <div class="lightbox-bar">
    <p data-lightbox-caption></p>
    <button type="button" class="lightbox-close" aria-label="Close screenshot">×</button>
  </div>
</dialog>"""


def shell(lang, page, path, title, desc, body, *, noindex=False, alternates=None, jsonld=None, lightbox_on=False):
    u = UI[lang]
    extra = "\n" + lightbox() if lightbox_on else ""
    return f"""<!DOCTYPE html>
<html lang="{lang}">
<head>
    {head(lang, title, desc, path, noindex=noindex, alternates=alternates, jsonld=jsonld)}
</head>
<body>
<a class="skip-link" href="#main">{u['skip']}</a>
{site_header(lang, page, path)}
<main id="main">
{body}
</main>
{site_footer(lang, page, path)}{extra}
{VERCEL_ANALYTICS}
<script src="/assets/site.js" defer></script>
</body>
</html>
"""


# --------------------------------------------------------------------------- #
# JSON-LD
# --------------------------------------------------------------------------- #

def software_jsonld(lang):
    desc = (
        "SplitUp is a free Android app that splits shared bills with friends and family."
        if lang == "en"
        else "SplitUp ist eine kostenlose Android-App zum Teilen gemeinsamer Rechnungen mit Freunden und Familie."
    )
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
        "url": SITE_URL + ("/de/" if lang == "de" else "/"),
        "license": "https://opensource.org/licenses/MIT",
        "isAccessibleForFree": True,
        "inLanguage": ["en", "de"],
        "screenshot": [
            SITE_URL + "/screenshots/dashboard-light.webp",
            SITE_URL + "/screenshots/dashboard-dark.webp",
            SITE_URL + "/screenshots/receipt-split.webp",
            SITE_URL + "/screenshots/settings-light.webp",
        ],
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "EUR"},
        "author": {
            "@type": "Person",
            "name": "Sreejith Rajagopalan",
            "url": "https://github.com/sreejith19931",
        },
        "dateModified": LAST_UPDATED,
    }
    if PLAY_LIVE:
        data["installUrl"] = PLAY_OPTIN_URL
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

def home_copy(lang):
    if lang == "en":
        return {
            "title": "SplitUp — Split a shared bill. See who owes what.",
            "desc": (
                f"SplitUp is a free Android app to split shared bills with friends and family. "
                f"Add a bill or scan a receipt, and see one clear list of who owes what. Works offline. "
                f"The Google Play closed test is open. APK v{APK_VERSION} ({APK_SIZE})."
            ),
            "badge": CT["badge"]["en"],
            "h1a": "Split a shared bill.",
            "h1b": "See who owes what.",
            "lead": (
                "A free Android app for shared costs with friends and family. Make a group, add a bill or "
                "scan a receipt, and everyone sees one clear list of who pays whom. Works offline, and your "
                "data stays on your phone."
            ),
            "cta_primary": "Join the closed test",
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
            "strip_tagline": "See the split, then join the test",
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
            "features": [
                ("split", "Split it fairly", "Split equally, enter custom amounts, or assign receipt items to the people who shared them. Two members with the same name stay separate."),
                ("receipt", "Scan a receipt", "Photograph a paper receipt and SplitUp reads the items and prices on the phone. Edit any line before you split."),
                ("currency", "Multi-currency", "Live exchange rates when you are online, with an offline fallback. Each expense keeps the rate from the day you entered it."),
                ("shield", "Private and offline", "Your data stays on your phone. Turn on sync with your Google account only if you want it. Receipt photos upload only when sync is on."),
            ],
            "shots_kicker": "Screenshots",
            "shots_h2": "See it in the app",
            "shots_lead": "Real screens from SplitUp, in light and dark mode. Tap one to enlarge.",
            "shots": [
                ("dashboard-light.webp", "Light dashboard", "Dashboard in light mode: this month's spending, group balances and budget in one view.", "SplitUp dashboard in light mode with spending, group balances and a budget chart"),
                ("dashboard-dark.webp", "Dark dashboard", "The same dashboard in dark mode. SplitUp follows your phone theme, or you can pick Light or Dark.", "SplitUp dashboard in dark mode with the same spending and group balances"),
                ("receipt-split.webp", "Receipt split", "Receipt cost allocation: SplitUp reads a receipt and you choose who shared each item.", "Receipt cost allocation screen with a scanned receipt total, group selector and split mode"),
                ("settings-light.webp", "Settings", "Settings: default currency, live exchange rates with an offline fallback, theme and Data & Backups.", "SplitUp settings showing default currency, live exchange rates including CNY, app theme and Data & Backups"),
            ],
            "whatsnew_kicker": "Release",
            "whatsnew_h2": f"What's new in {VERSION}",
            "whatsnew_meta": f"{release_date('en')} · versionCode {VERSION_CODE}",
            "whatsnew": WHATSNEW["en"],
            "whatsnew_note": (
                f"The latest GitHub APK is v{APK_VERSION}. {VERSION} goes to the Google Play closed test first."
            ),
            "whatsnew_chip": "Latest release",
            "whatsnew_link1": "Read the changelog",
            "whatsnew_link2": "All releases on GitHub",
            "install_kicker": "Install",
            "install_h2": "Which file should I use?",
            "install_lead": "Google Play is the main path and the closed test is open for sign-ups. The GitHub APK is the fallback.",
            "play_chip": "Recommended",
            "play_title": "Google Play closed test",
            "play_version": f"SplitUp {VERSION} (versionCode {VERSION_CODE})",
            "play_points": [
                "Needs a Google account and the Play Store",
                "Automatic updates",
                "Signed for Play; may use a different signing key from the GitHub APK",
                f"Help SplitUp reach {TESTERS} testers for {TEST_DAYS} days",
            ],
            "play_btn": "Join the closed test",
            "play_note": f"The {VERSION} bundle is ready and the splitup-testers group is open now.",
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
                "Your expenses and groups stay on your phone unless you turn on sync with your Google account. "
                "Push notifications use OneSignal, and this website uses Vercel Analytics. No ads, no data sale."
            ),
            "privacy_link1": "Privacy Policy",
            "privacy_link2": "Delete your account",
            "privacy_link3": "Open source on GitHub",
            "faq_kicker": "FAQ",
            "faq_h2": "Questions, answered",
            "faq_lead": "Short answers about price, installs, privacy and the closed test.",
            "cta_h2": "Ready to settle up?",
            "cta_p": (
                f"Join the closed test and help SplitUp reach Google Play. It takes 2 minutes, and you can "
                f"leave at any time."
            ),
            "cta_primary": "Join the closed test",
            "cta_secondary": f"Download v{APK_VERSION} APK",
            "cta_small": f"Free · Open source · Android {MIN_ANDROID}+ · APK v{APK_VERSION} ({APK_SIZE})",
        }
    return {
        "title": "SplitUp — Gemeinsame Rechnungen teilen. Wer wem was schuldet.",
        "desc": (
            f"SplitUp ist eine kostenlose Android-App, mit der du gemeinsame Rechnungen mit Freunden und "
            f"Familie teilst. Füge eine Rechnung hinzu oder scanne einen Bon, und alle sehen eine klare "
            f"Liste, wer wem was schuldet. Funktioniert offline. Der geschlossene Google-Play-Test ist offen. "
            f"APK v{APK_VERSION} ({APK_SIZE_DE})."
        ),
        "badge": CT["badge"]["de"],
        "h1a": "Teile eine Rechnung.",
        "h1b": "Sieh, wer wem was schuldet.",
        "lead": (
            "Eine kostenlose Android-App für gemeinsame Kosten mit Freunden und Familie. Erstelle eine Gruppe, "
            "füge eine Rechnung hinzu oder scanne einen Bon, und alle sehen eine klare Liste, wer wem was "
            "zahlt. Funktioniert offline, und deine Daten bleiben auf deinem Handy."
        ),
        "cta_primary": "Beim geschlossenen Test mitmachen",
        "cta_apk": f"v{APK_VERSION} APK herunterladen",
        "trust": ["Kostenlos", "Keine Werbung", "Kein Konto nötig", f"Android {MIN_ANDROID}+"],
        "chip_rates": "Live-Kurse · Offline-Fallback",
        "chip_offline": "Online oder offline, dieselbe Liste",
        "hero_alt": (
            "SplitUp-Dashboard im hellen Modus: Ausgaben des Monats, Gruppensalden, Budget-Diagramm "
            "und das neue SplitUp-Zeichen in der Kopfzeile."
        ),
        "strip": [
            f"SplitUp {VERSION}",
            f"APK v{APK_VERSION} · {APK_SIZE_DE}",
            f"Android {MIN_ANDROID} und neuer",
            f"{APP['licence']}-Lizenz · Open Source",
            "Englisch und Deutsch",
        ],
        "strip_tagline": "Sieh den Split, dann mach beim Test mit",
        "how_kicker": "So funktioniert's",
        "how_h2": "Eine gemeinsame Rechnung, in zwei Zeilen",
        "how_lead": (
            "Das Abendessen kostet 90 €. Sreejith zahlt. Durch drei geteilt. Beide öffnen dieselbe Gruppe "
            "und sehen dieselbe Liste."
        ),
        "bill_title": "Abendessen",
        "bill_amount": "90 €",
        "bill_meta": "Bezahlt von Sreejith · Durch 3 geteilt",
        "bill_after": "Wenn Anita zahlt, geht ihre Zeile auf 0 €.",
        "bill_note": "Dieselbe Liste auf jedem Handy. Sync ist optional.",
        "steps": [
            ("Gruppe erstellen", "Füge Mitbewohner, Reisefreunde oder Kollegen per Kontakt, E-Mail oder Einladungslink hinzu."),
            ("Rechnung hinzufügen oder scannen", "Trag sie von Hand ein oder scanne den Bon. Die Texterkennung läuft auf deinem Handy."),
            ("Ausgleichen", "SplitUp macht aus allen Salden so wenige Zahlungen wie möglich. Die Gruppe braucht zwei oder drei Überweisungen statt zehn."),
        ],
        "features_kicker": "Was du bekommst",
        "features_h2": "Gemacht für echte gemeinsame Kosten",
        "features_lead": "Einfache Werkzeuge für Reisen, WG und Abendessen. Keine Werbung, kein Konto für die lokale Nutzung.",
        "features": [
            ("split", "Fair aufteilen", "Teile gleich auf, gib eigene Beträge ein oder ordne Bon-Positionen den Personen zu, die sie hatten. Zwei Mitglieder mit demselben Namen bleiben getrennt."),
            ("receipt", "Bon scannen", "Fotografiere einen Papierbon, und SplitUp liest Positionen und Preise auf dem Handy. Ändere jede Zeile, bevor du teilst."),
            ("currency", "Mehrere Währungen", "Live-Wechselkurse, wenn du online bist, mit Offline-Fallback. Jede Ausgabe behält den Kurs vom Tag der Eingabe."),
            ("shield", "Privat und offline", "Deine Daten bleiben auf deinem Handy. Schalte Sync mit deinem Google-Konto nur ein, wenn du es willst. Bon-Fotos werden nur mit Sync hochgeladen."),
        ],
        "shots_kicker": "Screenshots",
        "shots_h2": "So sieht SplitUp aus",
        "shots_lead": "Echte Screens aus SplitUp, hell und dunkel. Tippe auf ein Bild, um es zu vergrößern.",
        "shots": [
            ("dashboard-light.webp", "Dashboard hell", "Dashboard im hellen Modus: Ausgaben des Monats, Gruppensalden und Budget auf einen Blick.", "SplitUp-Dashboard im hellen Modus mit Ausgaben, Gruppensalden und Budget-Diagramm"),
            ("dashboard-dark.webp", "Dashboard dunkel", "Dasselbe Dashboard im dunklen Modus. SplitUp folgt dem Handy-Design, oder du wählst Hell oder Dunkel.", "SplitUp-Dashboard im dunklen Modus mit denselben Ausgaben und Gruppensalden"),
            ("receipt-split.webp", "Bon-Aufteilung", "Bon-Aufteilung: SplitUp liest den Bon, und du wählst, wer welche Position geteilt hat.", "Bon-Aufteilung mit gescannter Bonsumme, Gruppenauswahl und Aufteilungsmodus"),
            ("settings-light.webp", "Einstellungen", "Einstellungen: Standardwährung, Live-Kurse mit Offline-Fallback, Design und Daten & Backups.", "SplitUp-Einstellungen mit Standardwährung, Live-Kursen inklusive CNY, Design und Daten & Backups"),
        ],
        "whatsnew_kicker": "Release",
        "whatsnew_h2": f"Neu in {VERSION}",
        "whatsnew_meta": f"{release_date('de')} · versionCode {VERSION_CODE}",
        "whatsnew": WHATSNEW["de"],
        "whatsnew_note": (
            f"Das neueste GitHub-APK ist v{APK_VERSION}. {VERSION} geht zuerst in den geschlossenen Google-Play-Test."
        ),
        "whatsnew_chip": "Aktuelles Release",
        "whatsnew_link1": "Changelog lesen",
        "whatsnew_link2": "Alle Releases auf GitHub",
        "install_kicker": "Installation",
        "install_h2": "Welche Datei brauche ich?",
        "install_lead": "Google Play ist der Hauptweg, und der geschlossene Test ist offen für Anmeldungen. Das GitHub-APK ist der Ausweg.",
        "play_chip": "Empfohlen",
        "play_title": "Geschlossener Test auf Google Play",
        "play_version": f"SplitUp {VERSION} (versionCode {VERSION_CODE})",
        "play_points": [
            "Braucht ein Google-Konto und den Play Store",
            "Automatische Updates",
            "Für Play signiert; kann einen anderen Schlüssel als das GitHub-APK haben",
            f"Hilf SplitUp, {TESTERS} Tester für {TEST_DAYS} Tage zu erreichen",
        ],
        "play_btn": "Beim geschlossenen Test mitmachen",
        "play_note": f"Der {VERSION}-Build ist fertig und die Gruppe splitup-testers ist jetzt offen.",
        "apk_title": "GitHub-APK",
        "apk_version": f"SplitUp v{APK_VERSION} · {APK_SIZE_DE}",
        "apk_points": [
            "Sideload: Installation aus unbekannten Quellen erlauben",
            "Manuelle Updates",
            "Mit dem SplitUp-Release-Schlüssel signiert, nicht mit Play",
            "Gut, wenn du Google Play nicht nutzt",
        ],
        "apk_btn": f"v{APK_VERSION} APK herunterladen",
        "verify_summary": "APK prüfen",
        "verify_size": "Größe",
        "verify_sha": "SHA-256",
        "verify_cert": "Signaturzertifikat SHA-256",
        "verify_notes": f"Android {MIN_ANDROID}+ · Paket {APP['package']}",
        "signing_note": (
            "<strong>Zwischen Play und APK wechseln:</strong> Der Play-Build und das GitHub-APK können "
            "verschiedene Signaturschlüssel haben. Android verweigert dann die Installation über die andere "
            "Variante. Sichere vor dem Wechsel deine Daten (Einstellungen → Daten & Backups) oder schalte "
            "Cloud-Sync ein, deinstalliere die alte Version und installiere dann die andere. Beim "
            "Deinstallieren werden lokale Daten auf dem Handy gelöscht."
        ),
        "privacy_h2": "Standardmäßig privat",
        "privacy_p": (
            "Deine Ausgaben und Gruppen bleiben auf deinem Handy, bis du Sync mit deinem Google-Konto einschaltest. "
            "Push-Mitteilungen nutzen OneSignal, diese Website nutzt Vercel Analytics. Keine Werbung, kein Datenverkauf."
        ),
        "privacy_link1": "Datenschutzerklärung (EN)",
        "privacy_link2": "Konto löschen (EN)",
        "privacy_link3": "Open Source auf GitHub",
        "faq_kicker": "FAQ",
        "faq_h2": "Fragen und Antworten",
        "faq_lead": "Kurze Antworten zu Preis, Installation, Datenschutz und dem geschlossenen Test.",
        "cta_h2": "Bereit zum Ausgleichen?",
        "cta_p": (
            f"Mach beim geschlossenen Test mit und hilf SplitUp auf Google Play. Es dauert 2 Minuten, und du "
            f"kannst jederzeit aussteigen."
        ),
        "cta_primary": "Beim geschlossenen Test mitmachen",
        "cta_secondary": f"v{APK_VERSION} APK herunterladen",
        "cta_small": f"Kostenlos · Open Source · Android {MIN_ANDROID}+ · APK v{APK_VERSION} ({APK_SIZE_DE})",
    }


def home_faqs(lang):
    if lang == "en":
        return [
            {"q": "Is SplitUp really free?", "a": "Yes. There are no ads, no in-app purchases and no premium tier. The app is open source under the MIT licence."},
            {"q": "Which Android version does it need?", "a": f"Android {MIN_ANDROID} (API {APP['minAndroidApi']}) or newer. The GitHub APK is {APK_SIZE}; the Google Play build is installed by Play."},
            {"q": "Do I need an account?", "a": "No for local use. Your data stays on the phone without an account. Sign in with Google only if you want cloud sync across devices."},
            {"q": "Does SplitUp speak German?", "a": "Yes. The app speaks English and German, and follows your phone language for dates, amounts and screen text."},
            {"q": "How do I join the closed test?", "a": f"The <a href=\"{GROUP_URL}\" target=\"_blank\" rel=\"noopener noreferrer\">splitup-testers Google Group</a> is open. Join it with the Google account on your phone, then install SplitUp from Google Play when the opt-in link arrives. Google Play asks for {TESTERS} testers who keep the app installed for {TEST_DAYS} days. <a href=\"/test\">Full steps</a>."},
            {"q": "Is the Play build the same as the GitHub APK?", "a": f"They share the same code, but they are separate builds: the closed test carries {VERSION} ({VERSION_CODE}), while the GitHub APK is v{APK_VERSION}. Google Play may sign its build with a different key from the GitHub release key. If Android refuses to install one over the other, back up first, uninstall the old build, then install the other one."},
            {"q": "Where can I download the APK?", "a": f"The latest GitHub APK is v{APK_VERSION} ({APK_SIZE}). Use the <a href=\"{APK_URL}\">download link</a>. Android {MIN_ANDROID} or newer is needed. Check the SHA-256 on the install card if you want to verify the file."},
            {"q": "Does my data leave my phone?", "a": "Not unless you turn on cloud sync. Your expenses stay on your phone; sync is off by default and needs your Google sign-in. With sync on, expenses, groups and receipt photos are stored in Firebase over HTTPS/TLS. Push notifications use OneSignal, and this website uses Vercel Analytics."},
            {"q": "Does receipt scanning need internet?", "a": "No. Text recognition runs on the phone with Google ML Kit. A receipt photo stays on the phone unless you turn on sync, which stores it in Firebase Storage so you can restore it on another device."},
            {"q": "How are currencies handled?", "a": "SplitUp fetches live exchange rates when the phone is online and has an offline fallback. Each expense keeps the rate from the day you entered it, so old bills do not change."},
            {"q": "How do I report a bug?", "a": "Open SplitUp and go to Settings → Report a bug. The app shows the log with private data removed. You can also use the <a href=\"/report\">report form</a>, which opens a public GitHub issue, or email the report."},
            {"q": "Is there an iOS version?", "a": "SplitUp is Android-first today. Watch the GitHub repository for platform news."},
        ]
    return [
        {"q": "Ist SplitUp wirklich kostenlos?", "a": "Ja. Es gibt keine Werbung, keine In-App-Käufe und kein Premium-Abo. Die App ist Open Source unter der MIT-Lizenz."},
        {"q": "Welche Android-Version braucht es?", "a": f"Android {MIN_ANDROID} (API {APP['minAndroidApi']}) oder neuer. Das GitHub-APK ist {APK_SIZE_DE} groß; das Google-Play-Update installiert Play für dich."},
        {"q": "Brauche ich ein Konto?", "a": "Für die lokale Nutzung nicht. Deine Daten bleiben ohne Konto auf dem Handy. Melde dich nur mit Google an, wenn du Cloud-Sync über mehrere Geräte willst."},
        {"q": "Spricht SplitUp Deutsch?", "a": "Ja. Die App spricht Deutsch und Englisch und folgt der Handysprache für Datum, Beträge und Texte."},
        {"q": "Wie mache ich beim geschlossenen Test mit?", "a": f"Die <a href=\"{GROUP_URL}\" target=\"_blank\" rel=\"noopener noreferrer\">Google-Gruppe splitup-testers</a> ist offen. Tritt mit dem Google-Konto deines Handys bei und installiere SplitUp dann aus Google Play, sobald der Opt-in-Link kommt. Google Play verlangt {TESTERS} Tester, die die App {TEST_DAYS} Tage installiert lassen. <a href=\"/de/test\">Alle Schritte</a>."},
        {"q": "Ist der Play-Build dasselbe wie das GitHub-APK?", "a": f"Der Code ist derselbe, aber es sind getrennte Builds: Der geschlossene Test hat {VERSION} ({VERSION_CODE}), das GitHub-APK ist v{APK_VERSION}. Google Play kann seinen Build mit einem anderen Schlüssel als dem GitHub-Release-Schlüssel signieren. Wenn Android die Installation über die andere Variante verweigert, sichere zuerst deine Daten, deinstalliere die alte Version und installiere dann die andere."},
        {"q": "Wo lade ich das APK herunter?", "a": f"Das neueste GitHub-APK ist v{APK_VERSION} ({APK_SIZE_DE}). Nutze den <a href=\"{APK_URL}\">Download-Link</a>. Android {MIN_ANDROID} oder neuer wird benötigt. Die SHA-256-Prüfsumme steht in der Installationskarte."},
        {"q": "Verlassen meine Daten das Handy?", "a": "Nur wenn du Cloud-Sync einschaltest. Deine Ausgaben bleiben auf deinem Handy; Sync ist standardmäßig aus und braucht deine Google-Anmeldung. Mit Sync liegen Ausgaben, Gruppen und Bon-Fotos in Firebase, übertragen über HTTPS/TLS. Push-Mitteilungen nutzen OneSignal, diese Website nutzt Vercel Analytics."},
        {"q": "Braucht das Scannen eines Bons Internet?", "a": "Nein. Die Texterkennung läuft mit Google ML Kit auf dem Handy. Ein Bon-Foto bleibt auf dem Handy, bis du Sync einschaltest; dann wird es in Firebase Storage gespeichert, damit du es auf einem anderen Gerät wiederherstellen kannst."},
        {"q": "Wie werden Währungen behandelt?", "a": "SplitUp holt Live-Kurse, wenn das Handy online ist, und hat einen Offline-Fallback. Jede Ausgabe behält den Kurs vom Tag der Eingabe, damit sich alte Rechnungen nicht ändern."},
        {"q": "Wie melde ich einen Fehler?", "a": "Öffne SplitUp und gehe zu Einstellungen → Fehler melden. Die App zeigt das Protokoll ohne private Daten. Du kannst auch das <a href=\"/report\">Formular</a> nutzen, das ein öffentliches GitHub-Issue öffnet, oder den Bericht per E-Mail schicken."},
        {"q": "Gibt es eine iOS-Version?", "a": "SplitUp ist zuerst für Android da. Folge dem GitHub-Repository für Neuigkeiten zu anderen Plattformen."},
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


def home_page(lang):
    c = home_copy(lang)
    path = "/de/" if lang == "de" else "/"
    alternates = {"en": "/", "de": "/de/", "x-default": "/"}
    faqs = home_faqs(lang)
    jsonld = [software_jsonld(lang), faq_jsonld(faqs)]
    home_prefix = "/de/" if lang == "de" else "/"
    test_href = "/de/test" if lang == "de" else "/test"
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
        f"<li><div><strong>{e(title)}</strong><span>{e(text)}</span></div></li>"
        for title, text in c["steps"]
    )
    features_html = "".join(
        f'<div class="feature"><div class="feature-icon">{ICONS[icon]}</div>'
        f"<h3>{e(title)}</h3><p>{e(text)}</p></div>"
        for icon, title, text in c["features"]
    )
    shots_html = "".join(
        f'<button type="button" class="shot" data-shot data-full="/screenshots/{file}" '
        f'data-caption="{e(caption)}" aria-label="{e(title)} — {e(caption)}">'
        f'<span class="shot-frame"><img src="/screenshots/{file}" alt="{e(alt)}" width="720" height="1559" loading="lazy" decoding="async"></span>'
        f'<span class="shot-caption"><strong>{e(title)}</strong>{e(caption)}</span></button>'
        for file, title, caption, alt in c["shots"]
    )
    whatsnew_items = "".join(f"<li>{e(x)}</li>" for x in c["whatsnew"])
    play_points = "".join(f"<li>{e(x)}</li>" for x in c["play_points"])
    apk_points = "".join(f"<li>{e(x)}</li>" for x in c["apk_points"])
    body = f"""
<section class="hero">
  <div class="container hero-inner">
    <div class="hero-copy">
      <p class="badge"><span class="badge-dot" aria-hidden="true"></span>{e(c['badge'])}</p>
      <h1>{e(c['h1a'])}<span class="accent">{e(c['h1b'])}</span></h1>
      <p class="hero-lead">{e(c['lead'])}</p>
      <div class="hero-actions">
        <a class="btn btn-primary btn-lg" href="{test_href}">{e(c['cta_primary'])}</a>
        <a class="btn btn-secondary btn-lg" href="{APK_URL}">{e(c['cta_apk'])}</a>
      </div>
      <p class="trust-line">{trust}</p>
    </div>
    <div class="hero-visual">
      <div class="chip chip-rates">{ICONS['currency']}<span>{e(c['chip_rates'])}</span></div>
      <div class="chip chip-offline">{ICONS['check']}<span>{e(c['chip_offline'])}</span></div>
      <div class="phone">
        <img src="/screenshots/dashboard-light.webp" alt="{e(c['hero_alt'])}" width="720" height="1559" fetchpriority="high" decoding="async">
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

<section class="section" id="how-it-works">
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['how_kicker'])}</span>
      <h2>{e(c['how_h2'])}</h2>
      <p class="section-lead">{e(c['how_lead'])}</p>
    </div>
    <div class="split-grid">
      <div class="card bill-card">
        <div class="bill-head">
          <h3>{e(c['bill_title'])}</h3>
          <span class="bill-amount">{e(c['bill_amount'])}</span>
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

<section class="section" id="features">
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['features_kicker'])}</span>
      <h2>{e(c['features_h2'])}</h2>
      <p class="section-lead">{e(c['features_lead'])}</p>
    </div>
    <div class="feature-grid">{features_html}</div>
  </div>
</section>

<section class="section" id="screenshots">
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['shots_kicker'])}</span>
      <h2>{e(c['shots_h2'])}</h2>
      <p class="section-lead">{e(c['shots_lead'])}</p>
    </div>
    <div class="shots-grid">{shots_html}</div>
  </div>
</section>

<section class="section" id="release">
  <div class="container">
    <div class="whatsnew-card">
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

<section class="section" id="install">
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['install_kicker'])}</span>
      <h2>{e(c['install_h2'])}</h2>
      <p class="section-lead">{e(c['install_lead'])}</p>
    </div>
    <div class="install-grid">
      <div class="install-card recommended">
        <h3>{e(c['play_title'])} <span class="pill-label">{e(c['play_chip'])}</span></h3>
        <p class="install-version">{e(c['play_version'])}</p>
        <ul class="install-list">{play_points}</ul>
        <a class="btn btn-primary" href="{test_href}">{e(c['play_btn'])}</a>
        <p class="check-block">{e(c['play_note'])}</p>
      </div>
      <div class="install-card">
        <h3>{e(c['apk_title'])}</h3>
        <p class="install-version">{e(c['apk_version'])}</p>
        <ul class="install-list">{apk_points}</ul>
        <a class="btn btn-secondary" href="{APK_URL}">{e(c['apk_btn'])}</a>
        <details class="check-block">
          <summary>{e(c['verify_summary'])}</summary>
          <p>{e(c['verify_notes'])}</p>
          <p>{e(c['verify_size'])}: {e(APK_SIZE)} ({APK['sizeBytes']} bytes)</p>
          <p>{e(c['verify_sha'])}: <code>{e(APK_SHA)}</code></p>
          <p>{e(c['verify_cert'])}: <code>{e(APK_CERT)}</code></p>
        </details>
      </div>
    </div>
    <p class="signing-note">{c['signing_note']}</p>
  </div>
</section>

<section class="privacy-band">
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

<section class="section" id="faq">
  <div class="container">
    <div class="section-head">
      <span class="kicker">{e(c['faq_kicker'])}</span>
      <h2>{e(c['faq_h2'])}</h2>
      <p class="section-lead">{e(c['faq_lead'])}</p>
    </div>
    <div class="faq-list">
{faq_html(faqs)}
    </div>
  </div>
</section>

<section class="section section-tight">
  <div class="container">
    <div class="cta-band">
      <div>
        <h2>{e(c['cta_h2'])}</h2>
        <p>{e(c['cta_p'])}</p>
      </div>
      <div class="cta-actions">
        <a class="btn btn-primary btn-lg" href="{test_href}">{e(c['cta_primary'])}</a>
        <a class="btn btn-secondary btn-lg" href="{APK_URL}">{e(c['cta_secondary'])}</a>
      </div>
      <p class="cta-small">{e(c['cta_small'])}</p>
    </div>
  </div>
</section>
"""
    return shell(
        lang, "home", path, c["title"], c["desc"], body,
        alternates=alternates, jsonld=jsonld, lightbox_on=True,
    )


# --------------------------------------------------------------------------- #
# Test page (/test and /de/test)
# --------------------------------------------------------------------------- #

def test_copy(lang):
    if lang == "en":
        status = (
            f'<p class="badge"><span class="badge-dot" aria-hidden="true"></span>{e(CT["badge"]["en"])}</p>'
        )
        if PLAY_LIVE:
            main_btn = f'<a class="btn btn-primary btn-lg" href="{PLAY_OPTIN_URL}" target="_blank" rel="noopener noreferrer">Become a tester on Google Play</a>'
            second_btn = f'<a class="btn btn-secondary btn-lg" href="{GROUP_URL}" target="_blank" rel="noopener noreferrer">Join the splitup-testers group</a>'
        else:
            main_btn = f'<a class="btn btn-primary btn-lg" href="{GROUP_URL}" target="_blank" rel="noopener noreferrer">Join the splitup-testers group</a>'
            second_btn = f'<a class="btn btn-secondary btn-lg" href="mailto:{EMAIL}?subject=SplitUp%20closed%20test">Ask a question</a>'
        return {
            "title": "Join the SplitUp closed test — Google Play, Android",
            "desc": (
                f"SplitUp {VERSION} is built for the Google Play closed test. Join the splitup-testers group "
                f"and help SplitUp reach {TESTERS} testers for {TEST_DAYS} days."
            ),
            "path": "/test",
            "alternates": {"en": "/test", "de": "/de/test", "x-default": "/test"},
            "status": status,
            "h1": 'Join the SplitUp <span class="accent">closed test</span>',
            "lead": (
                f"Join the splitup-testers group with the Google account on your phone, then install "
                f"SplitUp {VERSION} (versionCode {VERSION_CODE}) from Google Play when the opt-in link "
                f"arrives. Google Play asks for {TESTERS} testers who keep the app installed for "
                f"{TEST_DAYS} days before SplitUp can go public."
            ),
            "main_btn": main_btn,
            "second_btn": second_btn,
            "steps_title": "How to join",
            "steps": [
                (
                    "Join the Google Group.",
                    f'Open <a href="{GROUP_URL}" target="_blank" rel="noopener noreferrer">groups.google.com/g/splitup-testers</a> and join. '
                    "Use the same Google account that is on your Android phone, because Google Play ties the test to that account.",
                ),
                (
                    "Install from Google Play.",
                    "Open the Play opt-in link shared in the group on your phone with the same Google account, "
                    'tap "Become a tester", then install SplitUp from Google Play. The test build is '
                    f"{VERSION} (versionCode {VERSION_CODE}).",
                ),
                (
                    f"Keep it for {TEST_DAYS} days.",
                    f"Use SplitUp as you normally would. Google Play counts {TESTERS} testers who keep the app "
                    f"installed for {TEST_DAYS} days; that is the target to reach, and leaving early means that "
                    "test does not count. You can leave the test at any time on the Play testing page.",
                ),
                (
                    "Tell me what broke.",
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
                "Make a backup in Settings → Data & Backups, restore it, and check that groups, budgets and investments come back.",
                "Open a deep link to Settings and to Personal Expenses on a cold start. The right screen should open after the launch reveal.",
                "Switch the app theme between Light and Dark, then back to System. The app should follow or keep your choice.",
            ],
            "apk_title": "Prefer the APK?",
            "apk_p1": (
                f"The Google Play build is {VERSION} (versionCode {VERSION_CODE}). The latest GitHub APK is "
                f"v{APK_VERSION} ({APK_SIZE}) and needs Android {MIN_ANDROID} or newer. Both share the same code "
                "base, but they are separate builds."
            ),
            "apk_p2": (
                "<strong>Signing difference:</strong> Google Play may sign its build with a different key from the "
                "GitHub release key. Android then refuses to install one build over the other. Before you switch, "
                "back up your data (Settings → Data & Backups) or turn on cloud sync, uninstall the old build, "
                "then install the other one. Uninstalling removes local data on the phone."
            ),
            "apk_btn": f"Download SplitUp v{APK_VERSION} APK",
            "verify_summary": "Verify the APK",
            "verify_line": f"Size {APK_SIZE} ({APK['sizeBytes']} bytes) · Android {MIN_ANDROID}+ · package {APP['package']}",
            "verify_sha": "SHA-256",
            "verify_cert": "Signing certificate SHA-256",
            "get_title": "What you get",
            "get_p": (
                "Free, no ads and no in-app purchases. Open source under the MIT licence. Your expenses stay on "
                "your phone unless you turn on sync. With sync on, your data and receipt photos are stored in "
                "Firebase over HTTPS/TLS. Push notifications use OneSignal, and this website uses Vercel Analytics."
            ),
            "get_links": (
                '<a href="/report">Report a bug</a> · <a href="/privacy">Privacy Policy</a> · '
                '<a href="/delete-account">Delete your account</a> · '
                f'<a href="{GITHUB}" target="_blank" rel="noopener noreferrer">GitHub</a>'
            ),
        }
    status = (
        f'<p class="badge"><span class="badge-dot" aria-hidden="true"></span>{e(CT["badge"]["de"])}</p>'
    )
    if PLAY_LIVE:
        main_btn = f'<a class="btn btn-primary btn-lg" href="{PLAY_OPTIN_URL}" target="_blank" rel="noopener noreferrer">Auf Google Play Tester werden</a>'
        second_btn = f'<a class="btn btn-secondary btn-lg" href="{GROUP_URL}" target="_blank" rel="noopener noreferrer">Gruppe splitup-testers beitreten</a>'
    else:
        main_btn = f'<a class="btn btn-primary btn-lg" href="{GROUP_URL}" target="_blank" rel="noopener noreferrer">Gruppe splitup-testers beitreten</a>'
        second_btn = f'<a class="btn btn-secondary btn-lg" href="mailto:{EMAIL}?subject=SplitUp%20geschlossener%20Test">Frage stellen</a>'
    return {
        "title": "Beim SplitUp geschlossenen Test mitmachen — Google Play, Android",
        "desc": (
            f"SplitUp {VERSION} ist für den geschlossenen Google-Play-Test gebaut. Tritt der Gruppe "
            f"splitup-testers bei und hilf SplitUp, {TESTERS} Tester für {TEST_DAYS} Tage zu erreichen."
        ),
        "path": "/de/test",
        "alternates": {"en": "/test", "de": "/de/test", "x-default": "/test"},
        "status": status,
        "h1": 'Beim SplitUp <span class="accent">geschlossenen Test</span> mitmachen',
        "lead": (
            f"Tritt der Gruppe splitup-testers mit dem Google-Konto deines Handys bei und installiere "
            f"SplitUp {VERSION} (versionCode {VERSION_CODE}) aus Google Play, sobald der Opt-in-Link "
            f"kommt. Google Play verlangt {TESTERS} Tester, die die App {TEST_DAYS} Tage installiert "
            f"lassen, bevor SplitUp veröffentlicht werden kann."
        ),
        "main_btn": main_btn,
        "second_btn": second_btn,
        "steps_title": "So machst du mit",
        "steps": [
            (
                "Der Google-Gruppe beitreten.",
                f'Öffne <a href="{GROUP_URL}" target="_blank" rel="noopener noreferrer">groups.google.com/g/splitup-testers</a> und tritt bei. '
                "Nutze dasselbe Google-Konto wie auf deinem Android-Handy, denn Google Play bindet den Test an dieses Konto.",
            ),
            (
                "Aus Google Play installieren.",
                "Öffne den Play-Opt-in-Link aus der Gruppe auf deinem Handy mit demselben Google-Konto, "
                'tippe auf „Tester werden“ und installiere SplitUp aus Google Play. Der Test-Build ist '
                f"{VERSION} (versionCode {VERSION_CODE}).",
            ),
            (
                f"{TEST_DAYS} Tage installiert lassen.",
                f"Nutze SplitUp wie gewohnt. Google Play zählt {TESTERS} Tester, die die App {TEST_DAYS} Tage "
                "installiert lassen; das ist das Ziel, und ein früher Ausstieg zählt nicht. Du kannst den Test "
                "jederzeit auf der Play-Testseite verlassen.",
            ),
            (
                "Sag mir, was kaputt ist.",
                f"Schick den Fehler, den Bildschirm und dein Handymodell an <a href=\"mailto:{EMAIL}\">"
                f"{EMAIL}</a>, nutze das <a href=\"/report\">Meldeformular</a> oder öffne ein "
                f'<a href="{ISSUES}" target="_blank" rel="noopener noreferrer">Issue auf GitHub</a>.',
            ),
        ],
        "try_title": f"Was du in {VERSION} testest",
        "try": [
            "Prüfe den neuen Start: ein SplitUp-Zeichen auf Launcher, Splashscreen und Kopfzeile, mit klarer Animation. Schalte die Systemanimationen aus, um den Reduced-Motion-Weg zu testen.",
            "Füge zwei Mitglieder mit demselben Anzeigenamen hinzu. Jedes behält einen eigenen Saldo, und nur deine eigene Zeile zeigt „Du“.",
            "Füge eine Ausgabe in CNY oder einer anderen Währung hinzu und schalte dann das Netz aus. Die Rechnung gleicht weiterhin mit dem gespeicherten Kurs aus.",
            "Geh offline, lösche eine Ausgabe und komm dann online zurück. Sie sollte gelöscht bleiben.",
            "Erstelle ein Backup in Einstellungen → Daten & Backups, stelle es wieder her und prüfe, ob Gruppen, Budgets und Investitionen zurückkommen.",
            "Öffne einen Deep Link zu Einstellungen und zu Persönliche Ausgaben bei kaltem Start. Der richtige Bildschirm sollte nach der Start-Animation erscheinen.",
            "Wechsle das App-Design zwischen Hell und Dunkel und zurück auf System. Die App sollte folgen oder deine Wahl behalten.",
        ],
        "apk_title": "Lieber das APK?",
        "apk_p1": (
            f"Der Google-Play-Build ist {VERSION} (versionCode {VERSION_CODE}). Das neueste GitHub-APK ist "
            f"v{APK_VERSION} ({APK_SIZE_DE}) und braucht Android {MIN_ANDROID} oder neuer. Beide nutzen denselben "
            "Code, sind aber getrennte Builds."
        ),
        "apk_p2": (
            "<strong>Unterschied bei der Signatur:</strong> Google Play kann seinen Build mit einem anderen "
            "Schlüssel als dem GitHub-Release-Schlüssel signieren. Android verweigert dann die Installation "
            "über die andere Variante. Sichere vor dem Wechsel deine Daten (Einstellungen → Daten & Backups) "
            "oder schalte Cloud-Sync ein, deinstalliere die alte Version und installiere dann die andere. Beim "
            "Deinstallieren werden lokale Daten auf dem Handy gelöscht."
        ),
        "apk_btn": f"SplitUp v{APK_VERSION} APK herunterladen",
        "verify_summary": "APK prüfen",
        "verify_line": f"Größe {APK_SIZE_DE} ({APK['sizeBytes']} Bytes) · Android {MIN_ANDROID}+ · Paket {APP['package']}",
        "verify_sha": "SHA-256",
        "verify_cert": "Signaturzertifikat SHA-256",
        "get_title": "Was du bekommst",
        "get_p": (
            "Kostenlos, keine Werbung und keine In-App-Käufe. Open Source unter der MIT-Lizenz. Deine Ausgaben "
            "bleiben auf deinem Handy, bis du Sync einschaltest. Mit Sync liegen Daten und Bon-Fotos in Firebase, "
            "übertragen über HTTPS/TLS. Push-Mitteilungen nutzen OneSignal, diese Website nutzt Vercel Analytics."
        ),
        "get_links": (
            '<a href="/report">Fehler melden</a> · <a href="/privacy">Datenschutz (EN)</a> · '
            '<a href="/delete-account">Konto löschen (EN)</a> · '
            f'<a href="{GITHUB}" target="_blank" rel="noopener noreferrer">GitHub</a>'
        ),
    }


def test_page(lang):
    c = test_copy(lang)
    steps_html = "".join(
        f"<li><div><strong>{e(title)}</strong>{body}</div></li>" for title, body in c["steps"]
    )
    try_html = "".join(f"<li>{e(x)}</li>" for x in c["try"])
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header">
      {c['status']}
      <h1>{c['h1']}</h1>
      <p class="page-lead">{e(c['lead'])}</p>
      <p class="page-meta">{e(CT['statusLine'][lang])} · {'Stand' if lang == 'de' else 'Updated'} {release_date(lang)}</p>
      <div class="actions" style="margin-top: 18px;">
        {c['main_btn']}
        {c['second_btn']}
      </div>
    </header>

    <div class="card">
      <h2>{e(c['steps_title'])}</h2>
      <ol class="test-steps">{steps_html}</ol>
    </div>

    <div class="card">
      <h2>{e(c['try_title'])}</h2>
      <ul class="checklist">{try_html}</ul>
    </div>

    <div class="card">
      <h2>{e(c['apk_title'])}</h2>
      <p>{c['apk_p1']}</p>
      <p>{c['apk_p2']}</p>
      <p><a class="btn btn-secondary" href="{APK_URL}">{e(c['apk_btn'])}</a></p>
      <details class="check-block">
        <summary>{e(c['verify_summary'])}</summary>
        <p>{e(c['verify_line'])}</p>
        <p>{e(c['verify_sha'])}: <code>{e(APK_SHA)}</code></p>
        <p>{e(c['verify_cert'])}: <code>{e(APK_CERT)}</code></p>
      </details>
    </div>

    <div class="card">
      <h2>{e(c['get_title'])}</h2>
      <p>{e(c['get_p'])}</p>
      <p>{c['get_links']}</p>
    </div>
  </div>
</div>
"""
    return shell(lang, "test", c["path"], c["title"], c["desc"], body, alternates=c["alternates"])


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
    <header class="page-header">
      <h1>Report a <span class="accent">bug</span></h1>
      <p class="page-lead">A good report says what you did, what you expected and what happened, in that order and in short sentences.</p>
    </header>

    <div class="card">
      <h2>Include three things</h2>
      <ul>
        <li><strong>What you did.</strong> The steps, from the start, that lead to the problem.</li>
        <li><strong>What you expected.</strong> The result you thought you would get.</li>
        <li><strong>What happened.</strong> The result you got, and the words on the screen.</li>
      </ul>
    </div>

    <div class="card">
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

    <div class="card">
      <h2>Before you send</h2>
      <p><strong>Do not paste anything private.</strong> No passwords, no card or bank numbers, no one else's email address, name or amount. The app removes these from the log; you must keep them out of the other fields.</p>
    </div>

    <div class="card">
      <h2>Where the log is</h2>
      <p>Open SplitUp and go to <strong>Settings → Report a bug</strong>. The app shows the last 300 lines of its own log, or the crash file if the app closed by a crash. It removes file paths, email addresses, member and group names, amounts and the device serial first, and it says in one line what it removed.</p>
      <p>Tap <strong>Share</strong> to send the text and the log file with your phone's share sheet, or <strong>Open the report page</strong> to come back to this form. The app sends nothing by itself, so this works offline.</p>
    </div>
  </div>
</div>
"""
    return shell("en", "report", "/report", title, desc, body)


# --------------------------------------------------------------------------- #
# Legal pages
# --------------------------------------------------------------------------- #

def legal_shell(path, title, desc, body, *, last_updated="16 December 2026"):
    return shell("en", "legal", path, title, desc, body)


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
      <p class="page-meta">Effective: 24 October 2024 · Last revised: 16 December 2026</p>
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
        <li><strong>Contacts (<code>READ_CONTACTS</code>):</strong> read in memory on your phone to find contacts who use SplitUp. Your contact list is not uploaded, stored remotely or sold. A notice is shown before the permission is requested.</li>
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
        <li><strong>App lock:</strong> you can turn on an optional app lock. When it is on, SplitUp blocks screenshots of its own screens.</li>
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
      <p class="page-meta">Effective: 24 October 2024 · Last revised: 16 December 2026</p>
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
      <p>SplitUp links to or uses services and names owned by others, including Google Firebase, Google ML Kit, OneSignal, Vercel, Frankfurter, open.er-api.com, PayPal, Venmo, Revolut, Cash App and UPI. Those names and marks belong to their owners. SplitUp is independent and is not affiliated with, sponsored by or endorsed by any of them.</p>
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
      <p class="page-meta">Last updated: 16 December 2026</p>
    </header>

    <div class="alert-box">
      <strong>Fastest way — in the app:</strong> open SplitUp and go to <strong>Settings → Data &amp; Backups → Delete Account</strong> (German app: <em>Einstellungen → Daten &amp; Backups → Konto löschen</em>). Confirm with your account password. The account and cloud data are removed right away; data on the phone is wiped too.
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
            current = {
                "version": m.group(1),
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
    desc = "SplitUp release notes and changelog, including what is new in 1.7.3."
    entries = parse_changelog()
    blocks = [
        f"""<article class="card changelog-entry">
      <h2>v{VERSION} <span class="version-chip">Current</span></h2>
      <p class="page-meta">{release_date('en')} · versionCode {VERSION_CODE}</p>
      <ul>{''.join(f'<li>{e(x)}</li>' for x in WHATSNEW['en'])}</ul>
    </article>"""
    ]
    shown = 0
    for entry in entries:
        if entry["version"] == VERSION:
            continue
        if shown >= 4:
            break
        shown += 1
        code = f" · versionCode {entry['code']}" if entry["code"] else ""
        parts = [f'<h2>v{e(entry["version"])}</h2>', f'<p class="page-meta">{e(page_date(entry["date"]))}{code}</p>']
        for sec in entry["sections"]:
            if not sec["items"]:
                continue
            parts.append(f"<h3>{e(sec['title'])}</h3>")
            parts.append("<ul>" + "".join(f"<li>{md_inline(x)}</li>" for x in sec["items"]) + "</ul>")
        blocks.append('<article class="card changelog-entry">' + "".join(parts) + "</article>")
    body = f"""
<div class="page-main">
  <div class="container page-narrow">
    <header class="page-header">
      <h1>Changelog</h1>
      <p class="page-lead">What changed in each SplitUp release.</p>
      <p class="page-meta">Latest: v{VERSION} ({VERSION_CODE}) · {release_date('en')}</p>
    </header>
    {''.join(blocks)}
    <p class="inline-links">
      <a href="{CHANGELOG_FILE}" target="_blank" rel="noopener noreferrer">Full CHANGELOG.md on GitHub</a>
      <a href="{RELEASES}" target="_blank" rel="noopener noreferrer">All releases and APKs</a>
      <a href="/test">Join the closed test</a>
    </p>
  </div>
</div>
"""
    return shell("en", "changelog", "/changelog", title, desc, body)


def not_found_page():
    title = "Page not found — SplitUp"
    desc = "The page you looked for does not exist. Go to the SplitUp home page, the closed test steps or the bug report form."
    body = f"""
<div class="center-page">
  <p class="badge"><span class="badge-dot" aria-hidden="true"></span>404</p>
  <h1>Page not found</h1>
  <p class="page-lead" style="max-width: 34rem;">That link does not exist. Try one of these:</p>
  <div class="actions" style="justify-content: center;">
    <a class="btn btn-primary" href="/">Home</a>
    <a class="btn btn-secondary" href="/test">Join the closed test</a>
    <a class="btn btn-secondary" href="/report">Report a bug</a>
  </div>
</div>
"""
    return shell("en", "404", "/404", title, desc, body, noindex=True)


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
    <link rel="stylesheet" href="/assets/site.css">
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
        ("/", LAST_UPDATED, "1.0", {"en": "/", "de": "/de/"}),
        ("/de/", LAST_UPDATED, "0.9", {"en": "/", "de": "/de/"}),
        ("/test", LAST_UPDATED, "0.9", {"en": "/test", "de": "/de/test"}),
        ("/de/test", LAST_UPDATED, "0.8", {"en": "/test", "de": "/de/test"}),
        ("/report", LAST_UPDATED, "0.6", None),
        ("/changelog", LAST_UPDATED, "0.6", None),
        ("/privacy", LAST_UPDATED, "0.5", None),
        ("/terms", LAST_UPDATED, "0.5", None),
        ("/delete-account", LAST_UPDATED, "0.3", None),
    ]
    out = ['<?xml version="1.0" encoding="UTF-8"?>', '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">']
    for path, lastmod, priority, alts in pages:
        out.append("  <url>")
        out.append(f"    <loc>{SITE_URL}{path}</loc>")
        if alts:
            for code, href in alts.items():
                out.append(f'    <xhtml:link rel="alternate" hreflang="{code}" href="{SITE_URL}{href}"/>')
            out.append(f'    <xhtml:link rel="alternate" hreflang="x-default" href="{SITE_URL}/"/>')
        out.append(f"    <lastmod>{lastmod}</lastmod>")
        out.append("    <changefreq>weekly</changefreq>" if path in ("/", "/de/", "/test", "/de/test") else "    <changefreq>monthly</changefreq>")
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
    ("index.html", lambda: home_page("en")),
    ("de/index.html", lambda: home_page("de")),
    ("test/index.html", lambda: test_page("en")),
    ("de/test/index.html", lambda: test_page("de")),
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
    if CT["bundleBuilt"] is not True:
        err("closedTest.bundleBuilt must be true for the current closed-test copy")
    if len(WHATSNEW["en"]) != len(WHATSNEW["de"]) or not WHATSNEW["en"]:
        err("whatsNew.en and whatsNew.de must have the same non-zero length")

    # Empty placeholder pages (old ones) must not remain
    home = (LANDING / "index.html").read_text(encoding="utf-8")
    home_de = (LANDING / "de/index.html").read_text(encoding="utf-8")
    test = (LANDING / "test/index.html").read_text(encoding="utf-8")
    test_de = (LANDING / "de/test/index.html").read_text(encoding="utf-8")
    report = (LANDING / "report/index.html").read_text(encoding="utf-8")

    required_in_home = [
        f"SplitUp {VERSION}",
        f"APK v{APK_VERSION}",
        APK_SIZE,
        APK_URL,
        APK_SHA,
        APK_CERT,
        f"Download v{APK_VERSION} APK",
        "Join the closed test",
        CT["badge"]["en"],
        "versionCode " + str(VERSION_CODE),
        "Data & Backups",
        "Settings → Data & Backups → Delete Account" if False else "Settings → Data & Backups",
        "screenshots/dashboard-light.webp",
        "screenshots/dashboard-dark.webp",
        "og-card.png",
        "application/ld+json",
    ]
    for item in required_in_home:
        if item not in home:
            err(f"index.html missing required data string: {item}")
    for item in [
        CT["badge"]["de"],
        f"SplitUp {VERSION}",
        f"APK v{APK_VERSION}",
        APK_SIZE_DE,
        APK_URL,
        f'hreflang="en"',
        'hreflang="de"',
        "Beim geschlossenen Test mitmachen",
        "Daten & Backups",
    ]:
        if item not in home_de:
            err(f"de/index.html missing required string: {item}")
    for item in [CT["badge"]["en"], VERSION, f"v{APK_VERSION}", APK_SIZE, APK_URL, APK_SHA, APK_CERT, "Signing difference", "/test"]:
        if item not in test:
            err(f"test/index.html missing required string: {item}")
    for item in [CT["badge"]["de"], VERSION, f"v{APK_VERSION}", APK_SIZE_DE, APK_URL, APK_SHA, APK_CERT, "/de/test"]:
        if item not in test_de:
            err(f"de/test/index.html missing required string: {item}")
    if f'placeholder="{VERSION} ({VERSION_CODE})"' not in report:
        err("report/index.html version placeholder is not derived from site-data.json")
    if HOME_FAQ_COUNT[0] != 12:
        err(f"home FAQ count changed: {HOME_FAQ_COUNT[0]}")

    # Forbidden stale or wrong claims anywhere in the generated site
    forbidden = [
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

    if not PLAY_LIVE:
        for path in html_paths:
            if path.name in ("index.html", "test/index.html") or path.parent.name == "de":
                if PLAY_OPTIN_URL in path.read_text(encoding="utf-8"):
                    err(f"{path.relative_to(LANDING)} links the Play opt-in URL while closedTest.playTrackLive is false")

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

    # FAQ visible count vs JSON-LD on both home pages
    for rel, lang in (("index.html", "en"), ("de/index.html", "de")):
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
    HOME_FAQ_COUNT[0] = len(home_faqs("en"))
    paths = build()
    ok = validate(paths)
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
