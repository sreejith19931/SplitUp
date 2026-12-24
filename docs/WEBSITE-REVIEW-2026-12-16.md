# Website review and revamp proposal — 16 December 2026

> **Status (24 December 2026): historical review, implemented in v1.7.6.**
> The website was revamped and rebuilt from generated pages; version, Play/APK
> and legal copy now come from `landing/site-data.json`, unused legacy assets
> were removed, and headers were tightened in `landing/vercel.json`. The live
> Vercel deployment follows the push of the 1.7.6 tree to `main`.

Review only. No website code was changed, and nothing was committed or pushed.

## Scope and method

- **SplitUp (main subject):** live pages `https://splitupfin.vercel.app/`, `/test`, `/report`, `/privacy`, `/terms`, `/delete-account`, read together with the source in `landing/` (`index.html`, `test/index.html`, `report/index.html`, `privacy.html`, `terms.html`, `delete-account.html`, `invite/`, `user/`, `vercel.json`, `sitemap.xml`, `robots.txt`, `logo.svg`, `og-card.png`, `screenshots/*.webp`) and `scripts/sync_release_version.py`.
- **Myusiq:** live `https://myusiq.vercel.app/` and the website source in the `Myusiq` GitHub repo (`docs/index.html`, `docs/style.css`, `docs/main.js`; checked pages `/privacy`, `/report`, `/changelog`, 404). Live page checked on 16 Dec 2026 shows v1.9.1.
- **SR Flasher:** live `https://srflasher.vercel.app/` and website source in the `SRFlasher` GitHub repo (`website/index.html`, `website/assets/*`). Live page shows v1.3.1.
- Checked live HTML, HTTP headers, asset sizes and source. I did not render the pages in a browser or run Lighthouse/axe, and I did not use a phone. Layout and visual notes below come from the HTML/CSS and the checked images; verify in a browser before changing.
- Measurements taken with `curl`: SplitUp home HTML 52,262 bytes, `/test` 13,870 bytes, `/report` 17,301 bytes; Myusiq home 39,828 bytes; SR Flasher home 34,307 bytes. Vercel sent `Cache-Control: public, max-age=0, must-revalidate` for HTML and for the static SplitUp screenshot. All three sites answered over HTTPS with HSTS.

---

## 1. Verdict in one paragraph

The SplitUp site has a strong, plain headline, honest privacy wording in most places, a useful FAQ, a good test-page checklist and a careful bug-report page. It does not yet feel like the site of the 1.7.3 app that just got its shared launcher/splash/header mark and its Play Console bundle. The brand assets, screenshots, version numbers, download size, Play status and several FAQ/test claims are out of date. The page also asks visitors to care about a 69 MB sideload APK before it shows the product or the Google Play path. The revamp should make one job clear: **show the app in 5 seconds, make the Google Play closed test the main action, keep the APK as a clear fallback, and stop hard-coding version facts in HTML.**

Myusiq is the most mature of the three sites in web metadata, theme support and page structure. SR Flasher has the clearest niche headline and the most honest technical copy, but its web presence is a single page with no social cards, sitemap, privacy page or download verification details.

---

## 2. What works

### SplitUp

- **Clear H1 and value:** “Split a shared bill. See who owes what.” and the first paragraph explain the app in simple words. The two-line bill example (`landing/index.html`, “A shared bill, in two lines”) is excellent and should move higher.
- **Honest, human tone:** “Dinner costs €90. Sreejith pays. Split three ways.”, the FAQ answers, and the warning “Do not paste anything private” on `/report` are easy to read.
- **Privacy is repeated where it matters:** local-first storage, optional sync, OneSignal and Vercel Analytics are disclosed in the hero-adjacent copy, FAQ, privacy page and footer.
- **Good FAQ coverage:** free, download, closed test, data leaving the phone, permissions, offline OCR, currencies, bug reports, iOS.
- **Useful tester page:** `/test` explains the Google Group, tester steps, what to try, and the APK fallback in one place. The “what to try” list is concrete.
- **Good bug report page:** `/report` explains what to include, warns that GitHub issues are public, tells users to remove private data, and has a “Copy the report” fallback that works without GitHub. The `role="status"` live message for copy feedback is a good accessibility detail.
- **Structured data and social cards exist on the main pages:** home, `/test` and `/report` have title, description, canonical, Open Graph and Twitter tags; home has `SoftwareApplication` and `FAQPage` JSON-LD.
- **Good image basics:** screenshots are WebP at 720×1447, lazy-loaded, with `width`/`height` set; the logo is a small SVG; `og-card.png` is 1200×630. The HTML is small enough that load speed is not the main problem.
- **Simple static stack:** no framework or database on the site; Vercel clean URLs, `robots.txt` and `sitemap.xml` exist.

### Myusiq

- **Complete web setup:** canonical, Open Graph, Twitter cards, `manifest.webmanifest`, SVG favicon plus PNG apple-touch icon, theme-color, `SoftwareApplication` JSON-LD, `robots.txt` and `sitemap.xml`.
- **Good accessibility basics:** skip link, 21 `aria-label` uses, visible focus styles (`focus-visible`), `prefers-reduced-motion` support, mobile menu with `aria-expanded`/`aria-controls`, and a user light/dark theme toggle.
- **Good content depth:** 12-screenshot gallery with tabs, FAQ, what's-new banner, separate privacy, report, changelog and custom 404 pages, plus separate phone and Wear OS APK links.
- **Honest FAQ:** explains offline behaviour, microphone permission, unknown-sources install, moving phones, what the app does not do, and updates.
- **Clear open-source/support paths:** GitHub source, releases, issues and Telegram support are linked.

### SR Flasher

- **Best headline of the three for its audience:** “Stop typing fastboot commands. Start one-tapping ROMs.” says who it is for and what it does immediately. The subheadline names the platform, device type and main features.
- **Very honest risk and support copy:** the “Real talk” block says unlocking wipes data, a bad flash can hard-brick, and EDL 9008 cannot be rescued. Device support distinguishes “verified” from “should work”. The FAQ addresses the unsigned-exe antivirus warning openly.
- **Useful proof:** five labelled real-session screenshots, a changelog generated from `CHANGELOG.md`, and a direct stable download link (`/releases/latest/download/SRFlasher_AllInOne.exe`).
- **Good engineering basics:** `prefers-reduced-motion` rules, lazy-loaded screenshots, no analytics or third-party trackers in the page, no external font request, MIT licence and third-party notices links.
- **Clear install shape:** “one exe, no install”, Windows 10/11, .NET Framework 4.8, adb/fastboot bundled.

---

## 3. SplitUp: what is weak or wrong

### 3.1 Outdated or incorrect claims (checked against the repo today)

