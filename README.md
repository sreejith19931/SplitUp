# SplitUp 💸

**Split a shared bill with friends and family. See who owes what.**

SplitUp is a free Android app. Make a group, add a bill, and each person gets one clear list of who pays whom. It works offline.

[![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat&logo=android&logoColor=white)](https://developer.android.com)
[![Version](https://img.shields.io/badge/Version-1.7.2-blue.svg)](https://github.com/sreejith19931/SplitUp/releases)
[![Website](https://img.shields.io/badge/Website-splitupfin.vercel.app-000000?style=flat&logo=vercel)](https://splitupfin.vercel.app)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

---

## ⬇️ Download

| | |
|---|---|
| Latest version | 1.7.2 (version code 28) |
| File | [SplitUp v1.7.2.apk](https://github.com/sreejith19931/SplitUp/releases/download/v1.7.2/SplitUp.v1.7.2.apk) — 69.4 MB |
| Price | Free. No ads, no in-app purchases, no account needed |
| Android | 8.0 (API 26) or newer |
| Licence | MIT |
| Google Play | Closed test not started yet — [join the tester group](https://groups.google.com/g/splitup-testers) |

**Install:** open the APK on the phone. When Android asks, allow your browser to install unknown apps, then open the file. If SplitUp is already installed, the new file installs over it and keeps your data.

## 🧪 Help test the Google Play release

Google Play asks for **12 testers who keep the app installed for 14 days** before a new app can go public. That is the last step before SplitUp is on the Play Store.

1. Join the Google Group [splitup-testers](https://groups.google.com/g/splitup-testers). Use the Google account on your Android phone.
2. Wait for the Play test link. It comes when the test opens.
3. Open the link on the phone, tap **Become a tester**, then install SplitUp from Google Play.
4. Keep it installed for 14 days and use it as you normally would.

Full steps: **https://splitupfin.vercel.app/test**

Please try these first: make a group with one other person, add a shared bill, check that both phones show the same balance, pay one line, and try **transfer ownership**.

## 📱 Screenshots

| Groups | Insights | Personal Expenses | Settings | Dashboard |
| :---: | :---: | :---: | :---: | :---: |
| ![Groups](screenshots/Groups.png) | ![Insights](screenshots/Analysis.png) | ![Personal Expenses](screenshots/PersonalExpenses.png) | ![Settings](screenshots/Settings.png) | ![Dashboard](screenshots/Dashboard.png) |

## ⚡ What's New in v1.7.2

- A member who is settled up shows 0,00 in a group on a German phone, not 0.00.
- A PDF statement shows the date of each row instead of the word "Today".
- Dates and amounts follow your phone language on every screen and in the PDF. A German phone shows 13.12.2026 and 1.234,56.
- Every screen speaks German and English, and the text lives in one place per language.
- The amount on the dashboard counts up from the old value, not from zero.
- The date field is a normal button, so a screen reader can say what it does.
- The QR screen hides your email until you tap Show email.
- Notification names follow your language, and the titles carry no emoji.
- A deleted group that you open from a notification has a Back to groups button.
- The WhatsApp button says "Share the invite link" when WhatsApp is not installed.
- A receipt item's "Assigned to" line is bigger and can wrap to two lines.
- An error card looks like an error again in Light mode.
- The spending chart reads every category to a screen reader, not only the total.
- Your own expenses keep the exchange rate of the day you entered them.
- A failed upload of an income, investment, budget, subscription or group is listed as not yet uploaded, and it retries.
- An old expense with a date the app cannot read shows the date as it is, with a note.
---

## ✨ What it does

- **Groups and balances**: create a group, add shared expenses, split equally or with custom amounts, and see who owes whom with balance simplification.
- **Personal and group money**: keep personal expenses and shared group costs in one app.
- **Receipts**: photograph a receipt and the app reads the items and prices on the phone, then you split them.
- **Several currencies**: live exchange rates when the phone is online, with an offline fallback.
- **Offline first**: expenses are stored on the phone. Sync is optional and needs a Google sign-in.
- **Lock**: biometric unlock, a PIN, and a lockout after wrong tries.
- **Export**: CSV files and PDF reports.

## 🔒 Privacy in one line

Your expenses stay on your phone. If you turn on sync with your own Google account, your expenses, groups and receipt photos are stored in Firebase (Firestore and Storage). Push notifications use OneSignal, and the website uses Vercel Analytics. The full policy is at **https://splitupfin.vercel.app/privacy**.

The app asks for three optional permissions: camera (read a receipt photo on the phone), contacts (find friends who already use SplitUp), and notifications. Reading bank alerts is a separate switch and is off by default.

## 🐞 Report a problem

- Open an [issue](https://github.com/sreejith19931/SplitUp/issues) and say what you did, what happened, and your phone model.
- Or send an email to **sreejith19931@gmail.com**.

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
