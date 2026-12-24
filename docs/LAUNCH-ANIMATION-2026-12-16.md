# SplitUp launch and animation analysis — 2026-12-16

> **Status (24 December 2026): historical snapshot** of the 1.7.2 tree. Later
> launch/splash changes are listed in `CHANGELOG.md` (1.7.3 and 1.7.6).

Analysis only. No app code was changed. No git command was run.

Scope: Android app (`com.finance.splitup`), `versionName 1.7.2`, `minSdk 26`, `targetSdk 37`, Compose + Navigation 3 (`app/build.gradle.kts:15-27`).

Reference icon: the icon in the dashboard header (`DashboardScreen.kt:283`).

---

## 1. Current launch flow

### 1.1 Which icon is where

| Surface | Asset | File and line | What it shows |
|---|---|---|---|
| Dashboard header (approved reference) | Compose wordmark `LogoStyle.REFINED_CARD_SPLITUP` | `DashboardScreen.kt:283` → `SplitUpLogo.kt:63-88`, `RefinedCardSplitUpWordmark` `SplitUpLogo.kt:100-246` | Card halves with the text **Split** / **Up**, chip, hologram, waves, cyan dots, drop shadow |
| Launcher icon | Adaptive icon | `AndroidManifest.xml:18-20` → `res/mipmap-anydpi/ic_launcher.xml:2-6`, `ic_launcher_round.xml:2-6` | Foreground `drawable/ic_launcher_foreground.xml:12-17` (card mark, **no ring, no text**) on dark navy gradient `drawable/ic_launcher_background.xml` |
| Splash icon (Android 12+) | Vector | `res/values/themes.xml:7` → `drawable/ic_app_logo.xml:18-23` | Card mark + cyan ring + cyan dots, **no text**, drawn on `#1D4ED8` |
| Splash icon (Android 8–11) | Vector in layer-list | `res/values/themes.xml:5` → `drawable/splash_background.xml:3-10` | Same `ic_app_logo`, 104dp, on `#1D4ED8` |
| Compose launch logo | Hand-built Compose | `MainActivity.kt:351` → `SplitUpLogo.kt:248-410` | A fourth rendering: card halves with **Split** / **Up**, 68dp high, width 260dp, other paddings/sizes |

**Answer: they are not the same image.** The header is a Compose wordmark with text and no ring. The launcher has no text and no ring, on a navy gradient. The splash has no text and adds a cyan ring, on flat blue. All four share the same basic card geometry (`ic_app_logo.xml:18-23`, `ic_launcher_foreground.xml:12-17`), but sizes, background, text and ring differ.

Also: `ic_launcher.xml:5` and `ic_launcher_round.xml:5` set `<monochrome>` to `@drawable/ic_launcher_foreground`, so `drawable/ic_launcher_monochrome.xml` is never used.

### 1.2 Cold start, step by step

1. **Process start — `SplitUpApplication.onCreate`** (`SplitUpApplication.kt:20-90`). Runs on the main thread before any activity:
   - installs the crash handler (`:29-32`, lightweight, sets a handler);
   - configures Firestore (`:37-41`);
   - restores saved FX rates (`:46-49` → `CurrencyApiService.kt:72-93` → `SyncPrefs.get` → `EncryptedPrefs.getPreferences`, which opens the Android Keystore master key and decrypts the prefs file);
   - initialises OneSignal and adds a click listener (`:55-88`).
2. **Starting window / system splash.**
   - **Android 8–11 (API 26–30):** the starting window uses `android:windowBackground = @drawable/splash_background` (`themes.xml:5`). That is a blue `#1D4ED8` layer with a 104dp `ic_app_logo` in the centre (`splash_background.xml:3-10`). It stays until the first Compose frame is drawn.
   - **Android 12+ (API 31+):** the system SplashScreen API uses `windowSplashScreenBackground = @color/splash_background` (`#1D4ED8`, `colors.xml:11`) and `windowSplashScreenAnimatedIcon = @drawable/ic_app_logo` (`themes.xml:6-7`). There is no `windowSplashScreenIconBackgroundColor`, no branding image, no `postSplashScreenTheme`, and no `androidx.core:core-splashscreen` dependency (`gradle/libs.versions.toml`, `app/build.gradle.kts`). The system hides the splash when the first frame is drawn.
   - The theme is `android:Theme.Material.Light.NoActionBar` in all modes (`themes.xml:4`). There is no `values-night/` folder, so dark-mode users get the same light parent and the same blue splash.
3. **`MainActivity.onCreate`** (`MainActivity.kt:68-77`). Adds `FLAG_SECURE`, calls `enableEdgeToEdge()`, then `setContent`.
4. **First composition** (`MainActivity.kt:78-239`).
   - `FinanceViewModel()` is created; its constructor opens `EncryptedPrefs` and reads prefs (`FinanceViewModel.kt:57-74`).
   - `AuthViewModel` computes `authState` synchronously (`AuthViewModel.kt:85-104`): signed-in → `Authenticated`; saved guest → `LocalDemo`; else `Unauthenticated`. There is no loading state on cold start.
   - `hasCompletedOnboarding` and `isCheckingCloudOnboarding` are read from plain prefs in composition (`MainActivity.kt:93-107`).
5. **Branching before the app UI** (`MainActivity.kt:200-239`).
   - **Signed-in user whose local onboarding flag is false** (new device, reinstall, some first launches): shows a full-screen `CircularProgressIndicator` (`MainActivity.kt:205-217`) while a Firestore `get()` runs with 5 attempts and exponential backoff (1.5 s, 3 s, 6 s, 12 s, 24 s) (`MainActivity.kt:109-155`). This can last up to ~46 s on a bad network.
   - **Signed-in user with onboarding flag true, or saved guest:** enters `SplitUpApp` (`MainActivity.kt:233`).
   - **Unauthenticated user:** `AuthScreen` (`MainActivity.kt:238`), which shows its own copy of the launch logo, `SplitUpLogo(style = ANIMATED_LAUNCH)` at 180dp width (`AuthScreen.kt:174-177`).
   - **Email verification pending:** `EmailVerificationScreen`.