| Claim on the live site | Where | Reality on 16 Dec 2026 | Action |
|---|---|---|---|
| `v1.7.2` in title, meta, OG/Twitter, JSON-LD, hero, What's New, FAQ, footer, `/test`, `/report` placeholder | `landing/index.html`, `landing/test/index.html`, `landing/report/index.html` | App is now `1.7.3` (`versionCode` 29) in `app/build.gradle.kts`; a signed 1.7.3 `.aab` exists for Play Console | Update every occurrence or generate from one version file |
| APK links to `SplitUp.v1.7.2.apk`; size `69.4 MB` repeated in meta, JSON-LD, hero facts, play teaser, FAQ, `/test` | `landing/index.html`, `landing/test/index.html` | 1.7.2 is the last GitHub APK; 1.7.3 is a Play bundle so far. If a 1.7.3 APK is not published, the site is still a 1.7.2 site when Play has 1.7.3 | Decide whether 1.7.3 gets a GitHub APK too, or make the Play bundle primary and label the APK as 1.7.2 explicitly |
| “The closed test has not started yet” | `landing/index.html` play-teaser card; `landing/test/index.html` status pill | The `splitup-testers` group exists and a signed 1.7.3 bundle was built. Whether the Play track itself is live must be checked in Play Console | Drive this from the real Play status; never leave a static “not started” line |
| “Join the tester group and you get the Play link when it opens” / “Wait for the Play link. The test opens when 12 testers are ready.” | home play teaser, `/test` steps | Once a closed testing track is live, Google Play gives the opt-in link directly; “test opens only when 12 testers are ready” is not how the track has to work. The group is a communication list, not the only delivery path | Add the Play opt-in link when live; phrase the 12-tester rule as the target to reach and keep for 14 days, not a gate before the track can open |
| “The Play test build is the same app as the APK above” and “If you already have SplitUp, the new file installs over it and keeps your data” | `/test` “Do not want to wait?”; `landing/index.html` FAQ “Where can I download it?” | If Play App Signing is on (the default for new Play apps), Play distributes a build signed with Google’s app signing key, while the GitHub APK is signed with the repo release/upload key. A GitHub APK then cannot install over a Play build (and the reverse), and uninstalling loses local data. With 1.7.3 on Play and 1.7.2 as the APK, “same app” is also wrong | Verify the Play signing setup in Play Console; rewrite the install-over claim and add a backup/cloud-sync warning before switching builds |
| Screenshots show old UI, old mark and an `ALPHA` badge | `landing/screenshots/*.webp` (files dated 27 Nov 2026) | 1.7.3 changed the shared launcher/splash/header mark; the release build hides the `ALPHA` debug badge. The current screenshots also include old copy and old balance data | Capture new screenshots from the 1.7.3 release build |
| Old site logo and old OG card | `landing/logo.svg`, `landing/og-card.png` (26 Nov 2026) | The 1.7.3 app uses the new wide blue/green SplitUp mark from `ic_splitup_mark.xml`. The OG card says “Coming soon to Google Play” and uses the old tagline/logo | Replace logo, favicon and OG card with the new mark; change the OG status and tagline |
| “Real-time exchange rates” / “Live Currency Conversion” | `landing/index.html` feature cards and FAQ | The app uses live rates when online with an offline fallback, and keeps a per-expense frozen rate. “Real-time” overpromises | Say “Live exchange rates with offline fallback” and “Your rate stays fixed for each expense” |
| `Settings > Data Management & Backups > Delete Account` | `landing/privacy.html` §6; `landing/delete-account.html` alert | The app label is **Data & Backups** (`strings.xml`: `settings_data_title` = “Data & Backups”, `data_title` = “Data & Backups”) | Correct both pages to `Settings → Data & Backups → Delete Account` |
| `/test` “What to try” includes transfer ownership and removing an invite | `landing/test/index.html` | These are real group features, but the list has no version/status note and the rest of the page still describes 1.7.2. It also does not mention the new 1.7.3 launch/deep-link fixes or the main same-name/CNY/sync fixes | Refresh the test checklist for what 1.7.3 actually changes |
| “Last Revised: October 2024” on Terms | `landing/terms.html` | The app now uses OneSignal, Firebase Storage receipt photos, ML Kit, more payment apps and new policy text. Terms still list old third-party names and the old date | Review and update; add an effective/revision date that matches Privacy |

### 3.2 First screen and 5-second value

- The H1 and one-line description are clear. A new visitor can understand “split shared bills, see who owes what” in a few seconds.
- **Before the H1 there is too much furniture:** logo, version pill, Play teaser pill. After the H1 there are two buttons, three fact items and three trust items. On a phone this fills the first screen before any app screenshot or bill example appears.
- **No product image above the fold.** The two-line example is good but is below the large Play teaser card. The first screenshot is below the features and “How it works”.
- The hero sells the APK more strongly than Google Play, although the immediate goal is to get 12 testers for the Play closed test.
- The version pill (“SplitUp v1.7.3 is out”) is a maintenance burden; “Latest release” or a subtle footer/GitHub link is enough. Do not put release management in the hero.

### 3.3 Layout and mobile view

- Max-width containers, responsive grids and a two-column-to-one-column media query exist; the basic layout is sound.
- **Sticky nav has three buttons** (`Report a bug`, `Join the test`, `Download`) on top of the brand. At ≤640 px the primary button padding drops to `0.45rem 0.8rem` (about 34 px high), below the recommended 44 px touch target, and the nav can wrap into two rows.
- **Screenshots grid:** five columns on desktop makes each 720×1447 image only about 200 px wide; two columns at ≤640 px makes small UI text hard to read. There is no lightbox or “tap to enlarge”.
- **The FAQ is placed inside the `.screenshots-section` container** in `landing/index.html`; this works visually but is fragile markup and makes section structure harder to maintain.
- The Play teaser card is visually larger than the main example and interrupts the path from hero → proof → download.
- No skip link, and heading order is jumpy: `h1` → feature `h3`s without a section `h2`; the “What's New” title is a `div`, not a heading. The FAQ summaries are not headings.
- Gradient text on `h1 span` uses `-webkit-text-fill-color: transparent` with no forced-colors fallback; in Windows High Contrast/forced-colors mode it can become invisible.
- Hover transforms and smooth scrolling do not respect `prefers-reduced-motion`. There is no `color-scheme` meta/CSS property.

### 3.4 Load speed and technical health

- **Page weight is modest:** home HTML is 52 KB (inline CSS + JS + JSON-LD), screenshots are 19–66 KB WebP, and the logo is 1.5 KB SVG. Google Fonts (Plus Jakarta Sans, five weights) is the main third-party dependency and is render-blocking via the Google Fonts stylesheet.
- **No shared CSS/JS:** `index.html` (52 KB), `privacy.html` (13.7 KB), `terms.html` (10.3 KB), `delete-account.html` (8.2 KB), `report/index.html` (17.3 KB) and `test/index.html` (13.9 KB) each repeat a copy of the same design tokens, nav, footer and styles. Every page load downloads inline CSS again, and a colour or nav fix must be repeated six times.
- **Cache headers:** live static assets (for example `/screenshots/Dashboard.webp`) return `Cache-Control: public, max-age=0, must-revalidate`. Good for changing HTML, poor for immutable screenshot/logo/font files. Add long-lived caching for versioned or static assets in `landing/vercel.json`.
- **Few security headers:** `vercel.json` only adds CORS for `assetlinks.json`. No `Content-Security-Policy`, `X-Content-Type-Options`, `Referrer-Policy` or `Permissions-Policy` headers are set. HSTS is present from Vercel.
- **Runtime version fetch is a single point of failure:** the home page fetches GitHub Releases at runtime to replace version text and the download URL, but falls back silently to hard-coded 1.7.2 content when the API fails/rate-limits or JavaScript is off. It only updates a few elements, not nav/footer/teaser/meta/FAQ/JSON-LD.
- `scripts/sync_release_version.py` already exists and updates some version strings and URLs at release time, but it does **not** update file size, OG/Twitter meta, JSON-LD FAQ/fileSize, `/test` headings/sizes/status copy, or `og-card.png`. It also requires the GitHub release page to exist; a Play-only 1.7.3 bundle will not trigger a GitHub release sync.
- `/privacy`, `/terms` and `/delete-account` have no Open Graph/Twitter tags or canonical link. `/invite` and `/user` are JS-only redirects with no `noindex`/canonical; they are not in the sitemap, which is fine, but search engines can still index redirect pages.
- No PNG/ICO favicon fallback or `apple-touch-icon`; only `logo.svg`. Safari/iOS home-screen and some older crawlers will not get an icon.
- No custom 404 page for SplitUp (Vercel default). Myusiq has one.

### 3.5 Images and screenshots

- Current screenshots (`landing/screenshots/*.webp`, dated 27 Nov 2026):
  - show the old logo mark and old dashboard greeting/UI;
  - `Dashboard.webp` shows an **`ALPHA` badge** that should not be in a release build (it is debug-only in `DashboardScreen.kt`);
  - show only English UI and one currency (EUR), with demo data (€24.50 / €231.40);
  - omit the strongest current stories: receipt scan and item split, same-name members keeping separate balances, CNY/multi-currency, settle-up, German locale, dark mode, the new 1.7.3 launch mark;
  - are small at desktop 5-column size and hard to read on mobile 2-column size.
