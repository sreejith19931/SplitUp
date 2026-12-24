# Play Console — Closed Testing Submission Answers

Everything below is copy-paste material for Play Console → Policy → App content.
Project: com.finance.splitup · package verified against `app/build.gradle.kts` (targetSdk 37, versionCode 32, versionName 1.7.6 — update these numbers before each submission).

---

## 1. Data Safety form (Policy → App content → Data safety)

**Does your app collect or share any of the required user data types?** → Yes

**Data types COLLECTED (collection = transmitted off device; sharing = sent to third parties):**

| Data type | Collected? | Shared? | Processed off-device? | Purpose | Notes |
|---|---|---|---|---|---|
| Name | Yes | No | Yes (Firebase/Firestore, EU/US Firebase region) | App functionality (accounts, group member display) | Optional display name; from account creation |
| Email address | Yes | No | Yes | App functionality (account ID, invite delivery, push identity) | Firebase Auth account |
| User IDs | Yes | No | Yes | App functionality (sync, cloud backup, analytics of own data) | Firebase uid, OneSignal userId |
| App interactions / Other actions | Yes | No | Yes | App functionality (activity feed, approvals, notifications) | Group activity log entries, approval requests |
| Photos or videos (receipt photos) | Yes (when cloud sync is on) | No | Yes (Firebase Storage) | App functionality (receipt backup/restore) | Stored locally; uploaded only when the user turns on sync |
| Device or other IDs / push token | Yes (when push is enabled) | Yes (OneSignal) | Yes | App functionality (push notifications) | OneSignal user id and push token, notification title/body (can include group and member names) |
| Crash logs | No | No | No | — | The app writes a local log for the user-initiated bug report; no Crashlytics or automatic crash upload |

**Data types NOT collected — do NOT declare:**
- Contacts: `READ_CONTACTS` is used **on-device only** to find registered SplitUp users; contact data is never uploaded. In Data Safety, if the form asks "Contacts collected?", answer **No** (not collected), and in the permission section mark READ_CONTACTS usage as "processed on-device, not collected, not shared".
- Photos/media are collected only when cloud sync is on: receipt photos are uploaded to Firebase Storage so they can be restored on another device. Text recognition itself runs on-device with ML Kit.
- Website analytics: splitupfin.vercel.app loads Vercel Analytics; this is website telemetry, not app data.
- Financial info: NO bank/UPI/payment data is transmitted — amounts parsed from notifications are processed in memory on-device. Do not declare "Financial info".
- Precise location, phone number, SMS/call log: not used at all.

**Data deletion:** "Users can request deletion" → in-app `Settings → Data & Backups → Delete Account` deletes the Firebase Auth user AND all cloud data (verified order: cloud wipe → auth delete → local wipe). Web page `https://splitupfin.vercel.app/delete-account` documents the same path. Answer "Yes" to "app provides a way to request data deletion" and link the URL.

**Security practices:** All transmission encrypted (HTTPS/TLS by default for Firebase + OneSignal). No data sale.

---

## 2. Sensitive permission / Notification access declaration

Play Console → Policy → App content → "Sensitive app access" / "Notification access" form:

**Use case statement (paste):**

> SplitUp requests Notification Listener access solely to let the user optionally
> auto-log bank and wallet payment alerts as expenses. The listener
> (`PaymentNotificationListenerService`) parses monetary amounts from notification
> text in memory on the device only — notification content is never stored,
> logged, or transmitted. Detection is fully optional and OFF by default
> (Review mode vs Auto mode is a user choice); core app functionality (manual
> expense entry, groups, settlements) is fully available without this permission.
> Users can grant or revoke access from Settings → Security & App Protection, and
> a prominent disclosure dialog is shown in-app before the system permission
> screen (class `ProminentDisclosureDialog`, DisclosureType.NotificationAccess).

**Prominent disclosure (must be shown in-app before the system prompt):**

> "SplitUp can optionally read incoming bank and payment notifications to
> automatically suggest and record expenses for you. This feature is 100%
> optional, safe, runs locally on your device, and you can disable or revoke
> permission at any time in settings without affecting core app functionality."

If the form requires a screenshot: capture the ProminentDisclosureDialog screen
(Security → Grant Notification Access) and the Settings screen showing the
feature toggle.

---

## 3. Content rating / Ads / access questionnaire quick answers

- Ads: **No ads**.
- In-app purchases: **No** (no Play Billing integration).
- "Does your app allow users to create content?" → Yes (expenses/groups) but no UGC sharing between users who don't opt in; standard answers.
- Target audience: 18+ (finance app) — answer "18 and over" and "not child-directed" to keep it out of Families policy scope.
- Government apps / financial features: personal finance tracker, **no** loans/banking/credit → answer No to financial-features declarations.
- App access (for reviewers): provide test credentials for closed testing (create one throwaway reviewer account before submission).

