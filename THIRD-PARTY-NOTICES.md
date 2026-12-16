# Third-party notices

SplitUp's own source code is licensed under the MIT licence. See [LICENSE](LICENSE) for the full text.

SplitUp uses the third-party services and libraries listed below. Each one is owned by its project or company and is used under its own terms or licence. Those terms apply to that service or library only. They do not change the MIT licence of SplitUp's own code.

This list follows the dependencies in `gradle/libs.versions.toml` and `app/build.gradle.kts`, the services used in the app code, and the files bundled in `landing/`.

## App services

| Service | Company or project | Licence or terms |
|---|---|---|
| Firebase Authentication | Google (Firebase) | [Firebase Terms of Service](https://firebase.google.com/terms) |
| Cloud Firestore | Google (Firebase) | [Firebase Terms of Service](https://firebase.google.com/terms) |
| Firebase Storage | Google (Firebase) | [Firebase Terms of Service](https://firebase.google.com/terms) |
| Firebase Cloud Messaging | Google (Firebase) | [Firebase Terms of Service](https://firebase.google.com/terms) |
| Google Sign-In (Credential Manager and Google ID) | Google | [Google APIs Terms of Service](https://developers.google.com/terms) and [Google Identity](https://developers.google.com/identity) |
| OneSignal push notifications | OneSignal, Inc. | [OneSignal Terms of Service](https://onesignal.com/terms) and [OneSignal Privacy Policy](https://onesignal.com/privacy_policy) |
| Exchange rates (primary) | Frankfurter | [frankfurter.dev](https://frankfurter.dev/) |
| Exchange rates (fallback) | ExchangeRate-API (open.er-api.com) | [ExchangeRate-API Terms](https://www.exchangerate-api.com/terms) |

Firebase Crashlytics and the Google Play services code scanner are not used in SplitUp.

## App libraries

| Library | Project or company | Licence |
|---|---|---|
| AndroidX and Jetpack Compose (including Material 3, Room, DataStore, WorkManager, CameraX, Lifecycle, Navigation 3, Activity, Fragment, Core, Security Crypto, Biometric, Credentials, and AndroidX Test / Espresso) | Google (Android Open Source Project) | [AndroidX](https://developer.android.com/jetpack/androidx) and [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| Accompanist Permissions | Google | [Apache License 2.0](https://github.com/google/accompanist/blob/main/LICENSE) |
| ML Kit text recognition, barcode scanning and document scanner | Google (ML Kit) | [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) |
| Coil image loading | Coil Contributors | [Apache License 2.0](https://github.com/coil-kt/coil/blob/main/LICENSE.txt) |
| Retrofit | Square, Inc. | [Apache License 2.0](https://github.com/square/retrofit/blob/trunk/LICENSE.txt) |
| OkHttp and logging interceptor | Square, Inc. | [Apache License 2.0](https://github.com/square/okhttp/blob/master/LICENSE.txt) |
| Moshi | Square, Inc. | [Apache License 2.0](https://github.com/square/moshi/blob/master/LICENSE.txt) |
| Kotlin, kotlinx.coroutines and kotlinx.serialization | JetBrains | [Apache License 2.0](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt) |
| ZXing core (QR codes) | ZXing Project | [Apache License 2.0](https://github.com/zxing/zxing/blob/master/LICENSE) |
| JUnit 4 (tests only) | JUnit Team | [Eclipse Public License 1.0](https://junit.org/junit4/license.html) |

## Website

| Item | Project or company | Licence or terms |
|---|---|---|
| Plus Jakarta Sans font (bundled in `landing/fonts/`) | The Plus Jakarta Sans Project Authors (Tokotype) | [SIL Open Font License 1.1](https://openfontlicense.org) — full text in [`landing/fonts/OFL.txt`](landing/fonts/OFL.txt) |
| Vercel Analytics (website only) | Vercel Inc. | [Vercel Terms of Service](https://vercel.com/legal/terms) and [Vercel Privacy Policy](https://vercel.com/legal/privacy-policy) |

SplitUp links to or names other services inside the app (for example payment apps and app stores). Those names and marks belong to their owners, and SplitUp is not affiliated with them. See the Terms of Service on the website for details.