- `og-card.png` is the old mark, says “Coming soon to Google Play” and uses a different headline from the page H1. Social shares will look stale and inconsistent.
- The site's `logo.svg` is the old square mark (ring, card halves, gold chip, hologram, contactless waves), not the new wide 1.7.3 mark with the wordmark.
- Good: images are WebP, lazy-loaded, have dimensions and reasonable byte sizes.

### 3.6 Text and tone

- The best copy is simple and concrete: “Split a shared bill. See who owes what.”, the dinner example, the privacy one-liner, the report-form instructions.
- **Jargon/overclaim in feature copy:** “balance simplification to minimize total transactions”, “Real-time exchange rates”, “Every screen speaks German and English, and the text lives in one place per language” (implementation detail, not a user benefit), “Google Play Developer Policy Compliance Portal” as the subtitle of the delete-account page (sounds like a compliance artifact, not a user page).
- **Redundancy:** the 12-tester/14-day message appears in the hero chip, the big Play teaser card, the FAQ and `/test`. The APK size appears in meta, hero, teaser, FAQ and `/test`.
- **Tone inconsistency:** “SplitUp App Logo”, “Smart Expense Splitting”, “Live Currency Conversion” read like generic store copy; the rest of the page is friendly and plain. Pick one voice: plain, specific, honest.
- The “No account needed” fact is true for local use but sits next to cloud sync copy; add “Local by default; sign-in only for sync” so the account model is obvious.
- The FAQ question “Where can I download it?” answers with “v1.7.2 APK (69.4 MB) … use the download button at the top” — this must change when Play becomes the main path.

### 3.7 Calls to action and download flow

- Primary CTA is “Download v1.7.2 APK” in the sticky nav, hero, teaser card and footer. “Join the closed test” is consistently secondary.
- There is no direct Google Play test link because the test is not described as live; once it is live, the Play opt-in link should be the primary action and the APK a secondary “Prefer not to use Play? Download the APK”.
- There is no QR code for desktop visitors to get the Play link onto their phone, and no inline “which file should I choose?” helper.
- Side-loading an APK has real friction: “Install unknown apps”, security warnings, 69 MB. The page does not mention the Play Protect warning or give a short install-over/backup note.
- The APK install-over claim is risky once Play App Signing is involved (see 3.1).

### 3.8 Tester flow (`/test`)

- Strong parts: one page with group link, numbered steps, “What to try”, “What you get”, APK fallback, privacy/OneSignal/Vercel disclosure, footer links.
- **Outdated state:** status pill says “The closed test has not started yet”; copy assumes a waitlist (“Wait for the Play link. The test opens when 12 testers are ready.”); no direct Play opt-in link; “The Play test build is the same app as the APK above” is wrong if Play has 1.7.3 and APK is 1.7.2.
- **The 12-tester rule is stated in a way that may confuse:** Google Play requirements for new personal developer accounts expect 12 testers opted in and kept installed for 14 days; it does not mean the test cannot open until 12 people are ready. Confirm current Play Console wording and write the exact requirement.
- **No status/date/source of truth:** the status pill is hand-written HTML. If testers need an email/group request, state the expected wait; if the track is live, link `play.google.com/apps/testing/com.finance.splitup` (or the actual opt-in URL) with a clear note to use the same Google account as the phone.
- **No “what happens after 14 days” or “how to leave the test”**; no mention that installing a Play build and a GitHub APK together can require an uninstall/backup if signatures differ.
- The “What to try” list should match 1.7.3: same-name members, CNY, offline delete, backup restore, deep link to Settings/Personal Expenses, launch reveal/reduced motion. (Keep it short; testers will not do 15 steps.)

### 3.9 Bug report page (`/report`)

- Good: clear three-part structure, privacy warning, public-issue notice, `role=status` copy message, offline-friendly local form (no server), copy fallback.
- **`App version` placeholder is still `1.7.2 (28)`** (`landing/report/index.html` line 359); script only updates it at release time.
- **Validation is minimal:** `novalidate`; only “What happened” is checked in JS. “What I expected”, “Steps”, version and device are optional even though the page says to include them. Add `required`/hints or clearly mark optional fields, and set `aria-invalid`/error text next to the field.
- **No non-GitHub path:** users without a GitHub account can only copy the report; add a `mailto:` option or “Email the report” button. (The privacy page already lists email support.)
- **No way to attach the log file:** the app can share a log file, but the form only accepts pasted text. Either say “paste the log” clearly as now, or add a note about attaching the file in email/GitHub.
- **No prefill from the app:** the app's “Open the report page” could pass `version`, `device` and maybe a redacted log via query/hash if safe, or at least keep the user from retyping. Be careful: query strings can leak into analytics/browser history; prefer clipboard or local storage if implemented.
- **“Settings shows the version at the bottom of the page”** is broadly right (`SettingsScreen.kt` renders `BuildConfig.VERSION_NAME`/`VERSION_CODE` near the bottom), but say “at the bottom of Settings” to match what users see.
- Textarea/log styling is good; labels are explicit. Add `autocomplete="off"`/`spellcheck="false"` on the log field, and a short “your report is public” reminder next to the submit button (currently below the actions; still visible, could be stronger).
- No `required` attributes and no server-side validation is acceptable for a client-only GitHub link, but the UX should guide users before opening a half-empty issue.

### 3.10 FAQ

- Good coverage and plain answers; `<details>/<summary>` is keyboard-accessible and needs no JS.
- **Hard-coded version and size** in “Where can I download it?” and “Which Android version does it need?”; JSON-LD repeats them.
- **FAQ JSON-LD does not match the visible FAQ:** visible FAQ has 9 questions; JSON-LD has 7 (missing permissions, currencies, iOS). Structured data should mirror visible content.
- **Missing useful questions:** “Do I need an account?”, “Does it work in German?”, “Can I use it without Google Play?”, “How do I restore a backup / move to a new phone?”, “Is the Play build the same as the GitHub APK?”, “What happens when I switch from APK to Play?”.
- Answer to “How do I join the closed test?” still says “wait for the Play test link” and “test needs 12 testers for 14 days”; update with the real Play status/link.
- `FAQPage` schema and visible FAQ differ in wording; keep them generated from one source if possible.

### 3.11 Privacy, Terms and Account Deletion

- **Privacy page:** good detail on local-first storage, permissions, Firebase, OneSignal, Vercel Analytics, data rights and deletion. Problems:
  - Calls the solo developer a **“Data Protection Officer”**; no DPO is named/appointed. Use “privacy contact”.
  - Says **“encrypted database cloud sync”** — Firestore data is encrypted in transit and at rest by Google, but the app does not do end-to-end encryption of cloud content. Phrase carefully: “cloud sync over TLS/HTTPS; Google Firebase encrypts data at rest”.
  - Claims **“TLS 1.3”** as a blanket guarantee; say “TLS/HTTPS” unless TLS 1.3 is controlled and verified everywhere.
  - Says “Sensitive preference keys and local state are encrypted using … `EncryptedSharedPreferences`” — clarify that this applies to preferences/keys, not the entire Room database or every file. Receipt photos on-device are not described as encrypted.
  - Deletion paragraph mentions Firebase Cloud Firestore and group membership, but does not clearly list Auth account, Firebase Storage receipt photos, OneSignal subscription/privacy choice, Vercel analytics logs, or backup retention.
  - Wrong menu label (`Data Management & Backups` vs `Data & Backups`).
- **Terms page:** “Last Revised: October 2024” is stale for a 1.7.3 app; third-party trademark list does not mention every current service; arbitration clause has no governing jurisdiction/arbitration body/venue, which is vague for a global app; “brand name, split card logo mark, software code and user interface designs are protected by IP laws” conflicts slightly with the MIT-licensed code claim elsewhere. Clarify that the MIT licence covers code and brand/logo are not licensed for reuse.
- **Delete-account page:** useful and short, but subtitle “Google Play Developer Policy Compliance Portal” is internal/compliance language; it should read like a user page (“Delete your SplitUp account”). Menu path is wrong. It says credentials/cloud profile/backup records/group memberships are deleted from Firestore; Firebase Auth credentials are not in Firestore, and receipt photos in Storage are not mentioned. Add a “last updated” date and an explicit list of what is deleted/retained and the email-response timeline.
- **No language switch** for legal pages even though the app is German/English. At minimum add a German summary or translation for privacy/deletion; German is the main EU audience.

