# SplitUp launch check — POCO 25053PC47G (serial 304018ed)

Date: 2026-12-16. Version unchanged: 1.7.2 (versionCode 28).

The recordings and screenshots below were captured with a temporary QA build that had
`FLAG_SECURE` disabled, because `FLAG_SECURE` blacks out the app window in `screencap`
and `screenrecord`. The final release APK has `FLAG_SECURE` restored; see
`final-release-secure-screencap.png`.

## New launch reveal

The system splash icon is now the centre dotted seam only (`ic_splash_seam`). The
Compose hand-off overlay starts with the seam, then:

1. the blue half grows left and the green half grows right from the centre seam
   (`ic_splitup_mark_blue`, `ic_splitup_mark_green`);
2. the SplitUp text and small objects fade in (`ic_splitup_mark_details`);
3. the finished mark glides to the dashboard header, as before.

Measured on the POCO: the reveal took about 607 ms from the first overlay frame to the
end of the details fade; the glide took about 294 ms; the background reveal and hold
took about 290 ms. In the final run no `Choreographer: Skipped ... frames` message was
logged. `dumpsys gfxinfo` after the run showed 10 janky frames out of 148 (90th
percentile 12 ms); the remaining outliers are the first frame during cold start.

The launcher icons are unchanged (`ic_launcher_foreground.xml` is still the launcher
foreground). Light and dark splash backgrounds and the status bar are unchanged.

## Cold start — light theme

- `light-cold-start.mp4` — force-stop, launch, screen recording.
- `light-handoff-contact.jpg` — sampled frames: seam, growing halves, details fade,
  glide to header, dashboard.
- `light-dashboard.png` — light dashboard after the launch.

The mark lands on the dashboard header bounds (`45,170–497,317` px). No blank frame
and no duplicate logo were seen. The dark navy splash changes to the light dashboard
through the end-of-hand-off background reveal; the status bar is clean.

## Cold start — dark theme

- `dark-cold-start.mp4` — force-stop, launch, screen recording in dark mode.
- `dark-handoff-contact.jpg` — sampled frames of the same reveal in dark mode.
- `dark-dashboard.png` — dark dashboard after the launch.

The splash background matches the dark dashboard background, so there is no colour
flash. The mark stays visible through the hand-off and lands on the header.

## System animations off (reduced motion)

- `animations-off-cold-start.mp4` — `animator_duration_scale = 0`, force-stop, launch.
- `animations-off-contact.jpg` — sampled frames: the finished mark is shown at the
  centre with no reveal or glide, then the dashboard opens.
- `animations-off-dashboard.png` — dashboard after the launch.

No reveal animation and no glide run. The system splash still shows the static seam
before the first app frame; after that the finished mark is shown at once. The setting
was restored to `1.0` afterwards.

## Rotation

- `rotation-before.png` — portrait dashboard before rotating.
- `rotation-landscape.png` — landscape after rotating.
- `rotation-portrait.png` — portrait after rotating back.

From the earlier check: the hand-off does not replay and does not stay on screen after
either rotation (`savedInstanceState != null` skips it, and the process `handoffShown`
flag is also set).

## Deep link

- `deeplink-warm.png` — warm `splitup://open` with `extra_target_screen=settings`
  while the app is running; the Settings screen opens.
- `deeplink-cold.png` — cold `splitup://open` with `extra_target_screen=settings`;
  the launch reveal runs once and the Settings screen opens.

The deep-link block now reads `extra_target_screen`, `extra_group_id` and
`extra_category` before it clears the intent extras. A cold `splitup://open` with
`extra_target_screen=personal_expenses` and `extra_category=Food` also opened the
Personal Expenses screen filtered to Food. A warm deep link does not replay the
hand-off, because of the process-level `handoffShown` flag.

## Large text and narrow width

- `large-text-1.5x.png`, `large-text-1.5x-header.jpg` — `font_scale = 1.5`.
- `large-text-2.0x.png`, `large-text-2.0x-header.jpg` — `font_scale = 2.0`.
- `narrow-width-density600.png`, `narrow-width-density600-header.jpg` — density 600
  (narrower dp width), font scale 1.0.

From the earlier check: the header logo stays intact in all three cases, and the
greeting uses one line with ellipsis. The filter-chip row still clips at the right
edge at 2.0x font scale and at density 600; it was left unchanged for now.

## Launcher icons

- `launcher-themed-drawer.png`, `launcher-themed-icon-crop.png` — app drawer with the
  POCO launcher icon style set to **Themed**.
- `launcher-default-drawer.png`, `launcher-default-icon-crop.png` — app drawer with
  the icon style set to **Default**.
- `launcher-themed-restored.png` — drawer after the check, with the icon style restored
  to **Themed**.

The POCO launcher only offers round masks here; the square WebP asset exists but was
not shown by this launcher.

## Cold-start work moved off the first frames

- `DashboardScreen` does not collect the dashboard Room flows, notifications or the
  greeting typewriter until `LaunchHandoffTarget.handoffShown` is true; the header
  (logo bounds) still composes immediately so the hand-off target is known.
- `FinanceViewModel` no longer starts Firestore sync, realtime group listeners,
  contact-joined checks, registered-user lookup, approval collectors or
  `CategoryDetector.init` in `init`; all start from `startDeferredLaunchWork()` after
  the hand-off.
- `MainActivity` and `SplitUpApp` wait for `awaitLaunchReady()` before Firestore
  sync, WorkManager scheduling, OneSignal login, incoming-notification listeners and
  pending-payment refresh.

## Final release

- `final-release-secure-screencap.png` — screenshot of the installed final release
  APK. The app window is fully black, which confirms `FLAG_SECURE` is active (only the
  system battery icon in the status bar has non-black pixels).

`testDebugUnitTest`, `lintDebug` and `assembleRelease` passed. The final release APK
was built with the repo release key and installed with `install -r` (data kept).
Version remains 1.7.2 (28). System settings were restored: night mode `auto`, animator
scale `1.0`, font scale `1.0`, density `452`, auto-rotate on, rotation 0, launcher icon
style Themed (unchanged).

## Still not right

- The filter-chip row still clips at 2.0x font scale and at density 600; left
  unchanged for now as requested.
- With reduced motion the static system splash still shows the seam before the first
  app frame, then the finished mark appears at once with no animation.
- The square launcher icon shape was not shown by the POCO launcher.
- Cold start still takes about 0.6 s before the system splash exits; the reveal and
  glide then run without skipped-frame logs.
