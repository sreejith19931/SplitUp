# Play Console — Closed Testing Submission Answers

Everything below is copy-paste material for Play Console → Policy → App content.
Project: com.finance.splitup · package verified against `app/build.gradle.kts` (targetSdk 37, versionCode 27, versionName 1.7.1 — update these numbers before each submission).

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
| Crash logs | Yes | No | Yes | Analytics (Play Vitals) | If Firebase Crashlytics enabled |

**Data types NOT collected — do NOT declare:**
- Contacts: `READ_CONTACTS` is used **on-device only** to find registered SplitUp users; contact data is never uploaded. In Data Safety, if the form asks "Contacts collected?", answer **No** (not collected), and in the permission section mark READ_CONTACTS usage as "processed on-device, not collected, not shared".
- Photos/media: receipt images stay on device (and optional user-chosen cloud backup of their own expenses); camera used on-device only.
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

**Prominent disclosure (already implemented in-app before the system prompt):**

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
- [x] Prominent disclosures: camera, contacts, notification access (in-app, before system prompt)
- [x] Privacy policy URL live: https://splitupfin.vercel.app/privacy (covers CAMERA, READ_CONTACTS, notification listener as on-device-only)
- [x] Backup rules exclude PIN prefs / expense DB
- [ ] Data Safety form: fill per §1 in Console
- [ ] Notification access declaration: paste §2 in Console
- [ ] Reviewer test account credentials into "App access"
- [ ] Closed testing release notes (list of what testers should try)
- [ ] versionCode bump + versionName for the next upload (the 1.7.1 build is versionCode 27)