### 3.12 Accessibility

- No skip-to-content link on SplitUp pages.
- No `prefers-reduced-motion` rules; hover transforms and smooth scroll run regardless.
- No forced-colors/high-contrast adjustments for gradient text (`-webkit-text-fill-color: transparent`).
- Heading hierarchy is not clean on the home page (h1 → h3 cards; no h2 for features/release; FAQ summaries are not headings).
- Touch targets in mobile nav are under 44 px; nav may wrap.
- No custom `:focus-visible` styles on links/buttons (browser default focus ring remains, but it can be faint on dark backgrounds); inputs have focus outlines.
- Images have alt text, but several are generic (“Groups Screen”, “Dashboard Overview”); describe the value/result shown. Logo link accessible name repeats “SplitUp Logo SplitUp”.
- Color contrast of main text is generally good on the dark background; the gradient H1 span and low-opacity borders should be checked. Do not rely on color alone for the green/red balance meaning; add signs/labels where applicable.
- Report form lacks `aria-invalid`/`aria-describedby` for errors/hints; copy-feedback status is good.
- All external `target="_blank"` links do not consistently include `rel="noopener noreferrer"` (for example footer GitHub link on home/privacy).

### 3.13 Language

- Site is English only (`<html lang="en">`, no language switch, no `hreflang`) while the app UI and release notes emphasize German and English and euro examples. This is the biggest content gap for German testers. German is plausible because the developer is in Germany and the app has a complete German translation.
- Priorities: German home page, `/test`, `/report`, privacy summary and delete-account instructions; keep full legal text in both languages or add a clear “English is the authoritative version” note. Add `hreflang` and a persistent EN/DE switch that remembers locale.
- If full German is too much now, add a visible “This site is in English. The app speaks German and English.” note near the CTA and translate `/test` first (testers need it most).

### 3.14 Dark mode

- Site is dark-only (`--bg-main: #0B0F17`), while the app offers System / Light / Dark. That is an intentional brand look, but it ignores a visitor's light preference and native controls may render light unless `color-scheme: dark` is declared.
- Add a light theme (at least via `prefers-color-scheme: light`) or a small theme toggle; if staying dark-only, set `color-scheme: dark`, test form controls/scrollbars, and state the choice in the design system. Keep the OG card in the brand dark style; it still needs the new mark and copy.
- Check the dark background against screenshots: the light app screenshots sit in dark cards; that is fine, but a dark-mode screenshot pair would show the app's theme support.

### 3.15 Favicon, share image and SEO

- Favicon is SVG only (`logo.svg`), no PNG/ICO fallback or `apple-touch-icon`; no web app manifest. Add a favicon set from the new mark (`favicon.ico`, 32/180/192/512 PNG, maskable icon) and a simple manifest (optional install prompt not required).
- `/privacy`, `/terms`, `/delete-account` lack canonical and Open Graph/Twitter tags. Add them with page-specific titles/descriptions and an appropriate share image (the main OG card is acceptable, a legal-specific one is better).
- `og-card.png` is stale (old logo, old tagline, “Coming soon to Google Play”). `og:title` (“No awkward calculations. Just settled up.”) does not match the page H1; align the share card and meta with the current positioning and Play status.
- JSON-LD: `softwareVersion`, `fileSize`, `downloadUrl` stale; `FAQPage` incomplete; `author` is an Organization named “SplitUp” rather than the person/real brand; `priceCurrency` USD for a euro-first audience (price 0, so low risk, but make it consistent). Add `installUrl`/Play URL when live, `screenshot` URLs, `datePublished`/`dateModified` if available.
- `sitemap.xml` has no `lastmod`; `/invite` and `/user` redirect pages have no `noindex`; custom 404 page is missing.
- Site is fast, but fixing caching and self-hosting/splitting fonts would help repeat visits; don't prioritise it over stale-content fixes.

### 3.16 Social proof

- Current trust signals are “Open source · MIT License · No account needed” and the author line. There are no testimonials, user count, GitHub stars, Play rating, or tester progress.
- Do not invent social proof. Use real, checkable signals: GitHub repo link/licence, release date/version, “12 testers needed for Google Play” progress if you can state a real number, honest “new app, no ratings yet” or “tested on POCO F7” notes, and later real tester quotes once the closed test starts.
- Adding a GitHub “Star/Watch” link and a small “Built in public” note fits the open-source positioning and gives a real action for people who cannot test.

### 3.17 Missing pages / content

- No public `/changelog` page on SplitUp (Myusiq has one). The What's New card only shows 4 bullets from the GitHub release; a changelog page would help testers and returning users.
- No dedicated install/help page for APK vs Play, unknown sources, backup/restore, or switching devices. `/test` partially covers this; home FAQ should answer it.
- No “About / Contact” page; footer email and GitHub are enough, but a short author/portfolio link could build trust.

---

## 4. Ranked SplitUp improvements

### High priority (wrong, misleading or blocking the Play launch)

**H1. Fix every version, size and link from one source of truth.**
- **Reason:** The live site says 1.7.2 / 69.4 MB in HTML, meta, JSON-LD, FAQ, `/test` and `/report`; 1.7.3 is the current version (versionCode 29) and the Play bundle exists. Runtime fetching from GitHub Releases cannot show a Play-only 1.7.3 and silently falls back to stale 1.7.2. `sync_release_version.py` updates only some spots.
- **Concrete change:** Create a single `landing/site-data.json` (or generated JS) with `versionName`, `versionCode`, `apkUrl`, `apkSizeBytes`, `playTestingUrl`, `playStatus`, `releaseDate`. Generate/check all HTML at build/release time; extend `scripts/sync_release_version.py` or add a Vercel build step that fails if old versions/sizes remain. Remove hard-coded fallback text or ensure fallback uses the same current data. Update `landing/index.html`, `landing/test/index.html`, `landing/report/index.html`, meta/OG/Twitter/JSON-LD/FAQ/JSON.

**H2. Make the closed-test state truthful and add the Play path.**
- **Reason:** “The closed test has not started yet” is static on home and `/test`; the test group exists and the signed 1.7.3 AAB is built. Both pages tell testers to wait for a link, and `/test` promises the Play build is the same as the 1.7.2 APK.
- **Concrete change:** Add a real status value in site data (`waitlist`, `testing-open`, `production`) with a dated line. If the track is live, make “Join the closed test” link to the Play opt-in URL (with same-Google-account note) and keep the group as an optional help/announcement list. Rewrite `/test` steps around the actual track state and the 12-tester/14-day target. Remove/replace “same app as the APK above” and fix the install-over/signing copy (verify Play Console first).

**H3. Refresh the brand mark, screenshots and OG card.**
- **Reason:** The site logo, OG card and all five screenshots predate 1.7.3. They show the old mark, an `ALPHA` debug badge in Dashboard, old UI/data, and “Coming soon to Google Play”. This undermines trust in the first 5 seconds and on social shares.
- **Concrete change:** Export the new 160×52 shared mark for header/logo/favicon, new 1.7.3 release-build screenshots (no debug badge; light and dark; include receipt split, same-name balances or CNY, German locale), and a new 1200×630 OG card with the new mark and current headline/status. Update `landing/logo.svg`, `landing/og-card.png`, `landing/screenshots/*.webp` and all `alt` text.

**H4. Put Google Play/test conversion first in the page flow.**
- **Reason:** The hero and nav primary CTA is a 69 MB sideload APK, while the current goal is 12 Play testers. The Play ask is a large card below the hero, and no Play opt-in link is present.
- **Concrete change:** Primary hero/nav CTA = “Join the closed test” / “Get it on Google Play” when live; secondary = “Download APK (Android 8.0+, size)” with a small “Prefer the APK?” note. Move the Play progress asks to a compact strip below the hero (or after proof), not a big card before the two-line example. Add a QR code for the Play link on desktop.