6. **Compose splash inside `SplitUpApp`** (`MainActivity.kt:275, 342-363`). `isSplashFinished` is `remember { mutableStateOf(false) }`. Until it is true, the app draws a full-screen `Surface` in `MaterialTheme.colorScheme.background` (light `#F3F4F6` or dark `#0F172A`) with `AnimatedSplitUpLaunchLogo`, 260dp wide. Its timeline (`SplitUpLogo.kt:248-277`):
   - scale 0.2 → 1 with `spring(DampingRatioMediumBouncy, StiffnessLow)` (`:254-260`);
   - left/right card panels expand 0 → 1 with `tween(700, delayMillis = 100)` (`:262-265`);
   - content alpha 0 → 1 with `tween(500, delayMillis = 200)` (`:267-269`);
   - after a fixed `delay(1200L)`, `onAnimationFinished()` sets `isSplashFinished = true` (`:272-276`).
7. **Dashboard appears.** `NavDisplay` renders the initial `DashboardRoute` (`MainActivity.kt:747-843`). There is no entry transition for the first destination: the dashboard appears at once when the Compose splash is removed. On dashboard first composition:
   - the top bar shows the 24dp wordmark (`DashboardScreen.kt:283`);
   - the greeting starts empty and types itself, one character per 40 ms (`DashboardScreen.kt:261-269, 316`);
   - the start-up `LaunchedEffect` registers WorkManager jobs, starts notification listening, refreshes pending payments and logs in OneSignal (`MainActivity.kt:365-425`);
   - `PullToRefreshBox` wraps the list (`DashboardScreen.kt:341`).

### 1.3 Timing today

- Measured cold start (`am start -W`, force-stopped) in `docs/qa-report-1.6.3.md:354`: **548 ms (POCO)** and **567 ms (iQOO)**. That measures the first frame, which is still the splash, not usable dashboard content.
- Usable dashboard content for a returning guest/signed-in user is therefore about: starting window/system splash + first Compose frame + **1.2 s Compose splash** + greeting typing. In practice roughly **1.7–2.5 s** before the dashboard is usable on those phones, longer with slow encrypted-prefs/Keystore access or a cloud onboarding check.
- A new signed-in user can additionally wait on the cloud onboarding spinner before any UI.

### 1.4 Visible flashes and jumps today

1. **First brand frame is not the approved icon.** Splash shows the card mark + ring; the app then shows a different-looking animated wordmark.
2. **Background colour jump.** Blue `#1D4ED8` (system/starting window) → app background (`#F3F4F6` light or `#0F172A` dark) in the Compose splash (`MainActivity.kt:344-345`). In dark mode this is a bright blue → near-black flash.
3. **On the splash itself, half the logo disappears.** `ic_app_logo.xml:18` fills the left card half with `#1D4ED8`, the exact same colour as `splash_background` (`colors.xml:11`). The left half of the card is invisible on both Android 12+ (`windowSplashScreenBackground`) and Android 8–11 (`splash_background.xml`). Only the green right half, chip, dots, waves and ring show.
4. **Double splash.** Android 12+ system splash, then the Compose 1.2 s splash, then a hard cut to the dashboard.
5. **Logo size/position jump.** Splash mark is centred in a system icon container; Compose splash wordmark is 260dp wide, 68dp high, centred; dashboard header mark is small, top-left, and its real size is set by `titleMedium` text, not by `size = 24.dp` (see B17). Nothing is shared, so the eye sees three unrelated cuts.
6. **Status/nav bar appearance change.** The starting window/theme has no bar colour or icon-appearance settings. `enableEdgeToEdge()` runs in `onCreate` (`MainActivity.kt:73`), and icon appearance is applied only from a Compose `SideEffect` in `SplitUpTheme` (`Theme.kt:123-128`). The bars can change appearance at least once during launch.
7. **Greeting appears empty, then grows.** The dashboard enters with a blank greeting line; characters then appear and the header width changes every 40 ms (`DashboardScreen.kt:261-269`).

---

## 2. Findings and bugs

### B1. Header icon, launcher icon and splash icon are three different images — [medium]
- **Where:** header `DashboardScreen.kt:283` + `SplitUpLogo.kt:100-246`; launcher `AndroidManifest.xml:18-20` + `mipmap-anydpi/ic_launcher.xml:2-6` + `drawable/ic_launcher_foreground.xml:12-17` + `drawable/ic_launcher_background.xml`; splash `themes.xml:5-7` + `drawable/ic_app_logo.xml:18-23`; Compose splash `SplitUpLogo.kt:248-410`.
- **Why:** The user sees a ring-only card on the splash, a no-text card on the home screen, and a wordmark inside the app. Brand continuity is lost before the app opens.
- **Change:** Make `RefinedCardSplitUpWordmark` the single approved artwork. Export it as a vector drawable (or render the same Compose code) and use that one artwork for the splash and the launcher foreground, inside a background that gives contrast. Keep the ring out unless it is part of the approved mark.
- **Android versions:** Android 8–11 uses adaptive launcher icons and `windowBackground`; Android 12+ uses `windowSplashScreenAnimatedIcon` (masked to its icon shape) and `windowSplashScreenBackground`.

### B2. Splash background hides the left card half — [small]
- **Where:** `drawable/ic_app_logo.xml:18` (`#1D4ED8`) vs `res/values/colors.xml:11` `splash_background = #1D4ED8`; used by `themes.xml:6` and `splash_background.xml:4`.
- **Why:** On every Android version the cobalt left half of the logo is the same colour as the background, so it vanishes. The splash looks like a broken half-logo.
- **Change:** Use a dark navy background (like the launcher gradient) or a lighter splash background, or put the mark on the white/dark card backdrop. Keep the splash background a single flat colour for both themes if desired, but make sure every part of the mark contrasts.
- **Size:** small.

