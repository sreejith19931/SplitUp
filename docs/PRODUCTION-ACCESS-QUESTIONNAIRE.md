# SplitUp — Production Access Questionnaire Pack (copy-paste)

Assembled 25 Dec 2026 from the repo for the Play Console production-access
application. App: **SplitUp**, package \`com.finance.splitup\`, versionName
1.7.6 (versionCode 32), targetSdk 37, minSdk 26 (Android 8.0+).

> ⚠️ **Process note:** since 13 Nov 2023, new personal developer accounts must
> run a closed test with **at least 12 testers opted in for at least 14 days**
> before production access can be requested. If you have not completed that,
> Play Console will reject the request automatically — check
> Dashboard → a closed testing track shows ≥12 testers and 14+ days elapsed
> before applying. (Your 1.7.3 closed test went live 17 Dec 2026, so day 14
> lands around 31 Dec 2026 if the same track and testers were kept.)

---

## 1. App identity (paste wherever asked)

| Field | Value |
|---|---|
| App name | SplitUp: Bill & Expense Splitter |
| Package name | com.finance.splitup |
| Developer / publisher | Sreejith Rajagopalan (individual, one-person open-source project) |
| Contact email | sreejith19931@gmail.com |
| Website | https://splitupfin.vercel.app |
| Privacy policy URL | https://splitupfin.vercel.app/privacy |
| Terms of Service URL | https://splitupfin.vercel.app/terms |
| Account deletion page | https://splitupfin.vercel.app/delete-account |
| Source code | https://github.com/sreejith19931/SplitUp |
| Category | Finance |
| Content rating target audience | 18+ only, not directed at children |
| Price | Free. No ads, no in-app purchases, no subscriptions sold through the app. |

**Short description (80 chars):**
Split bills with friends, track shared group expenses, and manage budgets.

**Developer bio — recommended option (FinTech-focused):**
Welcome to SplitUp! We are passionate developers dedicated to building
intuitive, high-performance financial tools that take the friction out of
shared expenses. Our mission is to make group bill splitting, budgeting, and
financial tracking effortless, transparent, and secure for everyone. Built
with modern Android architecture and a privacy-first approach, SplitUp
empowers you to take control of your shared finances with confidence.

---

## 2. The production-access questionnaire — suggested answers

Play Console asks these under **Dashboard → Production access** (and mirrors
some in Policy → App content). Use the wording below, adjusted to your voice
but keep the facts identical.

### Q: Why do you want to move your app to production?
> SplitUp is a free, open-source expense-splitting and budgeting app I built
> and maintain solo. The closed test (12+ testers, since 17 December 2026)
> found and fixed several real bugs — same-name group members, currency
> handling, offline deletes, sync failures, and confirmation dialogs — all
> verified on physical devices. I am requesting production access so the app
> can reach a general audience, gather broader feedback, and complete the
> public launch. The app is local-first: it works fully offline without an
> account, and cloud sync is optional.

### Q: What was learned from closed testing?
> - Closed testers exercised group creation, expense splitting, settlements,
>   receipt scanning, multi-currency expenses and offline use.
> - Testing surfaced sync edge cases (stale "not yet uploaded" counts,
>   offline edits lost on sign-out, a failed push skipping the pull). All
>   were fixed, covered by 550+ unit tests, and re-verified on a POCO F7
>   (Android 17) on 25 December 2026.
> - Privacy feedback confirmed the disclosure-first design works: contacts,
>   camera and notification-access prompts all show an explanation before the
>   Android permission dialog, and testers reported no confusion.

### Q: How will you maintain/support the app in production?
> I maintain SplitUp alone and release from main on GitHub
> (github.com/sreejith19931/SplitUp). Bug reports come through the in-app
> reporter and GitHub issues; security reports go to a private channel
> (sreejith19931@gmail.com / GitHub private advisories) with a 7-day
> acknowledgement target. Fixes ship as new versionCodes through the closed
> track first, then production. Account/data deletion requests are handled
> in-app instantly and by email within 30 days.

### Q: Describe your testing process
> - 550+ automated unit tests plus Firestore/Storage rules tests on the
>   emulator, run in CI on every push.
> - Manual device QA on a POCO F7 (Android 17) for every release: install,
>   data-preservation upgrades, group/expense/settlement flows, offline and
>   sync behaviour, rotation, large fonts, dark/light themes.
> - Release builds are signed with the release key and verified
>   (certificate fingerprint checked) before upload.

### Q: Data collection and privacy (tie to Data Safety)
> SplitUp is local-first. Expenses stay on the device unless the user signs
> in and turns on cloud sync. When sync is on, account email, user ID,
> expenses/groups, and receipt photos (only with sync) go to Google Firebase
> over HTTPS/TLS. Push notifications use OneSignal (user ID + token + the
> notification text). Contacts are read on-device only to find registered
> users; the contact list is never uploaded. No location, phone, SMS, or
> financial-account data is collected. No crash reporting SDK uploads logs;
> the in-app bug report is user-initiated and redacted. Data is never sold,
> and there are no ads. Full details: https://splitupfin.vercel.app/privacy

### Q: Permissions justification (paste per permission if asked)
- **INTERNET** — cloud sync, sign-in, push, exchange rates.
- **CAMERA** — scanning paper receipts; OCR runs on-device (ML Kit). A
  disclosure dialog is shown before the system prompt. Camera feature is
  declared \`required=false\` so camera-less devices can still install.
- **READ_CONTACTS** — on-device only, to find which contacts already use
  SplitUp. Never uploaded as a list. Disclosure shown first; core features
  work without it.
- **POST_NOTIFICATIONS** — optional push alerts (approvals, reminders),
  requested at runtime after sign-in.
- **BIND_NOTIFICATION_LISTENER_SERVICE** (Notification Listener) — optional,
  OFF by default. Parses amounts from bank/wallet payment notifications
  **in memory on the device** to suggest expenses. Notification content is
  never stored, logged, or transmitted. A prominent disclosure dialog is
  shown in-app before the system permission screen, and approval for a
  completed prompt was phone-tested.

### Q: Ads / monetisation
> No ads. No in-app purchases. The app contains no advertising SDK and no
> Play Billing integration. It is free and open source.

### Q: Target audience / children
> Ages 18 and over. SplitUp is a personal-finance app (shared bills, budgets,
> settlements) and is not directed at children under 13 (or 16 in the EU).
> Answer "not designed for children / not in the Designed for Families
> programme".

### Q: Financial features declaration
> SplitUp is a personal expense tracker and bill splitter. It holds no
> money, offers no loans, credit, banking, payments processing, or
> cryptocurrency features, and never asks for bank credentials. When a user
> taps a payment link, their chosen payment app opens — SplitUp does not
> process, hold, or transfer funds.

### Q: Content / user-generated content
> Users create their own expenses, groups and notes, visible only to group
> members they invite. There is no public feed, no messaging between
> strangers, and no content discovery. Report/abuse handling is via the
> in-app bug report and sreejith19931@gmail.com.

---

## 3. App access instructions for reviewers (Policy → App content → App access)

Set to **"All or some functionality is restricted"** and paste:

> Reviewers have two ways to test SplitUp:
>
> **Option 1 — Guest mode (no credentials needed):** launch the app and tap
> "Try SplitUp as Guest" on the welcome/onboarding screen. All core
> features work locally: personal expenses, budgets, groups, settlements,
> receipt scanning, CSV/PDF export.
>
> **Option 2 — Reviewer account:** use the email/password provided in this
> App access form (created specifically for review). Sign-in enables cloud
> sync, group invites and push notifications.
>
> Optional features to check: Settings → Security & App Protection →
> notification-detection toggle (shows an in-app disclosure first);
> Personal → scan a receipt with the camera; Groups → create a group and
> add an expense. **Settings → Data & Backups → Delete Account** permanently
> deletes the account and cloud data (do not use unless needed — the
> reviewer account can be recreated).

Remember to create that reviewer account in Firebase Auth before submitting
and put its password **only** in Play Console — never in the repo, docs, or
chat. (There is an old exposed test password in git history from earlier
audits; do not reuse it — rotate/create fresh credentials.)

---

## 4. Data Safety form (Policy → App content → Data safety)

**Does your app collect or share any required user data types? → Yes**

Collected (transmitted off-device):

| Data type | Collected | Shared | Off-device processing | Purpose | Notes |
|---|---|---|---|---|---|
| Name | Yes | No | Yes | App functionality | Optional display name |
| Email address | Yes | No | Yes | App functionality | Account ID, invites |
| User IDs | Yes | No | Yes | App functionality | Firebase uid; OneSignal user ID |
| App interactions | Yes | No | Yes | App functionality | Group activity log, approvals |
| Photos (receipts) | Yes, only when sync on | No | Yes | App functionality | Firebase Storage; OCR on-device |
| Device/other IDs | Yes, when push enabled | Yes — OneSignal | Yes | App functionality | Push token; notification title/body may include group/member names |

Not collected — answer **No**: Contacts (on-device lookup only; each
candidate email is checked individually, the list is never uploaded),
Financial info (amounts parsed from notifications stay in memory),
Precise location, Phone number, SMS/call log, Crash logs (none uploaded —
bug reports are user-initiated and redacted), Advertising ID.

**Data deletion:** "Yes, users can request deletion" — in-app
Settings → Data & Backups → Delete Account (deletes Firebase Auth account +
all cloud data), plus https://splitupfin.vercel.app/delete-account.
**Security practices:** data encrypted in transit (HTTPS/TLS); no data sale;
independent security review: no (honest answer).

---

## 5. Sensitive-permission declaration (Notification Listener)

Paste verbatim in Policy → App content → Sensitive app access:

> SplitUp requests Notification Listener access solely to let the user
> optionally auto-log bank and wallet payment alerts as expenses. The
> listener (PaymentNotificationListenerService) parses monetary amounts
> from notification text in memory on the device only — notification
> content is never stored, logged, or transmitted. Detection is fully
> optional and OFF by default (Review mode vs Auto mode is a user choice);
> core app functionality (manual expense entry, groups, settlements) is
> fully available without this permission. Users can grant or revoke
> access from Settings → Security & App Protection, and a prominent
> disclosure dialog is shown in-app before the system permission screen
> (ProminentDisclosureDialog, DisclosureType.NotificationAccess).

If a screenshot is requested: capture the disclosure dialog plus the
Settings toggle (Security → Grant Notification Access).

---

## 6. Pre-submit checklist for tomorrow

- [ ] Closed test: ≥12 testers opted in for ≥14 days on the testing track
- [ ] Reviewer test account created in Firebase (fresh password, stored only in Play Console)
- [ ] versionCode 32 not already uploaded to production/closed track — if it was, bump to 33 and rebuild the .aab (Play rejects reused codes)
- [ ] Privacy policy URL loads: https://splitupfin.vercel.app/privacy
- [ ] Store listing: short/full description, icon (512px), feature graphic, ≥2 phone screenshots (use play_store_screenshots/)
- [ ] Feature graphic & screenshots at current URLs (no stale cached images)
- [ ] Content rating questionnaire completed (18+, not child-directed)
- [ ] Data Safety form filled per §4; Notification-access declaration per §5
- [ ] Ads = No; in-app purchases = No; target audience 18+
- [ ] Developer contact email set (sreejith19931@gmail.com) and monitored
- [ ] Release notes: use docs/play-console-releasenotes-1.7.6.txt
- [ ] Rotate the old exposed tester password noted in earlier audits before creating the reviewer account

## 7. Upload facts for this .aab

- File: SplitUp-v1.7.6.aab (46,187,240 bytes ≈ 44.0 MiB), built 25 Dec 2026
- Package com.finance.splitup · 1.7.6 (32) · targetSdk 37 · minSdk 26
- SHA-256: 136095F50DEB3F62C017B6844B2336F3DCC90ACBC4775A5C26248C8E53611EA6
- Signing: release key, alias splitup; cert SHA-256
  20:DF:F4:97:2F:91:10:3B:99:7A:49:BB:79:C7:E8:97:62:39:DF:40:03:FB:96:86:10:FA:E0:23:B5:E1:B0:77
- Closed-test opt-in (existing): https://play.google.com/apps/testing/com.finance.splitup