**H5. Simplify the first screen and show the app immediately.**
- **Reason:** Sticky nav (3 buttons) + logo + two pills + H1 + two CTAs + 3 facts + 3 trust items crowd the first screen on mobile before any product visual. The value sentence is good; the delivery is noisy.
- **Concrete change:** Slim nav with 2–3 links and one CTA; one small status line (only if test status matters); H1 + one short paragraph; two CTAs; 3 compact facts. Two-column hero on desktop with a fresh phone screenshot or the two-line bill card on the right; single-column stack on mobile with the visual directly under the CTA. Remove duplicate pills and repeated test/size copy.

**H6. Correct legal/account claims and menu paths.**
- **Reason:** Privacy calls the developer a DPO, overstates “encrypted database cloud sync”/TLS 1.3, and omits/collapses Auth, Storage and OneSignal details. The deletion pages give the wrong menu label (`Data Management & Backups` vs `Data & Backups`) and misplace credentials in Firestore. Terms are dated October 2024.
- **Concrete change:** Rewrite privacy §4–6 with precise statements (TLS/HTTPS; Firebase Auth/Firestore/Storage; OneSignal; Vercel Analytics; no E2E cloud encryption; encrypted prefs only). Replace “DPO” with “privacy contact”. Fix the menu path on `/privacy` and `/delete-account`. Update `/terms` date, services/trademarks, IP/MIT wording and arbitration details. Add a last-updated date to `/delete-account`.

**H7. Add German.**
- **Reason:** The app is fully English/German, uses euro examples, and many testers are likely German; the site is English-only, including the tester steps and legal pages.
- **Concrete change:** Add `/de/` pages (or an in-page language toggle) for home, `/test`, `/report` and deletion instructions; add `hreflang` tags and a language switch in nav/footer. Keep legal pages bilingual or mark the English version as authoritative. At minimum, translate `/test` first.

### Medium priority (experience, trust and maintenance)

**M1. Replace duplicated inline CSS/JS with shared files.**
- **Reason:** Six pages repeat 8–52 KB of nearly identical CSS/nav/footer; every fix must be repeated and HTML cannot be cached separately from design assets (and static assets are currently `max-age=0`).
- **Concrete change:** Extract `base.css`, `landing.css`, `report.css`/small page scripts; shared header/footer partial or small build step; add `Cache-Control` long max-age + immutable for hashed static assets in `landing/vercel.json`; keep HTML revalidating; add `CSP`, `X-Content-Type-Options`, `Referrer-Policy`, `Permissions-Policy` headers. Self-host Plus Jakarta Sans or reduce weights; don't let Google Fonts block first paint.

**M2. Rework the screenshots section into proof, not a gallery.**
- **Reason:** Five tiny 5-column screenshots on desktop and 2-column on mobile are hard to read, start with the weakest screen, show old UI, and have no captions or enlarge action.
- **Concrete change:** Use 3–4 large feature blocks (split/settle, receipt scan, multi-currency, offline/privacy) with one large phone image each; add a lightbox or `<dialog>` for full-size images; keep lazy loading, width/height and WebP/AVIF. Put the Dashboard or split result near the hero, and move the full gallery to a secondary “All screenshots” strip.

**M3. Fix heading structure, focus, motion and touch targets.**
- **Reason:** No skip link; home h1 jumps to h3; touch targets under 44 px; no `prefers-reduced-motion`; forced-colors gradient issue; weak focus indicators; external links missing `rel`.
- **Concrete change:** Add skip link, proper h2 section titles, visible `:focus-visible` styles, 44 px minimum nav buttons, `@media (prefers-reduced-motion: reduce)` to disable transforms/smooth scroll/transitions, forced-colors fallback for gradient text, `aria-current` on nav if applicable, and `rel="noopener noreferrer"` on every `target="_blank"`. Check contrast and form error states.

**M4. Add real trust signals instead of more claims.**
- **Reason:** No social proof at all; “open source” is written but GitHub is only in the footer on home; no tester count/progress.
- **Concrete change:** Add a compact trust row near the hero/footer with real links: GitHub repo/licence, latest release, author GitHub/contact. Show real tester progress only if tracked (“X of 12 testers joined”); never use invented counts/ratings. After testing, add a few real quotes/review snippets.

**M5. Refresh `/test` content and make it a real onboarding checklist.**
- **Reason:** Current “What to try” and status assume 1.7.2/waitlist; testers need the exact Play steps and what is new in 1.7.3.
- **Concrete change:** Status + direct Play link first; 3 steps to join; “What to test in 1.7.3” (same-name balances, CNY, offline delete, backup restore, Settings deep link, launch animation/reduced motion); what to send back (phone model, Android version, app version); how to leave; backup warning before switching between Play/APK; direct “Report a bug” link.

**M6. Improve `/report` usability and accessibility.**
- **Reason:** Only one field is required in JS, no non-GitHub path, no attach option, no field-level errors, stale placeholder.
- **Concrete change:** Update placeholder from site data; require “What happened”, version, device (or mark expected/steps clearly optional); add field-level error text/`aria-invalid`; add “Email the report” mailto option next to GitHub issue/copy; mention how to attach the app log in email; keep the public-issue and privacy warnings next to actions; `spellcheck="false"` on log.

**M7. Update FAQ structure and schema.**
- **Reason:** Version/size hard-coded; structured data has 7 of 9 questions; missing account/German/Play-vs-APK questions.
- **Concrete change:** Generate FAQ answers from site data/release notes; add missing questions; keep visible FAQ and FAQPage JSON-LD in sync; add a “Short version” privacy summary at top of `/privacy` and link to deletion page.

**M8. Add dark/light support or make dark-only intentional and accessible.**
- **Reason:** App supports System/Light/Dark; site forces dark; native controls can render light; users may read on light-preference devices.
- **Concrete change:** Add `color-scheme: dark` immediately; add `@media (prefers-color-scheme: light)` palette or a small toggle (persist in localStorage, default to system). If keeping dark-only, add a light-mode OG/brand note and verify form controls/scrollbars.

**M9. Fix SEO/share gaps on secondary pages and redirects.**
- **Reason:** `/privacy`, `/terms`, `/delete-account` have no canonical/OG/Twitter; `/invite` and `/user` are JS-only redirects that can be indexed; no PNG icons/apple-touch/manifest; no custom 404.
- **Concrete change:** Shared head component with canonical/OG/Twitter per page; add `noindex` to redirect pages; add favicon set + `apple-touch-icon` + manifest; add custom 404; add `lastmod` to sitemap; update JSON-LD (softwareVersion/fileSize/downloadUrl/FAQ/author) and add Play `installUrl` when live.

**M10. Add a public changelog page.**
- **Reason:** Only four bullets appear on home; testers and returning users cannot see full history on the site; repo CHANGELOG is markdown on GitHub.
- **Concrete change:** Generate `/changelog` from `CHANGELOG.md` at build time (like Myusiq/SR Flasher), include current release notes and dates; link from What's New and footer.

**M11. Add an install/“which file?” help section.**
- **Reason:** Users must choose between Play closed test and GitHub APK; signing/install-over issues are currently misdescribed.
- **Concrete change:** Short comparison card: Play closed test (recommended; needs Google account/Play Store; automatic updates; same signing by Google) vs GitHub APK (sideload; unknown apps warning; manual update; keep backup/cloud sync before switching). Include uninstall/backup warning if signatures differ.

### Low priority (polish and growth)

**L1. Tighten copy and remove internal details.**
- **Reason:** “Smart”, “Live Currency Conversion”, “text lives in one place per language”, and repeated size/status lines read less human than the rest.
- **Concrete change:** Use benefit-led, specific labels: “Split bills fairly”, “Scan a receipt”, “Multi-currency”, “Offline by default”. Remove implementation notes from What's New; keep release bullets user-facing. Be consistent with licence/license spelling and punctuation.

**L2. Add quick facts/table for scanners.**
- **Reason:** Visitors and AI/search summaries benefit from a compact facts block.
- **Concrete change:** Add a short “SplitUp at a glance” table: Android 8.0+, size, version, languages (English/German), price (free, no ads/IAP), local-first, optional Google sign-in sync, MIT licence, latest release date.