### B3. Compose splash adds a forced 1.2 s after the system splash — [medium]
- **Where:** `MainActivity.kt:342-363`; `SplitUpLogo.kt:272-276` (`delay(1200L)`); dashboard only composed after that (`MainActivity.kt:365` onwards).
- **Why:** The app is ready much earlier (measured cold start ~0.55 s to first frame, `docs/qa-report-1.6.3.md:354`) but is blocked behind a 1.2 s intro. With the system splash on Android 12+, the user waits twice. Users who open the app to enter an expense feel the delay.
- **Change:** Remove the hard `delay(1200L)`. Drop the Compose splash as soon as the first screen is composed and data is ready (or at most a short ≤300 ms content-ready crossfade). If an exit animation is wanted, tie it to completion of the hand-off animation, not a fixed timer.
- **Android versions:** Android 12+ already holds the system splash until the first frame; Android 8–11 holds the starting window until the first frame. A second Compose splash is visible on both.

### B4. Blue → app background flash and dark-mode splash mismatch — [small-medium]
- **Where:** `themes.xml:4-8` (always light parent, no `values-night`), `colors.xml:11`, `MainActivity.kt:344-345` (`Surface(color = MaterialTheme.colorScheme.background)`), `Theme.kt:55` light background `#F3F4F6`, `Theme.kt:87` dark background `#0F172A`.
- **Why:** The system splash is blue; the Compose splash and dashboard are light grey or deep slate. In dark mode this is a strong bright-to-dark flash and a whitish/blue flash at night. There is also no dark-mode splash asset choice.
- **Change:** Pick one launch background per theme (for example, brand blue in both, or dark slate in dark mode with a matching `values-night/themes.xml`). Make the Compose splash surface use the same colour as the system splash so there is no visible seam.
- **Android versions:** `windowSplashScreenBackground` is ignored below Android 12; there the `windowBackground` drawable is used. A `values-night` theme helps both.

### B5. Splash replays on rotation and configuration changes — [small-medium]
- **Where:** `MainActivity.kt:275` (`remember { mutableStateOf(false) }`); `AndroidManifest.xml:24-27` (no `configChanges`).
- **Why:** Rotating the phone, changing system dark mode, or another activity recreation restarts the 1.2 s splash and the app shows it again. It also replays the first-screen cut, which feels like the app restarted.
- **Change:** Remember the splash as finished for the process/session (for example `rememberSaveable` or an activity-level flag set after the first real frame), or remove the Compose splash. Do not tie it to a composable that is recreated with the activity.
- **Android versions:** All versions; activity recreation behaviour is the same.

### B6. Launch identity differs by entry path — [medium]
- **Where:** auth/onboarding branching `MainActivity.kt:200-239`; cloud onboarding spinner `MainActivity.kt:205-217`; AuthScreen logo `AuthScreen.kt:174-177`; pen-to-dashboard splash `MainActivity.kt:342-363`.
- **Why:** A returning guest gets the animated wordmark splash. A signed-in user whose onboarding flag is missing gets an unbranded centred spinner (`CircularProgressIndicator`) or no splash. A signed-out user lands on `AuthScreen`, which plays the launch animation again at a different size. The launch experience changes with account state and network.
- **Change:** Use one brand mark and one launch surface for all states. Show the mark (with a small progress indicator if needed) while checking cloud onboarding, instead of a bare spinner. Do not use the launch animation as a general screen logo on AuthScreen.
- **Android versions:** Same on all versions.

### B7. AuthScreen replays the launch animation without a completion handler — [small]
- **Where:** `AuthScreen.kt:174-177` uses `SplitUpLogo(style = LogoStyle.ANIMATED_LAUNCH)`; `SplitUpLogo.kt:79` calls `AnimatedSplitUpLaunchLogo(modifier = modifier)` with the default `onAnimationFinished = {}` (`SplitUpLogo.kt:250`).
- **Why:** The spring scale, 700 ms panel expand and 500 ms fade run every time the sign-in screen enters composition, and then the same logo sits still. The 1.2 s wait inside `AnimatedSplitUpLaunchLogo` (`SplitUpLogo.kt:272-276`) is wasted work because nobody listens to the callback.
- **Change:** Use the static approved wordmark on AuthScreen. If a welcome animation is wanted, drive it from the AuthScreen entrance and respect reduced motion. Remove or gate the internal delay when there is no callback.
- **Size:** small.

### B8. Status bar and navigation bar appearance is applied late — [small-medium]
- **Where:** `themes.xml:4-8` (no `windowLightStatusBar`, `statusBarColor`, `navigationBarColor`), `MainActivity.kt:73` (`enableEdgeToEdge()`), `Theme.kt:123-128` (`SideEffect` sets `isAppearanceLightStatusBars` / `isAppearanceLightNavigationBars` after composition).
- **Why:** The starting window and Android 12+ system splash use the XML theme, which has no explicit bar appearance. The app then switches edge-to-edge and sets icon appearance in Compose. On a blue splash, dark icons have poor contrast; the bars can flip colour between splash and app. In dark mode the XML parent is still `Material.Light`, so the starting window is light before the Compose dark theme appears.
- **Change:** Set bar colours/icon appearance explicitly in the theme (including a `values-night` version), and call `enableEdgeToEdge(statusBarStyle = …, navigationBarStyle = …)` with styles that match the chosen theme before `setContent`. Keep the Compose `SideEffect` for in-app theme changes.
- **Android versions:** Edge-to-edge is enforced on Android 15+ (API 35+, and this app targets 37); `enableEdgeToEdge` is still needed on older versions. System splash bar behaviour changed in Android 12 (system splash owns the starting window).

