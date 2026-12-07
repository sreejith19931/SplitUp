# SplitUp 💸

**SplitUp** is a modern, feature-rich Android application built with **Jetpack Compose** designed for effortless expense splitting, group expense tracking, and personal finance management.

[![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0+-7f52ff?style=flat&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-UI-4285F4?style=flat&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Version](https://img.shields.io/badge/Version-1.6.2-alpha-blue.svg)](https://github.com/sreejith19931/SplitUp/releases)
[![Website](https://img.shields.io/badge/Website-splitupfin.vercel.app-000000?style=flat&logo=vercel)](https://splitupfin.vercel.app)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

---

## ⚡ What's New in v1.6.2-alpha

- **Approval-request transparency for requesters:** when a change needs the owner's (or payee's) approval, the group page now shows "Your change is awaiting approval" with the approver's name, the affected expense card is badged "⏳ Edit/Delete pending approval", and retrying the same unchanged request says "Already pending" instead of silently re-sending — the owner now receives exactly ONE request per change (re-edits replace the earlier request's payload). Approved/declined decisions are pushed to the requester directly.
- **Group Activity Feed now survives reinstalls and shows other members' actions:** every activity entry is mirrored to a shared cloud subcollection (idempotent), and opening a group catches up the last 100 entries — the feed no longer resets to empty on a fresh install.
- Pending approval requests load straight on the group page (catch-up fetch in addition to the push/poll paths) — actionable approval cards now on the default tab too.
- CSV import of transactions from the Data & Backups screen (silent — no budget warnings or category learning for historical data; both `1,234.56` and `1.234,56` amounts, quoted fields).
- Account deletion wipes all cloud data **before** deleting the auth user (token revocation used to make every subsequent Firestore delete fail rules-reviewer-critical), with a clean recovery path when recent-login is required.
- **Group balances could silently absorb another member into yours:** the members/memberEmails parallel arrays were written in invite order while members kept join order, so the signed-in user's own row could carry another member's email — the balance calculator then treated that member as self and collapsed all their payments and shares into you. Saturday Plan showed "You are owed €35.23" when in fact the user owed €36.66 and the other member was owed €54.61 in total. Self is now resolved by display name first, the email-by-index shortcut no longer runs for expense names, and group pushes rebuild the email array name-aligned from the users directory (self's row validated against the signed-in email). Corrupted cloud docs (Saturday Plan, Hannover Trip, Test 2) were repaired.
- **Groups containing receipt-scanned expenses were silently un-syncable:** `ReceiptLineItem` had no no-arg constructor, so any cloud doc with line items failed to deserialize and the whole group doc was dropped from realtime and fetch sync — affected groups were fully invisible after a reinstall. All scanned-receipt line items now round-trip correctly.
- Personal expenses list, dashboard expense sections and group expense history are sorted chronologically (string sorts put 'Nov…' above 'Dec…' and Today/Yesterday sections mid-list); dashboard groups now order by real activity instead of random UUID order.
- Signing back in after a reinstall/wipe no longer shows Quick Setup for existing accounts: the cloud onboarding check uses exponential retry (up to ~22s) and completing setup is non-destructive — existing budgets/profile are kept ('Welcome back — your existing settings were kept.').
- OneSignal push taps now route to the referenced group (click listener, matching v5 API); notification taps from the relay no longer dead-end.
- Deep-link invite joins are idempotent (no duplicate 'Member Joined' push), links are consumed on first handling, profile QR links are no longer treated as group ids, and pasted full invite URLs work in the join dialog.
- Simultaneous joins use a transactional member append — concurrent joiners can no longer drop off the members list.
- Balance self-resolution (`getUserNetBalance`/settlements) uses the signed-in email so stale display names no longer yield 0.00/'Settled up' or wrong settlement rows; Groups 'Total Net Balance' excludes archived groups.
- Recurring expense toggle on the expense path actually creates the recurrence; recurring reminder key includes the cycle date so each cycle re-alerts; recurring/subscription alert amounts format with 2 decimals.
- Unset category budgets no longer phantom-trigger warnings (`-1` sentinel, `limit > 0` gating); budget analytics and spend-vs-budget comparisons filter to 'This Month'.
- Update checker: stable releases supersede same-version alpha/beta builds.
- Recent searches saved after a debounce instead of every keystroke; clearing all data also wipes pending-payment store and receipt images.
- Removing a member notifies the removed member and works without a live cloud group lookup.
- Cloud sync fallback for relay `ONESIGNAL_APP_ID` (env-overridable); CI secrets refreshed.
---

## ✨ Key Features

- **Group Expense Splitting**: Create groups, add shared expenses, split bills equally or custom amounts, and track who owes whom with smart balance simplification.
- **Personal & Group Finance**: Manage both personal expenses and collaborative group funds in one place.
- **Receipt Processing & OCR**: Scan receipts using ML Kit OCR to automatically extract expense details and allocate items among friends.
- **Multi-Currency Support**: Real-time live exchange rates via Frankfurter API & fallback providers for international travel and multi-currency groups.
- **Cloud Sync & Offline Support**: Seamless real-time synchronization with **Firebase Firestore** with robust offline caching via **Room Database** and WorkManager background sync.
- **Security & Biometrics**: Secure your financial data with biometric authentication (Fingerprint / Face unlock) and encrypted preferences.
- **Export & Reports**: Export your data to CSV or generate detailed PDF expense reports.
- **Modern Material 3 UI**: Polished adaptive UI supporting light and dark themes with edge-to-edge support and smooth animations.

---

## 🛠️ Tech Stack & Architecture

- **UI Framework**: [Jetpack Compose](https://developer.android.com/jetpack/compose) & [Material 3](https://m3.material.io/)
- **Architecture**: MVVM with Clean Architecture principles (Repositories, Use Cases, StateFlow)
- **Local Persistence**: [Android Room](https://developer.android.com/training/data-storage/room) & DataStore Preferences
- **Backend & Auth**: [Firebase Firestore](https://firebase.google.com/docs/firestore), Firebase Auth, & Google Credential Manager
- **Networking**: [Retrofit](https://square.github.io/retrofit/) & [Moshi](https://square.github.io/moshi/)
- **Asynchronous Operations**: [Kotlin Coroutines & Flow](https://kotlinlang.org/docs/coroutines-guide.html)
- **Scanning & OCR**: [Google ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition) & Barcode Scanning

---

## 📱 Screenshots & Preview

| Groups | Analysis | Personal Expenses | Settings | Dashboard |
| :---: | :---: | :---: | :---: | :---: |
| ![Groups](screenshots/Groups.png) | ![Analysis](screenshots/Analysis.png) | ![Personal Expenses](screenshots/PersonalExpenses.png) | ![Settings](screenshots/Settings.png) | ![Dashboard](screenshots/Dashboard.png) |

---

## 🚀 Getting Started & Setup

To build and run SplitUp locally:

1. **Clone the repository**:
   ```bash
   git clone https://github.com/sreejith19931/SplitUp.git
   cd SplitUp
   ```

2. **Configure Firebase**:
   - Create a project in the [Firebase Console](https://console.firebase.google.com/).
   - Enable **Authentication** (Google Sign-In / Email) and **Firestore Database**.
   - Download your `google-services.json` file.
   - Place `google-services.json` into the `app/` directory (use `app/google-services.json.template` as a reference if needed).

3. **Open in Android Studio**:
   - Open Android Studio (Ladybug or newer recommended).
   - Select **Open Existing Project** and choose the `SplitUp` folder.
   - Let Gradle sync dependencies and run the app on an emulator or physical device.

---

## 🤝 Contributing

Contributions are welcome! Please feel free to submit a Pull Request or open an Issue for bug reports or feature requests.

1. Fork the repository
2. Create your feature branch (`git checkout -b feature/AmazingFeature`)
3. Commit your changes (`git commit -m 'Add some AmazingFeature'`)
4. Push to the branch (`git push origin feature/AmazingFeature`)
5. Open a Pull Request

---

## 📄 License

Distributed under the **MIT License**. See [LICENSE](LICENSE) for more information.