**L3. QR code and copy-link helpers.**
- **Reason:** Most visitors arrive on desktop; switching to the phone for Play/test/APK is friction.
- **Concrete change:** Add a QR code for the Play opt-in URL (and optionally the page URL) in the hero/Play section; add “Copy link” for invite/Play links where useful.

**L4. Improve invite/user redirect pages.**
- **Reason:** JS redirects are fast but fragile without JS/with slow loads; no `noindex`/canonical.
- **Concrete change:** Add `<meta name="robots" content="noindex">`, canonical to `/`, and a visible direct link; keep redirect for app links. Consider Vercel redirects if query preservation is not needed.

**L5. Add release verification and open-source links.**
- **Reason:** APK downloaders care about signature/hash and source authenticity.
- **Concrete change:** Link `CHANGELOG.md`, `LICENSE`, GitHub releases and the repo from home/footer; add SHA-256 of the APK near the download helper (generated at release), and note the release signing certificate fingerprint if useful.

**L6. Add an author/portfolio touch.**
- **Reason:** A one-person open-source app benefits from a real face/name and cross-links; trust increases.
- **Concrete change:** Add a small “Made by Sreejith Rajagopalan” footer with GitHub/portfolio/other apps (Myusiq, SR Flasher) links; keep it subtle and not a promo wall.

**L7. Add a custom 404 page and gentle scroll/reveal motion.**
- **Reason:** Default Vercel 404 sends users nowhere; a little motion can guide the eye if accessible.
- **Concrete change:** Reuse shared nav/footer in `landing/404.html` (cleanUrls), link home/test/report. Any reveal animation must respect reduced motion and stay subtle (site already works without JS).

**L8. Add a short “What’s new” date/status and Play release notes link.**
- **Reason:** “Latest Release” tag has no date; testers need to know how fresh it is.
- **Concrete change:** Show `v1.7.3 · 16 Dec 2026` and link to `/changelog` and the Play listing when live; let release notes be hand-written user copy, not raw changelog implementation bullets.

---

## 5. Revamp proposal — new SplitUp landing page

### Main idea

**“See the split, then join the test.”** One clear story: SplitUp splits shared bills fairly and privately on Android; the fastest way in is the Google Play closed test; the APK is still there for people who do not want to wait. The page should look like the 1.7.3 app (new shared mark, launch-seam energy, light/dark-friendly screenshots) and should be built from one data file so the version and Play status cannot go stale.

### Target structure (desktop and mobile)

1. **Slim sticky header**
   - Left: new SplitUp mark + wordmark.
   - Center/right: `How it works`, `Screenshots`, `Privacy`, `Testers` (anchor links; collapse to a simple menu on mobile).
   - One primary CTA: `Join the closed test` (or `Get it on Google Play` when live). APK link moves into the hero as secondary.
   - No three-button nav; 44 px minimum targets.

2. **Hero (two columns on desktop, stack on mobile)**
   - Left:
     - Small line: `Free · Open source · Android 8.0+` (one line, no stacked pills).
     - H1: **“Split a shared bill. See who owes what.”** (keep; it works).
     - Sub: “Make a group, add a bill or scan a receipt, and each person sees one clear list of who pays whom. Local-first and offline by default.”
     - Primary: `Join the closed test` / `Get it on Google Play` (status-aware) + secondary `Download APK (v1.7.3, xx MB)`.
     - Microcopy: `Free, no ads, no account needed for local use · Optional sync with your Google account`.
   - Right: fresh phone mockup or framed screenshot from the 1.7.3 release build, ideally showing a split result/receipt scan; overlay the “Anita → Sreejith €30” example as a small card if it does not clutter.
   - Do not put the Play ask above the fold as a huge card; use a slim status strip below the hero only when it adds real information.

3. **Play/test strip (conditional)**
   - If testing is open: `Closed test is live · 12 testers needed for 14 days` + `Join with your Google account` + direct Play opt-in link + `Need help?` link to `/test`.
   - If waiting: `Closed test opens soon · Join the tester group` with the group link and a one-line explanation of the 12-testers/14-days rule. Keep it compact and dated.

4. **Two-line proof**
   - Move “A shared bill, in two lines” directly under the hero (before feature cards). Keep the dinner example, add the next state (“Anita pays → her line goes to 0”) and a tiny “works offline; sync is optional” line.
   - Optionally make it a tiny interactive widget (split €90 three ways) with a plain fallback; no heavy JS.

5. **What you get (4 benefit blocks, not tiny cards)**
   - **Split fairly:** equal, custom, or per-item from a receipt; same-name members stay separate. Fresh screenshot.
   - **Scan a receipt:** on-device OCR, edit items, assign who shared what. Fresh receipt screenshot.
   - **Multi-currency:** live rates when online, offline fallback, a fixed rate per expense. Fresh currency screenshot (include CNY if possible).
   - **Private and offline:** data stays on phone; optional Google sync; no ads/no tracking. Dark-mode screenshot or privacy illustration.
   - Use benefit-first headings; keep technical details in a small expandable note if needed.

6. **How it works (3 steps)**
   - Create a group → Add or scan a bill → Settle up (fewest transfers).
   - 3 columns with numbered steps and one small image/icon each; keep it short; this can replace the separate “How it works” and “App Screenshots” duplication.

7. **What’s new in 1.7.3**
   - Compact release card with date, 4 user-facing bullets, link to `/changelog` and GitHub release.
   - Remove the “Latest Release” pill from hero; this is the right home for release info.

8. **Privacy by default band**
   - One short statement: local-first storage, optional sync with Google sign-in, receipt photos uploaded only when sync is on, no ads, no data sale; permissions are optional. Link to `/privacy` and `/delete-account`.
   - Keep the OneSignal/Vercel Analytics line in this section/footer, not repeated in every paragraph.

9. **Screenshots (secondary)**
   - 4–6 large screenshots in a horizontal scroll/grid with lightbox, including light/dark and German UI if space allows. Captions describe the result, not the screen name.

10. **FAQ**
    - Keep 8–10 useful questions: free?, Android version?, account needed?, German?, how to join Play test?, APK vs Play?, data leave phone?, receipt internet?, currencies?, bug report?, iOS?
    - Answers generated/checked with current version and Play status.

11. **Final CTA + footer**
    - Repeat one primary Play/test CTA and one secondary APK link; a short “Help SplitUp reach Google Play” note if testing is still open.
    - Footer: author, email, GitHub, `/report`, `/privacy`, `/terms`, `/delete-account`, language switch (EN/DE), “Built with Jetpack Compose · MIT”.

### Visual and content system

- Use the new 160×52 blue/green mark and the app's launch seam motif as the hero/OG visual; keep the dark navy base with blue/cyan/green accents, but add a light palette or a theme toggle.
- Typography: keep Plus Jakarta Sans if it stays fast (self-host/subset or reduce weights) or switch to a variable font; define a type scale and spacing tokens.
- One shared CSS file + shared header/footer; no per-page palette copies.
- New OG card: new mark, H1 “Split a shared bill. See who owes what.”, “Free on Android · Open source · Google Play closed test” (or “Coming to Google Play” only while actually true), 1200×630.
- Copy rules: start with the user's result, then the feature; no “real-time” unless guaranteed; no internal data/implementation notes; one fact once; use “licence/license” consistently.
- Accessibility baseline: skip link, h2 sections, 44 px targets, visible focus, reduced motion, forced-colors fallback, contrast check, form errors, meaningful alt text.
- Data flow: `site-data.json` generated from `app/build.gradle.kts` + release assets + Play status; update `landing/og-card.png`/`logo.svg`/screenshots on release; extend or replace `scripts/sync_release_version.py` to update or verify all pages and fail on stale strings. Do not depend on a client-side GitHub fetch for critical version/status facts (or keep it only as progressive enhancement with current fallback).

### Subpage changes