### B9. Edge-to-edge/inset handling is inconsistent between screens — [small-medium]
- **Where:** `MainActivity.kt:744` (`contentWindowInsets = WindowInsets(0, 0, 0, 0)`); `DashboardScreen.kt:273` (TopAppBar handles top), `DashboardScreen.kt:1160` (sheet `WindowInsets(0,0,0,0)`); `NotificationsScreen.kt:385, 438, 450`; `AuthScreen.kt:168` (`.systemBarsPadding()` but the screen also sits inside a Scaffold); `DashboardScreen.kt:1055` (`navigationBarsPadding()` on FAB container).
- **Why:** The outer Scaffold hands zero insets to every screen; each screen must apply its own. Some do via Scaffold defaults, some via manual padding, and the notification sheet gives up insets entirely. During launch and when the keyboard opens (`adjustResize`, `AndroidManifest.xml:27`), content can jump or sit under bars on Android 15+ where edge-to-edge is mandatory.
- **Change:** Define one inset policy: let each screen Scaffold consume system bars, use `navigationBarsPadding()` only for floating controls, and give the bottom sheet default `contentWindowInsets` or explicit safe-drawing padding. Test the dashboard and the notification sheet on Android 15+.
- **Android versions:** Android 15+ forces edge-to-edge for target 35+; Android 14 and below still allow opting out, but the app already opts in.

### B10. Main-thread work before and during the first frame — [medium]
- **Where:** `SplitUpApplication.kt:29-55` (crash handler, Firestore configure, `restorePersistedRates()` which opens `EncryptedPrefs`/Keystore, `OneSignal.initWithContext`); `MainActivity.kt:79` (`EncryptedPrefs.getPreferences` inside composition); `FinanceViewModel.kt:61-74` (another `EncryptedPrefs` open and reads in constructor); `AuthViewModel.kt:85-104` (prefs read in property initialiser).
- **Why:** `EncryptedSharedPreferences` creation and first decrypt do Keystore work and can take a noticeable part of cold start on low-end phones. Running it twice during composition (MainActivity + FinanceViewModel) plus OneSignal init in `Application.onCreate` blocks the first frame and can contribute to jank before the splash even exits.
- **Change:** Open encrypted prefs once (singleton/application scope) and move it off the main thread with a loading gate that shows the brand mark; defer OneSignal init and FX restore to after first frame (`LaunchedEffect` / background dispatcher); avoid opening the same prefs file from both `MainActivity` and `FinanceViewModel`.
- **Android versions:** All versions; Keystore cost is worse on older/low-end devices.

### B11. Greeting typewriter animation runs on every dashboard entry and causes layout growth — [small]
- **Where:** `DashboardScreen.kt:261-269` (`displayedGreeting = ""`, loop with `delay(40L)`), rendered at `DashboardScreen.kt:316`.
- **Why:** After the splash the greeting starts blank and types out over up to ~0.8 s for long names. The text width changes every 40 ms, causing recomposition/layout of the top bar. It is not disabled when animations are off. It also reads as a second intro after the splash.
- **Change:** Show the full greeting immediately with a short fade/slide (≤180 ms), or animate only opacity, not width. Never start from an empty string.
- **Size:** small.

### B12. Fixed `delay()` calls ignore animator duration scale and reduced motion — [medium]
- **Where:** `SplitUpLogo.kt:274` (`delay(1200L)`), `DashboardScreen.kt:266` (`delay(40L)`), `DashboardScreen.kt:347` (`delay(600)`), `AuthViewModel.kt:163` (4 s verification poll, not animation), `GroupDetailScreen.kt:624-627` (manual blink via `Animatable` tween) — the animation specs in Compose follow system animation scale, but the hard-coded coroutine delays do not.
- **Why:** With Android "Remove animations" / animator duration scale 0 (Developer options or accessibility), Compose tweens/springs collapse to instant, but the launch still waits 1.2 s, pull-to-refresh still spins 600 ms, and the greeting still types. Motion policy is inconsistent.
- **Change:** Remove the hard delays; make the splash finish on content readiness. Read the system animation scale (or `LocalMotionDurationScale` where available) and gate the greeting, shimmer, pulse, confetti and any non-essential motion with a single helper policy. Never use `delay()` as an animation timer.
- **Android versions:** Animator duration scale exists on all versions; Android 12+ "Remove animations" accessibility setting sets it to 0.

### B13. Pull-to-refresh behaves differently on Dashboard and Groups — [medium]
- **Where:** Dashboard `DashboardScreen.kt:341-351` (`isRefreshing = true`, `refreshData()`, fixed `delay(600)`, `isRefreshing = false`); Groups `GroupsScreen.kt:194-200` (`isRefreshing = true`, `refreshData()`, immediately `isRefreshing = false`).
- **Why:** Dashboard always spins at least 600 ms even when refresh is instant. Groups hides the indicator in the same frame, so the refresh looks like nothing happened. The fixed 600 ms delay does not respect reduced motion and cannot be cancelled cleanly if the screen leaves.
- **Change:** Use one pattern: run the suspend refresh, keep the indicator visible while the refresh work or a short minimum (e.g. 300 ms) is active, and stop based on actual completion, not animation time. Make `refreshData()` suspending or await its completion.
- **Size:** medium.

### B14. Expand/collapse stacks two height animators on one card — [small-medium]
- **Where:** Dashboard `ExpenseItemCard`: `animateContentSize(spring(DampingRatioNoBouncy, StiffnessMediumLow))` on the Column at `DashboardScreen.kt:1514` and an inner `AnimatedVisibility(expandVertically(tween(250)) + fadeIn(250) / shrinkVertically(200) + fadeOut(150))` at `DashboardScreen.kt:1602-1605`. Same pattern in Group Detail: `GroupDetailScreen.kt:1131` and `:1272-1276`.
- **Why:** Both the parent and the child animate height, so the expansion is slowed/softened by two spring/tween specs fighting, with extra measure/layout passes. The chevron icon also switches instantly (`ExpandMore`/`ExpandLess`) instead of rotating. Detail expansion feels sluggish compared with the rest of the app.
- **Change:** Pick one height animator. Prefer the outer `animateContentSize` with a short spec and make the inner `AnimatedVisibility` fade only, or remove `animateContentSize` and keep `AnimatedVisibility`. Add a 200 ms rotation to the chevron. Use the same spec for Dashboard and Group Detail.
- **Android versions:** Same on all versions.

