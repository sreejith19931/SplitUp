# SplitUp 💸

**Split a shared bill with friends and family. See who owes what.**

SplitUp is a free Android app. Make a group, add a bill, and each person gets one clear list of who pays whom. It works offline.

[![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat&logo=android&logoColor=white)](https://developer.android.com)
[![Version](https://img.shields.io/badge/Version-1.7.6-blue.svg)](https://github.com/sreejith19931/SplitUp/releases)
[![Website](https://img.shields.io/badge/Website-splitupfin.vercel.app-000000?style=flat&logo=vercel)](https://splitupfin.vercel.app)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

---

## ⬇️ Download

| | |
|---|---|
| Current build | 1.7.6 (version code 32) |
| Latest published APK | [SplitUp.v1.7.6.apk](https://github.com/sreejith19931/SplitUp/releases/download/v1.7.6/SplitUp.v1.7.6.apk) - 69.3 MB |
| APK SHA-256 | `5b16368211b3570e8169517c49b9819605dc4cf239ec4506d25206d7710971b8` |
| Google Play | Closed test live on Google Play - [join the test](https://play.google.com/apps/testing/com.finance.splitup) (fallback: [splitup-testers group](https://groups.google.com/g/splitup-testers)) |
| Price | Free. No ads, no in-app purchases, no account needed for local use |
| Android | 8.0 (API 26) or newer |
| Licence | MIT |

The **Current build** is what the source in this repository produces. The **Latest published APK** is the newest APK attached to a GitHub release; it can be behind the current build until that release is published.

**Install:** open the APK on the phone. When Android asks, allow your browser to install unknown apps, then open the file. If SplitUp is already installed with the same signing key, the new file installs over it and keeps your data. The Google Play build may be signed with a different key: if Android refuses to install one over the other, take a backup, uninstall the old build, then install the other one.

## 🧪 Help test the Google Play release

Google Play asks for **12 testers who keep the app installed for 14 days** before a new app can go public. The closed test is live, and the splitup-testers group is the fallback if Play asks for access to the test.

1. Open the [Play opt-in page](https://play.google.com/apps/testing/com.finance.splitup) on the Android phone with the Google account that is on the phone.
2. Tap **Become a tester**, then install SplitUp from Google Play.
3. If Play asks for access to the test, join the Google Group [splitup-testers](https://groups.google.com/g/splitup-testers) with that same Google account, then open the opt-in page again.
4. Keep SplitUp installed for 14 days and use it as you normally would.

Full steps: **https://splitupfin.vercel.app/test**

Please try these first: make a group with one other person, add a shared bill, check that both phones show the same balance, pay one line, and try **transfer ownership**.

## 📱 Screenshots

| Groups | Insights | Personal Expenses | Settings | Dashboard |
| :---: | :---: | :---: | :---: | :---: |
| ![Groups](screenshots/Groups.png) | ![Insights](screenshots/Analysis.png) | ![Personal Expenses](screenshots/PersonalExpenses.png) | ![Settings](screenshots/Settings.png) | ![Dashboard](screenshots/Dashboard.png) |

## What's New in v1.7.6

- Signing out with unsynced changes now warns first and never wipes local data when the final sync fails.
- Account deletion asks for your password or a fresh Google sign-in before touching cloud groups, and works for Google-only accounts.
- Sync, notifications, approvals and group rules are fixed for offline, member and owner edge cases: a failed push no longer skips the pull, cross-user notifications and non-owner group updates are allowed by the rules, and Settings Sync Now reports the real result.
- Screenshots are blocked only while the app lock is on.
- Sync uses separate push and fetch timeouts, server-clamped timestamps and a real result flag, so one slow step no longer marks every synced row as failed.
- Incoming approval notifications use the shared notification channel, verify the signed-in owner before acting, and carry no emoji in their titles.
- Onboarding no longer sends existing users back through setup, the budget fields keep decimal separators, and the notification-hub filter can no longer trap you with no chips visible.
- Group receipts and the group activity log follow the storage and Firestore rules: member-only writes, file type and size limits, and no cross-member overwrite.
- Deep links and invite links are validated before they are opened or stored, and unknown links fall back safely.
- Remaining hardcoded user-facing strings are translated in both English and German, with plain emoji-free notification titles.
- Data Management's delete-account dialog supports Google-only sign-in without asking for a password.
- R8 keep rules allow shrinking app code again while keeping the reflected constructors that crashed 1.7.1.
- Website and release tooling: honest Play-vs-APK versioning, data-driven legal dates, stricter headers, hardened push relay, and CI checks for the site and scripts.

---

## ✨ What it does

- **Groups and balances**: create a group, add shared expenses, split equally or with custom amounts, and see who owes whom with balance simplification.
- **Personal and group money**: keep personal expenses and shared group costs in one app.
- **Receipts**: photograph a receipt and the app reads the items and prices on the phone, then you split them.
- **Several currencies**: live exchange rates when the phone is online, with an offline fallback.
- **Offline first**: expenses are stored on the phone. Sync is optional and needs a SplitUp account (Google or email and password).
- **Lock**: biometric unlock, a PIN, and a lockout after wrong tries.
- **Export**: CSV files and PDF reports.

## 🔒 Privacy in one line

Your expenses stay on your phone. If you turn on sync with your SplitUp account (Google or email and password), your expenses, groups and receipt photos are stored in Firebase (Firestore and Storage). Push notifications use OneSignal, and the website uses Vercel Analytics. The full policy is at **https://splitupfin.vercel.app/privacy**.

The app asks for three optional permissions: camera (read a receipt photo on the phone), contacts (find friends who already use SplitUp; to check whether a contact has an account, that contact's email address is sent in a lookup query to Firestore, not the whole list), and notifications. Reading bank alerts is a separate switch and is off by default. Screenshots are blocked only while the optional app lock is on.

## 🐞 Report a problem

- In the app, open **Settings → Report a bug** to share the last log lines with private details removed, or copy the report text.
- Open an [issue](https://github.com/sreejith19931/SplitUp/issues) and say what you did, what happened, and your phone model. Issues are public, so do not paste passwords, card or bank numbers, or other people's details.
- Or send an email to **sreejith19931@gmail.com**, or use the [report page](https://splitupfin.vercel.app/report).

## 🛠️ Build from source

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

Tech stack: Kotlin, Jetpack Compose and Material 3, MVVM with Room and DataStore, Firebase Auth and Firestore, Retrofit and Moshi, Google ML Kit.

## 🤝 Contributing

Contributions are welcome. Open an issue first for a large change.

1. Fork the repository
2. Create your feature branch (`git checkout -b feature/AmazingFeature`)
3. Commit your changes (`git commit -m 'Add some AmazingFeature'`)
4. Push to the branch (`git push origin feature/AmazingFeature`)
5. Open a Pull Request

## 📄 License

Distributed under the **MIT License**. See [LICENSE](LICENSE) for more information.