- **`/test`:** status-aware hero, direct Play opt-in when live, 3 join steps, 1.7.3 test checklist, backup/switching warning, “what you get” and privacy in one card, report link. Remove waitlist assumptions if live. Generate version/size from site data.
- **`/report`:** keep structure; update placeholder from site data; require key fields; add email fallback and field-level errors; add `aria-invalid`/hints; note that the log is pasted/attached as the app provides; test with keyboard and screen reader.
- **Legal pages:** shared minimal nav/footer, canonical/OG, last revised date, plain-language summary at top, correct menu paths, exact deletion/data list, contact instead of DPO, TLS/encryption wording, updated Terms. Add German or German summaries.
- **Changelog:** add `/changelog` generated from `CHANGELOG.md` (user-facing bullets only) and link it.
- **404:** simple branded page with links home/test/report.

### Suggested order of work

1. P0 (before sharing the site/Play link): version/size/link data, Play status and `/test` truth, old logo/screenshots/OG, legal path/DPO/deletion corrections, “same as APK/installs over” correction.
2. P1 (launch polish): hero/CTA restructure, two-line proof and fresh screenshots above the fold, shared CSS/data pipeline, accessibility basics, German `/test` and home.
3. P2: light/dark theme, changelog page, FAQ/schema cleanup, SEO/caching/security headers, cross-site polish.

---

## 6. Myusiq website review

**What works**

- Live site is on v1.9.1 and the hero immediately says what it is; the release banner has a short mobile variant and a close button (persisted in `localStorage`).
- Strong web fundamentals: title/description, canonical, OG/Twitter, 1200×630 OG banner, manifest, SVG favicon + 180×180 apple-touch icon, theme-color, `SoftwareApplication` JSON-LD, `robots.txt`, `sitemap.xml`, custom 404, privacy/report/changelog pages.
- Accessibility is ahead of the other two sites: skip link, `aria-label`s, visible `focus-visible` rules, `prefers-reduced-motion`, mobile menu with `aria-expanded`/`aria-controls`, and a theme toggle with light/dark palettes.
- Good content depth: 12 screenshots in a tabbed gallery, feature cards, FAQ with 10 real questions, download section with phone APK and Wear OS APK links, and direct v1.9.1 asset links.
- Honest support copy: explains microphone permission, unknown sources, offline behaviour, what the app does not do, and updating.

**Weak points and ranked improvements**

*High*
- **H1 — Positioning headline is for enthusiasts, not first-time visitors.** “The Music Player Built for Audiophiles & Privacy Purists” uses jargon and takes a second read; “Experience studio-grade audio …” repeats it. **Change:** lead with the result: “Play your own music. No ads, no account, no internet.” Move audiophile proof (10-band EQ, parametric EQ, lossless, Wear OS) to support bullets; keep the privacy promise in the subline.
- **H2 — Release banner competes with the hero.** A full-width emoji-heavy banner plus scroll progress bar plus nav pushes the hero down. **Change:** reduce to one slim line (“v1.9.1 is out — sideload updates in place”) or fold into a “What's new” section; remove emojis from headings/cards where they add noise; keep the close button and persisted dismissal.
- **H3 — Download path is split and lacks verification data.** Top/hero “Get APK” goes to the releases list while the download section has the direct v1.9.1 asset; sideloaders need size/version/checksum. **Change:** point all primary “Download APK” buttons to the direct latest phone APK; add `v1.9.1 · 12.8 MB · Android 8.0+` and a separate Wear OS APK link; publish SHA-256 and signing certificate/fingerprint next to the download; explain why there is no Play listing or link the Play listing if one exists.
- **H4 — Sideload trust gap.** “Why install unknown apps?” is answered, but there is no signature/hash or VirusTotal/GitHub verification path. **Change:** add a short “Verify your download” block (SHA-256, GitHub release assets, expected package/signing cert) and a link to privacy/security; explain the two build channels in plain words.

*Medium*
- **M1 — Marketing fluff and long feature cards.** “Crafted for Excellence”, “Designed with Discerning Audio Detail”, “Engineered for…” can be replaced with plain benefits and concrete numbers. **Change:** rewrite top 3 cards as outcomes; move deep technical lists into `<details>` or feature tables.
- **M2 — Language gap.** Site is English-only (`lang="en"`), while the banner says “Every screen is translated”. If the app ships several languages, add a site language selector or a clear “App languages: …” line and translate at least the hero/download/FAQ. Add `hreflang` if translated.
- **M3 — No social proof.** No GitHub stars/downloads/user quotes. **Change:** add real repo signals (stars/releases), maybe a few real user quotes later; do not invent usage numbers.
- **M4 — Long single page.** Banner + hero + 12 tabs + features + FAQ + CTA; on mobile that is a lot. **Change:** make the gallery a horizontal scroll or compact 2-column grid; add sticky in-page nav; keep hero/CTA repeated once near FAQ; check mobile menu focus handling.
- **M5 — FAQ schema/links.** SoftwareApplication schema exists, but verify FAQPage schema matches the 10 visible questions; add FAQ schema if missing, add `image`/`screenshot` entries and `downloadUrl`/`installUrl` as appropriate. Privacy link is in the footer; make it visible near the download/support section too.
- **M6 — Font/caching performance.** Two Google Fonts families (Space Grotesk + Syne) are requested externally; style.css/main.js are cached with max-age=0 like SplitUp. **Change:** self-host or subset fonts, set long cache for static assets, keep HTML revalidating; check images have width/height and lazy loading (screenshot files are 60–110 KB WebP, reasonable).

*Low*
- Default theme is `dark` in `main.js` rather than the system preference; default to `prefers-color-scheme` on first visit and remember the toggle.
- Add an author/portfolio/about link and cross-links to SplitUp/SR Flasher if appropriate.
- Add `FAQPage`/`SoftwareApplication` validation, release date/version date, and a visible changelog excerpt on the home page.
- Support path mixes Telegram group and GitHub issues; add an email/contact or Discord/GitHub Discussions option for people without Telegram.
- Add `lastmod` to sitemap and confirm the 404 page is noindex/linked.