### B15. Manual back handling bypasses predictive back progress — [medium]
- **Where:** `MainActivity.kt:615-622` (`BackHandler` manually pops `backStack`); `MainActivity.kt:806-843` (`predictivePopTransitionSpec` duplicates `popTransitionSpec`); `MainActivity.kt:1365-1367` (tour `BackHandler`); `AndroidManifest.xml` has no `android:enableOnBackInvokedCallback` (default for target 36+ is enabled).
- **Why:** On Android 14/15/16+, the system back gesture can show a live preview. A plain `BackHandler` does not report gesture progress, so the in-app `predictivePopTransitionSpec` never drives a preview; the screen animates only after the gesture completes. The user sees the system edge swipe and then a separate 300 ms slide. Custom back also runs for the demo tour, which can hide the mismatch.
- **Change:** Let Navigation 3 / the back stack expose the predictive back state, or remove the custom `BackHandler` for stack pops and rely on Navigation3's back handling with the same transition spec. Ensure `predictivePopTransitionSpec` uses the shared spec and is seekable if possible. Keep a custom handler only for the tour, with a clear commit/cancel path.
- **Android versions:** Predictive back preview is user-available on Android 14+; Android 13 and below use the legacy back event. On Android 16+ with target 36+, predictive back is on by default.

### B16. Themed (monochrome) launcher icon is misconfigured — [small]
- **Where:** `mipmap-anydpi/ic_launcher.xml:5` and `ic_launcher_round.xml:5` point `<monochrome>` to `@drawable/ic_launcher_foreground`; `drawable/ic_launcher_monochrome.xml` exists but is never referenced; inside it, cutouts are opaque `#FFFFFF` fills (`ic_launcher_monochrome.xml:34-57`).
- **Why:** On Android 13+ themed icons, the system tints the monochrome layer. Pointing at the multicolour foreground makes the icon ignore the theme or look wrong; opaque white shapes render as solid blobs instead of cutouts (monochrome uses alpha, not colour).
- **Change:** Point `<monochrome>` to `@drawable/ic_launcher_monochrome`, and make cutouts transparent (no fill / even-odd path) rather than white. Because the approved mark has two halves and text, decide whether the themed icon uses the card mark only.
- **Android versions:** Themed icons exist on Android 13+. Android 8–11 ignores `<monochrome>` and uses the adaptive foreground/background.

### B17. The header logo's `size` parameter is ignored — [small-medium]
- **Where:** `SplitUpLogo.kt:63-88` (the function is annotated `@Suppress("UNUSED_PARAMETER")` and passes `modifier` to `RefinedCardSplitUpWordmark`); `RefinedCardSplitUpWordmark` at `SplitUpLogo.kt:100-113` uses `widthIn(max = 160.dp)`, `height(IntrinsicSize.Min)` and `titleMedium` text.
- **Why:** `SplitUpLogo(size = 24.dp, …)` in the dashboard header (`DashboardScreen.kt:283`) does not produce a 24dp icon; its real height comes from text and padding, and its width is intrinsic. Any matched-scale splash hand-off needs a known target size. The splash's 260dp width and dashboard's intrinsic width cannot be matched as-is.
- **Change:** Give the wordmark a real size contract (for example, a canonical aspect ratio and an explicit height or scale factor), and use the same size source for the splash and the header. Then measure the header's bounds with `onGloballyPositioned` for the hand-off.
- **Size:** small-medium.

---

## 3. Transition improvements

### T1. Centralize and harmonize Navigation 3 transition specs — [small-medium]
- **Where:** `MainActivity.kt:750-843`. `transitionSpec`, `popTransitionSpec` and `predictivePopTransitionSpec` repeat the same three branches: push `slideInHorizontally(tween(300)) + fadeIn(300)` / `slideOutHorizontally(tween(300)) + fadeOut(300)` (`:770-776`); Notifications vertical `slideInVertically(tween(350)) + fadeIn(300)` / `slideOutVertically(tween(350), -fullHeight/4) + fadeOut(300)` (`:752-760`, `:781-789`, `:808-816`); top-level tabs `fadeIn(220, delay 70) + scaleIn(0.94, 220, delay 70)` / `fadeOut(90)` (`:761-767`, `:790-796`, `:817-823`).
- **Why:** Durations differ by route type (300, 350, 220+70, 90) and no easing is set (default appears). Three copies mean a change in one branch can drift from the others. Tabs can feel slow because of the 70 ms delay on every switch.
- **Change:** Define one shared motion spec object (for example push 280 ms emphasized decelerate, pop 240 ms, tab fade-through 200 ms without delay, modal 300 ms). Reuse it in all three slots and in the tour/sheets. Keep the same easing family (Material `FastOutSlowInEasing` / emphasized curves).
- **Android versions:** Navigation 3 transitions are Compose-side and behave the same on all versions; predictive back behaviour depends on the OS version (see B15).

