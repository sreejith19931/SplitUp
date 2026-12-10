# SplitUp 💸

**SplitUp** is a modern, feature-rich Android application built with **Jetpack Compose** designed for effortless expense splitting, group expense tracking, and personal finance management.

[![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0+-7f52ff?style=flat&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-UI-4285F4?style=flat&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Version](https://img.shields.io/badge/Version-1.6.3-alpha-blue.svg)](https://github.com/sreejith19931/SplitUp/releases)
[![Website](https://img.shields.io/badge/Website-splitupfin.vercel.app-000000?style=flat&logo=vercel)](https://splitupfin.vercel.app)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

---

## ⚡ What's New in v1.6.3-alpha

- **Behavior change testers will notice: adding an expense to a group as a non-owner now sends an approval request to the owner first** (self-paid adds stay instant). This closes the last gap in the approval model — adds change everyone's balances, so they now get the same owner review as edits, deletes and settlements.
- **Dashboard greeting greets you by first name** ("Hello again, Sreejith 👋") — viewer-local only, per user request.
- **Portal-payment confirmation popup shows "You"** instead of your own display name (e.g. "€16.00 from You to Geetika in 'Saturday Plan'"), consistent with the rest of the viewer-local name handling.
- **Dashboard aggregation extracted & unit-tested:** the ViewModel's 7-flow combine body (spent, income, cash-flow, category percentages, group owed/owes, budget overages, subscription counting) moved into a pure `DashboardAggregator`; covered by 6 new tests in `DashboardAggregatorTest`.
- **Money-math property suite:** `SettlementMathPropertyTest` adds 8 tests (settlement zeroing, money conservation, custom-split remainder, FX conversion, no-overpayment).
- **`CalculateGroupSettlementsUseCase` hardened:** negative entity amounts are logged and clamped so one bad row cannot corrupt settlement suggestions.
- **Group restore split** out of the full cloud fetch into `restoreGroupsFromCloud` (own-docs + shared-by-uid + shared-by-email + local tombstone purge).
- **Retrying an unchanged approval request withdrew it instead of no-oping:** the dedup check in `createApprovalRequest` ran AFTER the supersede-withdraw, whose exclude-list was always empty — so the "Already pending" path set the live request to WITHDRAWN (owner saw it vanish), and re-edits transiently withdrew-then-recreated the request. The withdraw now runs after the dedup early-return and spares the request being updated.
- **A group could be tombstoned as deleted mid-creation:** `syncGroupToCloud` wrote the user's subcollection link before the global group doc; a fetch in that window saw the link without a global doc and deleted the group everywhere. Both docs are now written in one atomic batch (global doc included), and the merged expense list is computed BEFORE the write so the doc mirror can't lag the subcollection.
- **A failed expense-subcollection write could erase edits on other devices:** fetching replaced the group's expense list with the subcollection contents; if a push wrote the group doc but the subcollection merge failed, every fetching device silently lost those edits. The fetch now merges the doc mirror with the subcollection by per-expense `updatedAt` (new `mergeFetchedGroupExpenses`, unit-tested) and never resurrects tombstoned ids.
- **Members joining via email-matched groups overwrote the whole group doc** with their (possibly stale) fetched copy — the write is now a field-level update with `arrayUnion` for member uids.
- **Self rename could be reverted by other devices:** `syncUserDisplayNameChange` didn't stamp `updatedAt` on renamed expenses, so the per-expense LWW merge treated the rename as a legacy row and kept the old name. Renames now stamp and win.
- **Adding an expense bypassed the approval model:** edits, deletes and settlements by non-owners required the owner's approval, but an ADD (which changes everyone's balances) applied unilaterally. Non-owner, non-payer-self adds now go through an `EXPENSE_ADD` approval request (self-paid adds stay friction-free).
- **App re-locked instantly when returning from PayPal/Venmo/Revolut** (biometric timeout 0): the direct payment-URL launches never set `isExternalActionInProgress` (only UPI and app-fallback paths did). All portal launches now set it.
- **Spurious biometric re-lock after payment-portal roundtrips** (lock timeout > 0): the elapsed-time check measured against a stale previous-backgrounding stamp, so even a 10-second PayPal trip could lock the app. External-action stops now still record the timestamp; only the timeout==0 instant re-lock is waived during a portal roundtrip.
- **Every quiet sync re-downloaded all data**: the delta sync fell back to a FULL fetch whenever the delta query came back empty — including on every no-change cycle. Full sweeps are now capped at one per 6 hours (legacy `updatedAt == 0` rows still get their periodic safety net); an empty delta otherwise means done.
- **A request whose change was already applied showed an actionable card**: a PENDING approval whose target expense already matches the payload (owner approved on another device, status write raced) is now auto-reconciled to APPROVED instead of inviting a double-apply (e.g. duplicate settlement). Predicate unit-tested (`ApprovalReconcileTest`).
- Approval requests are only ever created for a **real email owner** — a memberEmails row without an `@` now falls back to direct apply instead of queueing an undeliverable request.
- Silent exception swallows in FinanceViewModel network paths (registered-user fetch, approval flow, currency/handle cloud writes, activity-log undo, contact-join check) now log with context for field diagnosability.
- Complexity reduction (−900 lines net): approval + settlement logic split into `FinanceViewModelApprovals.kt`, approval cloud-sync + push delivery split into `CloudSyncApprovals.kt`, group dialogs/QR/PDF/approval-card composables split into `GroupDetailSections.kt`; the 6 duplicated persist+sync blocks collapsed into `persistAndSyncGroup`/`persistNewGroup`; dead code removed (`GroupExpenseEntity` + Room v25 migration dropping the mirror table, unused VM/PDF/MainActivity functions).
---

## ✨ Key Features

- **Group Expense Splitting**: Create groups, add shared expenses, split bills equally or custom amounts, and track who owes whom with smart balance simplification.
- **Personal & Group Finance**: Manage both personal expenses and collaborative group funds in one place.
- **Receipt Processing & OCR**: Scan receipts using ML Kit OCR to automatically extract expense details and allocate items among friends.
- **Multi-Currency Support**: Real-time live exchange rates via Frankfurter API & fallback providers for international travel and multi-currency groups.
- **Cloud Sync & Offline Support**: Seamless real-time synchronization with **Firebase Firestore** with offline caching via **Room Database** and a WorkManager queue for approval actions. Data sync runs in the foreground app session, not on a scheduled worker.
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