---

## 4. Submission checklist

- [x] targetSdk 37, R8 release build device-tested (no crashes)
- [x] Account deletion in-app + documented web path (deletion order fixed: cloud wipe before auth delete)
- [ ] Prominent disclosures: camera (on-device OCR), contacts (before the system prompt; `DisclosureType.ContactsAccess`, wired to the contacts permission flow), notification access (before the system prompt)
- [x] Privacy policy URL live: https://splitupfin.vercel.app/privacy (covers CAMERA, receipt upload to Firebase Storage when sync is on, READ_CONTACTS, notification listener, OneSignal, Vercel Analytics)
- [x] Backup rules exclude PIN prefs, database, raw crash log and receipt photos from cloud backup; device transfer keeps the database
- [ ] Data Safety form: fill per §1 in Console
- [ ] Notification access declaration: paste §2 in Console
- [ ] Reviewer test account credentials into "App access"
- [x] Closed testing release notes (see §5 for the 1.7.3 notes)
- [x] versionCode bump + versionName: 1.7.3 (versionCode 29) — AAB uploaded to Google Play closed testing; 1.7.3 is live for testers

---

## 5. Release notes and upload facts — SplitUp 1.7.3 (versionCode 29)

Built: 2026-12-16. **Status: 1.7.3 is live in closed testing on Google Play** (confirmed by the project owner on 2026-12-17).

- **Play opt-in URL (closed test):** `https://play.google.com/apps/testing/com.finance.splitup`
- **Tester group (fallback):** `https://groups.google.com/g/splitup-testers`
- **Public store listing:** no public Play listing URL is linked; the website points to the closed-test opt-in URL.

- **Package:** `com.finance.splitup`
- **Version:** `1.7.3` (`versionCode` 29)
- **File:** `C:\Users\Sreejith\Desktop\SplitUp-v1.7.3.aab`
- **Size:** 46,654,166 bytes (about 44.5 MiB)
- **SHA-256:** `a5337f1c5165a097fe924f8524299f2f59e38221447003184679ce1f4c99ca8a`
- **Signing:** release key, alias `splitup`; signer certificate SHA-256: `20:DF:F4:97:2F:91:10:3B:99:7A:49:BB:79:C7:E8:97:62:39:DF:40:03:FB:96:86:10:FA:E0:23:B5:E1:B0:77`
- **Checks:**
  - `keytool -printcert -jarfile` shows the release certificate above.
  - `jarsigner -verify` reports `jar verified`.
  - `bundletool dump manifest` shows `android:versionCode="29"`, `android:versionName="1.7.3"` and `package="com.finance.splitup"`.
  - `./gradlew testDebugUnitTest bundleRelease` passed.
- **Why 1.7.3 / 29:** the last release was 1.7.2 (versionCode 28), and Play needs a higher code for each upload.
- **Signing setup:** the repo has one `release` signing config for both the GitHub APK and the Play AAB (no separate Play flavor). This AAB uses that release key as the Play upload key.
- **Play Console status:** the 1.7.3 AAB is uploaded to the Closed testing track and live for testers. Testers join at the Play opt-in URL above; the splitup-testers group is the fallback if Play asks for access.
- **Next:** keep the closed test running for the 12-tester / 14-day requirement, then promote 1.7.3 to production when Play Console allows it.

### 1.7.3 release notes (Play Console and GitHub)

- The dashboard "Financial health" insight line now wraps before the card edge, so the floating + button no longer covers it.
- One SplitUp mark on the launcher, splash screen and header, with a clean launch reveal.
- A faster first screen: startup work moved off the launch path.
- Deep links open the right screen on a cold or warm start, including Settings and Personal Expenses.
- Sync, invite and contact lookup fixes from phone testing.

### GitHub release v1.7.3 APK

The GitHub release carries exactly one file: the tested release APK below. The AAB is for Google Play only and is never attached to a GitHub release.

- **Release:** `https://github.com/sreejith19931/SplitUp/releases/tag/v1.7.3`
- **Asset:** `SplitUp.v1.7.3.apk`
- **Download URL:** `https://github.com/sreejith19931/SplitUp/releases/download/v1.7.3/SplitUp.v1.7.3.apk`
- **Size:** 72,840,975 bytes (69.5 MB)
- **SHA-256:** `877c356c2904246b274046d4ff3559e4a86b56d611415a0c4951c4fea8a0a5e5`
- **Package / version:** `com.finance.splitup` · versionName `1.7.3` · versionCode `29`
- **Signing certificate SHA-256:** `20:DF:F4:97:2F:91:10:3B:99:7A:49:BB:79:C7:E8:97:62:39:DF:40:03:FB:96:86:10:FA:E0:23:B5:E1:B0:77` (same release key as v1.7.2)