### T2. Top-level shortcuts are treated as tabs, not detail pushes — [small]
- **Where:** `MainActivity.kt:691-731` (bottom nav and shortcut callbacks that `backStack.clear()` then add a top-level route); `MainActivity.kt:844-850` (`onNavigateToPersonalExpenses` from Dashboard clears and pushes both routes); `MainActivity.kt:1420-1424` (`isTopLevelTabTransition` returns true whenever both ends are in the top-level set).
- **Why:** "View all" from the Dashboard to Personal Expenses or Groups uses `backStack.clear(); backStack.add(DashboardRoute); backStack.add(PersonalExpensesRoute)` and therefore gets the tab fade-through, while a group detail from the same screen gets a horizontal push. The back stack loses the previous tab state, so Back returns to the Dashboard rather than the previous tab. The motion says "tab switch" when the action was a drill-in.
- **Change:** Decide one model: keep the four tabs mounted (or preserve back stack) so tab switches are fade-through and drill-ins are pushes. For "View all" either treat it as a drill-in (push, horizontal slide, back returns to Dashboard) or keep the tab fade but preserve tab history. Apply the same to Groups shortcuts (`:861-864`) and settings paths.
- **Size:** small.

### T3. Notification screen and dead bottom-sheet duplicate — [small]
- **Where:** Notifications route via `MainActivity.kt:750-760` and `:780-789`; legacy `NotificationTraySheet` in `DashboardScreen.kt:160, 1131-1140, 1146-1338` (`ModalBottomSheet` with `skipPartiallyExpanded = true`, `contentWindowInsets = WindowInsets(0,0,0,0)` at `:1155-1160`); `showNotificationsSheet` is never set to `true` anywhere in the codebase (only read and set to `false` at `:1136, 1139`).
- **Why:** The bottom sheet is dead code. If it is re-enabled, it will present a full-height sheet with zero insets, which behaves differently from the full-screen Notifications route (vertical slide from the bottom). The notification button in the dashboard opens the route (`DashboardScreen.kt:327-335`), so the sheet is unused but still compiled and confusing.
- **Change:** Delete the sheet, or map it to a proper partially expanded sheet and use it instead of the route. Keep one notification surface with one transition.
- **Size:** small.

### T4. Dialog and sheet motion is ad hoc — [small-medium]
- **Where:** ~30 `AlertDialog` usages rely on Material 3 defaults (for example `DashboardScreen.kt:1078`, `GroupDetailScreen.kt:1461, 1547, 1603, 1728`, `SettingsScreen.kt:616, 639`, `DataManagementScreen.kt:597-838`); custom celebrate dialog `GroupDetailDialogs.kt:827-855` (emoji scale `animateFloatAsState` at `:833-839`, `ConfettiBurst` at `:847`); `ConfettiBurst` runs a fixed 1.4 s animation (`CommonComponents.kt:58-76`); `NotificationTraySheet` at `DashboardScreen.kt:1155-1160`.
- **Why:** M3 dialogs animate with the system's default; the settle-up dialog adds its own spring/scale and confetti. On slow devices the confetti and the dialog enter can overlap. Confetti ignores reduced motion and runs even if animations are off.
- **Change:** Keep M3 defaults for standard dialogs. For the settle-up celebration, start confetti after the dialog is visible, shorten it to ≤900 ms, and skip it when reduced motion is requested or animator scale is 0. Give sheets/ dialogs one consistent enter/exit spec. Verify all dialogs dismiss with back gesture consistently.
- **Android versions:** Same on all versions.

### T5. Amounts, charts and progress bars animate too long and differently — [medium]
- **Where:** `AnimatedAmountText` 850 ms (`CommonComponents.kt:212-268`, spec at `:243-251`); donut chart resets to 0 and sweeps 1000 ms on every `spendingExpenses` change (`SpendingChartComponent.kt:69-76`); budget bar 900 ms with 120 ms delay (`BudgetScreen.kt:216-224`); insights category progress 800 ms (`SpendingChartComponent.kt:416-420`).
- **Why:** Each surface uses a different duration. Charts and bars restart from zero every time the screen recomposes with new data or a filter changes, even when only one category changed. 850–1000 ms is long for frequent money updates and slows the dashboard appearance after launch.
- **Change:** Use one amount/bar duration (350–450 ms, emphasized decelerate). Keep `AnimatedAmountText`'s first-frame-value behaviour (it already shows the value at once, `CommonComponents.kt:229-236`) and shorten later changes. Animate the donut from the previous fractions to the new ones instead of 0 → 1 on every change; show bars at their values on first render and animate only updates.
- **Android versions:** Same on all versions.

### T6. List/card appearance and empty states — [small-medium]
- **Where:** `.animateItem()` on Dashboard filters `DashboardScreen.kt:915`, expenses `:980`, groups `:1021`; Groups `GroupsScreen.kt:276, 355`; Budget `BudgetScreen.kt:159`; Subscriptions `SubscriptionsScreen.kt:181`; Insights `InsightsScreen.kt:235`; FindFriends `FindFriendsScreen.kt:209`; Notifications `NotificationsScreen.kt:535-536, 687-688`. `EmptyStateComponent` `EmptyStateComponent.kt:28-39` fades/slides whenever it enters composition.
- **Why:** Reorder/insert animations exist, but first content after launch appears all at once with no gentle hierarchy, and empty states replay their entrance whenever a list becomes empty. Default `.animateItem()` timing is not standardized with the rest.
- **Change:** Add at most a short capped entrance for the first dashboard frame (top bar/hero card only, ≤180 ms, no stagger longer than ~120 ms total). Keep `.animateItem()` for mutations. Make `EmptyStateComponent` animate only on first composition per screen, not every time it appears.
- **Android versions:** Same on all versions.