**Revamp idea for Myusiq:** keep the strong visual theme, but split the page into a clean hero (“Your music, offline and ad-free” + direct APK + “What's inside”), a compact feature grid, a screenshot gallery with fewer initial tabs, trust/verification block, FAQ, and one download CTA. The site is close; this is a polish/positioning revamp, not a rebuild.

---

## 7. SR Flasher website review

**What works**

- Best niche headline: “Stop typing fastboot commands. Start one-tapping ROMs.” The first screen says who it is for (A/B Android devices), what it does (payload flashing, guided two-stage, rescue tools), and Windows/open-source/licence.
- Honest technical copy: “Real talk” risks, EDL 9008 limit, verified vs should-work device list, unsigned exe/SmartScreen FAQ, no telemetry, no fake claims.
- Real proof: five labelled screenshots from a POCO F7 session; changelog generated from `CHANGELOG.md`; direct stable release download link.
- Good basics: `prefers-reduced-motion`, lazy-loaded screenshots, no analytics/trackers, no external fonts, HSTS, mobile layout/media queries, MIT + third-party notices.

**Weak points and ranked improvements**

*High*
- **H1 — No social/SEO metadata.** Live HTML has no Open Graph, Twitter card, canonical, JSON-LD, `robots.txt` or `sitemap.xml`; sharing the link gives a bare preview and search engines get no structured app data. **Change:** add OG/Twitter/canonical, 1200×630 OG image, SoftwareApplication JSON-LD (name, Windows OS, version 1.3.1, downloadUrl, license, screenshot), `robots.txt` + `sitemap.xml`, and `lastmod`.
- **H2 — No privacy/security page and no download verification.** “100% local, no telemetry” is a strong trust claim but not documented on its own page; the exe is unsigned and the FAQ mentions SmartScreen, yet there is no SHA-256/checksum or release verification guidance near the download. **Change:** add `/privacy` (what the app does: optional GitHub release check, no accounts/telemetry; what the website logs: none) and a “Verify your download” block (v1.3.1, size, SHA-256, GitHub release link, VirusTotal/checksum file). Publish a `SHA256SUMS` asset with each release.
- **H3 — Download CTA lacks key facts.** The button says “Download — one exe, no install”; Windows 10/11 and .NET 4.8 appear nearby, but file size, version, release date and checksum are absent at the decision point. **Change:** show `v1.3.1 · xx MB · Windows 10/11 · no install` under the hero CTA; add “View all releases” and “How to verify” links; consider a short “Before you flash” checklist (unlock wipes data, backup, battery, cable, drivers) above or below the CTA.
- **H4 — Single-page ceiling.** All docs exist in the GitHub repo (`docs/getting-started.md`, `troubleshooting.md`, `releasing.md`, `gap-analysis.md`) but the website has no dedicated quick-start, device-support or rescue-limits pages; only the FAQ and one page. **Change:** add a “Docs / Quick start” anchor or `/docs` page, a clear compatibility table (verified POCO F7 / other A/B “should work” / unsupported locked/EDL cases), and a “Rescue limits” summary. Keep the landing page short.

*Medium*
- **M1 — Site is dark-only while the app has Dark/Light/OLED/Auto.** If keeping the dark site, say so; better, add `prefers-color-scheme`/theme switch and verify contrast for light mode. At minimum add `color-scheme: dark` and a light theme-color when light.
- **M2 — Heavy PNG screenshots.** Assets are PNG: `logo.png` 174 KB, `device-tab.png` 137 KB, `additional-tab.png` 100 KB, `settings-tab.png` 95 KB, `rom-tab.png` 81 KB, `logs-tab.png` 75 KB (about 640 KB). Lazy loading is present; convert screenshots to WebP/AVIF, keep PNG only for favicon/apple-touch, and add width/height to prevent layout shift. 
- **M3 — Changelog density.** The generated changelog is long and includes implementation wording (ILRepack, sidecar, SHA-256, specific internals); technical users like it, but it pushes FAQ/download far down. **Change:** show current version + 4–6 top bullets with “Full changelog” link; rewrite generated bullet fragments as complete user sentences; include release dates.
- **M4 — Accessibility checks.** There are only two `aria-label`s and no skip link or visible focus styles; verify the mobile menu has `aria-expanded`/`aria-controls` and keyboard support, heading order, and 44 px targets. Add focus-visible styles and a skip link; keep the existing reduced-motion support.
- **M5 — Social proof/contact.** Only “verified on POCO F7” and issues link; add real GitHub stars/release downloads/community reports if available, and a visible contact/security link (GitHub issues or email). A portfolio/author link would fit the footer.
- **M6 — SEO/copy details.** Title/description are good; no “last updated” date, no canonical; add per-section anchor links and meta description with version/platform; add FAQPage schema matching the visible Q&A; check the mobile menu text/logo duplication.

*Low*
- Add 192/512/maskable icons and `manifest.webmanifest`; add SVG favicon alongside PNG; add `apple-touch-icon` (256 PNG is used).
- Add an “Also by Sreejith” footer (Myusiq, SplitUp) and a `SECURITY.md`/responsible-disclosure link.
- Add a short “What happens on first run” walkthrough (connect, mode, file, flash, extras, finish) with the six-step trail already shown in the page; this is a great visual, make it more prominent.
- Add OS/arch requirements table, driver links, common fastboot error examples, and a “Download latest release” source link in the FAQ.

**Revamp idea for SR Flasher:** keep the one-page layout and strong voice, but turn it into a **“trust and proof” page**: hero with version/size/checksum CTA, six-step flow graphic, real screenshots, compatibility/limits table, short changelog, install/security verification, FAQ, final download. Add the missing metadata/robots/sitemap/privacy/docs layers. It does not need a visual rebuild; its copy and honesty are its strength.

---

## 8. Across all three sites

1. **One release-data pipeline per site.** SplitUp is stale; Myusiq already has a GitHub-driven release update and a version banner; SR Flasher has `sync-version.ps1` and a generated changelog. Standardise on build-time data files (version, versionCode, size, hashes, release URL, platform requirements, last updated) and fail the build when hard-coded old values remain. Do not rely on client-side API calls for facts.
2. **Trust block on every site.** Show licence, repo, release link, privacy link, contact path, and verification details (SHA-256/signing cert for binaries) next to each download. SplitUp should link the APK signature/checksum; Myusiq should add checksums/cert; SR Flasher should add SHA-256 and a privacy page.
3. **Shared asset quality and performance.** Generate WebP/AVIF screenshots, set width/height + lazy loading, add cache headers for static assets, self-host/subset fonts, and add a complete favicon/apple-touch/manifest/OG set on all three. Add CSP/referrer/permissions headers.
4. **Shared accessibility baseline.** Skip link, semantic headings, `:focus-visible`, 44 px targets, `prefers-reduced-motion`, forced-colors fallback, reduced-motion status, form error association, and alt text that describes the result. Myusiq is furthest ahead; SR Flasher needs focus/menu checks; SplitUp needs skip link, headings, touch targets and reduced motion.
5. **Cross-links and author identity.** Add a small consistent footer across the three (Sreejith Rajagopalan · GitHub · other apps · privacy/contact). It helps discovery and makes the portfolio feel coherent without forcing the three brands into one visual style.
6. **Language:** SplitUp needs German first because its app is German/English and the Play test is local; Myusiq should either add a language switch or state the app's languages; SR Flasher can stay English for now but add a translation-ready structure if needed.
7. **Priority order:** SplitUp P0/P1 first (Play launch), then SR Flasher trust/SEO downloads, then Myusiq copy/positioning polish. Do not redesign all three at once before the SplitUp Play launch.

---

## 9. Obvious quick fixes (short checklist)

- [ ] Update every SplitUp version reference to `1.7.3 (29)` and every size/link reference from one data source: meta, OG/Twitter, JSON-LD, hero, play teaser, What's New, FAQ, footer, `/test`, `/report` placeholder (`1.7.3 (29)`).
- [ ] Replace the static “The closed test has not started yet” with the real Play status; add the Play opt-in link to home and `/test` when live; rewrite `/test` steps around the actual track state.
- [ ] Fix the Play-vs-APK claim: verify Play App Signing; stop saying the Play build is the same as the APK above / installs over it if signatures differ; add backup/cloud-sync warning before switching.
- [ ] Replace `landing/logo.svg`, `landing/og-card.png` and all `landing/screenshots/*.webp` with the new 1.7.3 mark and release-build screenshots (no `ALPHA` badge; include light/dark/German/receipt).
- [ ] Correct `Settings > Data Management & Backups` to `Settings → Data & Backups` on `/privacy` and `/delete-account`.
- [ ] Privacy: replace “Data Protection Officer” with “privacy contact”; soften “encrypted database cloud sync” and blanket “TLS 1.3” to accurate TLS/HTTPS + Firebase at-rest statements; list Auth/Firestore/Storage/OneSignal and receipt photos clearly.
- [ ] Terms: update `Last Revised` (currently October 2024), third-party list and IP/MIT wording; add a date to `/delete-account`.
- [ ] Fix “Real-time exchange rates” to “Live exchange rates with offline fallback”.
- [ ] Add canonical/OG/Twitter to `/privacy`, `/terms`, `/delete-account`; add `noindex` to `/invite` and `/user`; add custom 404.
- [ ] Add PNG favicon/apple-touch icon/manifest from the new mark; update OG/Twitter titles and descriptions to match the hero and current Play status.
- [ ] Add skip links, proper h2 section headings, `prefers-reduced-motion`, `color-scheme: dark` and `rel="noopener noreferrer"` on all `target="_blank"` links.
- [ ] Expand `scripts/sync_release_version.py` (or replace with a build check) to cover sizes, meta, JSON-LD FAQ, `/test` status/size and `og-card.png`/screenshots, and fail on stale strings.
- [ ] Set long cache headers for static images/logo/OG/fonts; move shared CSS out of inline `<style>`; self-host/subset Plus Jakarta Sans.
- [ ] Myusiq: link all “Download APK” buttons to the direct latest APK, add SHA-256/signing cert + size/version near CTA, simplify the hero headline and release banner.
- [ ] SR Flasher: add OG/Twitter/canonical/sitemap/robots, a privacy page, SHA-256/size/version at the download CTA, WebP screenshots, skip link/focus/mobile-menu aria checks.
- [ ] Add a real, checkable trust row and links to repo/licence/changelog on home; no invented testimonials or download counts.