### T7. Button and press feedback is mixed — [small-medium]
- **Where:** Custom FAB press scale and rotation spring `DashboardScreen.kt:1346-1360, 1470-1478`; haptics on speed-dial actions `:1379-1430`; elements with `indication = null` (no ripple) at `DashboardScreen.kt:764-765` (pager dots), `:1043-1044` (FAB scrim), `DemoTourOverlay.kt:171-172` (tour scrim); `SwipeToDismissBox` uses haptic at settle `CommonComponents.kt:305-319`.
- **Why:** The FAB has a bouncy rotation (`DampingRatioMediumBouncy, StiffnessLow`) while the rest of the app uses calm fades/pushes. Pager dots have no press feedback at all. Swipe actions fire the haptic and action as soon as `targetValue` changes (`CommonComponents.kt:305-319`), not when the row settles, so it can feel early.
- **Change:** Use a calmer FAB rotation spring (`DampingRatioNoBouncy, StiffnessMediumLow`, ~250 ms) and keep press scale. Give pager dots a ripple or pressed scale. Trigger swipe actions after settle/animation threshold with a confirm dialog where needed. Reserve haptics for meaningful actions.
- **Android versions:** Same on all versions.

### T8. Infinite loading/shimmer animations have different speeds and never stop — [small]
- **Where:** `LoadingAnimationComponent.kt:19-49` (three dots 600 ms, delays 200/400); `ShimmerPlaceholder.kt:28-40` (1200 ms linear sweep); `GroupsScreen.kt:660-671` (1000 ms alpha pulse); `DemoTourOverlay.kt:134-152` (1000 ms pulse); dashboard `BudgetAndCategoryAnalyticsCard` uses `ShimmerCardPlaceholder` while loading.
- **Why:** Three different loop styles (bounce dots, linear sweep, alpha pulse) and speeds. They continue even when off-screen or when animations are disabled (Compose infinite transitions follow scale, but a shimmer used inside lists can keep scheduling frames). They are also inconsistent in look.
- **Change:** Keep one shimmer style and one pulse duration (for example 1000–1200 ms). Gate all infinite motion behind the reduce-motion helper; show static placeholders when motion is off. Prefer real content skeletons over branded loading animation on first frame.
- **Android versions:** Same on all versions.

### T9. Theme switch has no transition — [small]
- **Where:** `Theme.kt:105-136` (`SplitUpTheme` swaps `LightColorScheme` / `DarkColorScheme` immediately); `SettingsScreen.kt:365-392` (`updateThemeMode` calls); `FinanceViewModel.kt:330-334`.
- **Why:** Changing theme in Settings repaints every surface instantly. The status bar icon appearance updates via `SideEffect` in the same frame. This is acceptable and preferable to a slow crossfade, but a short colour crossfade (or an animated colour scheme) would feel more finished; more important, ensure it does not flash white in dark mode.
- **Change:** Optional small colour crossfade of background/surface over ~200 ms, or leave instant for clarity. Ensure `windowBackground`/bars update with the theme. Do not trigger splash or activity recreation for an in-app theme change.
- **Size:** small.

---

## 4. New animation ideas (approved icon carries the launch)

### N1. One approved mark everywhere — [medium]
- **Where:** replace the header-only Compose wordmark (`SplitUpLogo.kt:100-246`) as the single source; align `ic_app_logo.xml`, `ic_launcher_foreground.xml`, `splash_background.xml`, `themes.xml:5-7`.
- **What:** Export/derive the approved header mark into one vector icon and one Compose component. Use the same silhouette, colours, proportions and optional ring decision on splash, launcher, header, AuthScreen and AboutScreen. On splash, put it on a background that shows both card halves (for example dark navy `#0F172A` or a light card backdrop), never on the left half's own `#1D4ED8`.
- **Why:** The launch then starts with the same image the user sees at the top of the dashboard. This is the base for a smooth hand-off.
- **Android versions:** Android 12+ system splash masks the icon to a circle/rounded shape; keep the mark in the centre safe zone. Android 8–11 uses the full adaptive icon/`windowBackground`.

### N2. Splash-to-header hand-off (matched bounds) — [large]
- **Where:** `MainActivity.kt:342-363` (Compose splash), `DashboardScreen.kt:283` (header target), `SplitUpLogo.kt` (logo).
- **What:**
  1. On Android 12+ use `androidx.core:core-splashscreen` (not currently a dependency) with `installSplashScreen()`, keep the splash until the dashboard's first frame is ready, and use `setOnExitAnimationListener` to animate the system splash icon to the measured header position. Specify the shared exit animation (scale + translation) and `postSplashScreenTheme` so the activity theme is no longer the splash theme.
  2. On Android 8–11 the starting window cannot animate out; use a Compose overlay that starts at the same centre position/size as the `windowBackground` logo (104dp at `splash_background.xml:7-8`) and animates to the header's measured bounds with `onGloballyPositioned`, or use `SharedTransitionLayout` / `sharedElement` if the Compose version supports it (`composeBom = 2026.05.01`, `gradle/libs.versions.toml:20`).
  3. Use a 250–320 ms emphasized curve. No 1200 ms hold.
- **Why:** Removes the double splash and the size/colour jump. The eye follows the icon from the splash into the header.
- **Android versions:** `SplashScreen` exit listener works on Android 12+; on older versions emulate with the overlay. Also handle the "onboarding spinner" and AuthScreen paths with the same mark, or skip the hand-off when the first screen is not the dashboard.

### N3. Calm name and content reveal — [medium]
- **Where:** replace `AnimatedSplitUpLaunchLogo` timeline (`SplitUpLogo.kt:248-277`) and greeting typewriter (`DashboardScreen.kt:261-269`); dashboard content in `MainActivity.kt:342-363`.
- **What:** After the icon lands in the header, fade in the app name once (≤180 ms, small upward drift ≤8dp) and crossfade the dashboard content in (≤220 ms). Use the existing first-frame value for amounts (keep `AnimatedAmountText` instant on first draw, `CommonComponents.kt:229-236`). If the dashboard data is not ready, show skeleton rows in place of the list instead of holding the splash.
- **Why:** Keeps the launch fast and calm. Usable content appears in one motion instead of three cuts. Total added time after first frame should stay ≤300 ms.
- **Android versions:** Same on all versions.

### N4. Shared axis motion for tabs and detail pushes — [small-medium]
- **Where:** `MainActivity.kt:750-843` (NavDisplay specs), `DemoTourOverlay.kt:224-246` (tour AnimatedContent 350 ms), `AuthScreen.kt:223-225` (auth tab switch default fade).
- **What:** Adopt Material shared axis: top-level tab changes use shared axis X/Z fade-through 200–240 ms without the 70 ms delay; dashboard → group/expense/settle/settings use shared axis X forward/pop 260–300 ms; notifications uses shared axis vertical (or shared axis Z dialog-style) consistently. Use one spec table. The demo tour uses the same page-transition timing as tabs.
- **Why:** The app currently mixes fade-scale tabs, horizontal push, vertical notifications and uncustomised fades. One motion language feels intentional and makes the reduced-motion fallback simple.
- **Android versions:** Compose-driven; same on all versions.

### N5. Reduced-motion policy from the system setting — [medium]
- **Where:** new motion helper used by `SplitUpLogo.kt:272-276`, `DashboardScreen.kt:266, 347`, `CommonComponents.kt:58-76` (confetti), `ShimmerPlaceholder.kt:28-40`, `LoadingAnimationComponent.kt:19-49`, `DemoTourOverlay.kt:134-152`, `GroupDetailDialogs.kt:833-855`.
- **What:** Read the platform animation scale (`Settings.Global.ANIMATOR_DURATION_SCALE` or Compose `LocalMotionDurationScale`). When it is 0: skip the splash hold and hand-off scale/translate, show full greeting at once, skip confetti, show static shimmer/placeholders, keep state changes instant. When it is 0.5: animations naturally run faster in Compose; make sure fixed delays do not remain fixed.
- **Why:** Accessibility and battery saver users expect less motion. Today the 1.2 s splash and 600 ms refresh ignore the setting.
- **Android versions:** Available on all supported versions; Android 12+ exposes "Remove animations".

### N6. Settlement success celebration with restraint — [small]
- **Where:** `GroupDetailDialogs.kt:827-855`, `CommonComponents.kt:58-76`.
- **What:** Confetti only after the settle-up dialog is fully visible, max ~900 ms, small particle count (36 is fine), skip entirely under reduced motion. Keep dialog scale/fade as M3 default.
- **Why:** The current burst can start before the dialog settles and ignores motion settings; restrained timing feels calmer for a finance app.
- **Android versions:** Same on all versions.

### N7. Optional Android 12+ branded splash — [small/medium]
- **Where:** `themes.xml:4-8`; add `windowSplashScreenBrandingImage` / icon background only if desired.
- **What:** If the system splash must show a name, use a simple bottom branding image with "SplitUp" (provided as a drawable) instead of relying on the Compose splash. Keep the centre icon as the approved mark. Do not add a long animation; Android 12+ holds it only until first frame.
- **Why:** Gives name + icon on Android 12+ without a second Compose intro. On Android 8–11, rely on the `windowBackground` and the dashboard reveal.
- **Android versions:** Branding image supported on Android 12+ only.

---

## 5. Suggested order

1. **Fix the splash artwork and launcher assets (B1, B2, B4, B16).** Small–medium. Fastest visible win: one approved mark, a background where both halves show, a dark-mode splash colour, and a correct monochrome layer. No behaviour change needed.
2. **Remove the double splash and fixed 1.2 s hold; add content-ready gating and reduced-motion policy (B3, B5, B6, B12, N3, N5).** Medium. Make the app usable as soon as the first screen is ready; respect animator scale 0; stop replaying splash on rotation.
3. **Tune the launch theme and bars, then do the matched hand-off (B8, B9, N2).** Medium–large. After the visual fixes and timing, add `postSplashScreenTheme` / explicit bar styles and the icon-to-header hand-off (Android 12+ via SplashScreen exit listener; Android 8–11 via overlay). Only worth doing after the icon is unified.
4. **Cut main-thread startup work (B10).** Medium. One encrypted-prefs open, defer OneSignal/FX restore, avoid duplicate prefs access from Activity and ViewModel. Improves first frame and jank on low-end phones.
5. **Unify navigation and back motion (T1, T2, T3, T4, B15).** Medium. One transition table, predictive-back support, remove the dead notification sheet, consistent dialogs/sheets.
6. **Align micro-interactions and timings (B11, B13, B14, T5, T6, T7, T8, T9, N4, N6).** Small–medium each. Greeting fade, real pull-to-refresh completion, single expand animator + chevron rotation, shorter amount/chart updates, one shimmer style, calmer FAB motion, optional theme fade.

---

## Summary of Android version differences

- **Android 8–11 (API 26–30):** launcher uses adaptive icon (`ic_launcher.xml`); cold-start splash is `windowBackground` layer-list (`splash_background.xml`), held until the first drawn frame; no system splash exit animation, no themed icons, no predictive back preview.
- **Android 12+ (API 31+):** system SplashScreen uses `windowSplashScreenBackground` / `windowSplashScreenAnimatedIcon` from `themes.xml`; icon is masked/scaled by the system; supports icon background, branding image and exit animation listener (with `core-splashscreen`); "Remove animations" sets animator scale to 0; Android 12+ also supports splash icon animation duration (the system controls the default unless set).
- **Android 13+ (API 33+):** themed (monochrome) launcher icons use `<monochrome>` (currently misconfigured, B16); notification permission prompt exists (already handled by the dashboard rationale, not launch).
- **Android 14+ (API 34+):** predictive back preview is user-available; custom `BackHandler` bypasses the live preview (B15).
- **Android 15+ (API 35+):** edge-to-edge is enforced for target 35+; this app targets 37, so insets must be correct on all screens (B9), and status/navigation bar colours are transparent by default.
- **Android 16+ (API 36+):** predictive back is enabled by default for target 36+ apps; `enableOnBackInvokedCallback` is not set in the manifest, so the custom back handling should follow the predictive contract.
