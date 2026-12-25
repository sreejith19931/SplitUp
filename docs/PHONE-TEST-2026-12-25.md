# Phone test — 25 December 2026

> **Scope:** the pending (post-1.7.6-release) fixes in the two commits after
> `52631ed` — `5ffb6d6` (dashboard budget rows + PDF pluralization) and
> `10a8d0d` (Archive Group confirmation + Add Subscription FAB label) —
> plus a regression pass. The full 1.7.2 test history is in
> `docs/PHONE-TEST-2026-12-16.md`.

Device: POCO F7 (`25053PC47G`, serial `304018ed`, Android 17), connected over
adb-tls. The iQOO phone was not used.
Branch: main (`10a8d0d`). Version `1.7.6` (versionCode 32), unchanged.

## Build and install

- `./gradlew assembleRelease testDebugUnitTest` -> **BUILD SUCCESSFUL**
  (34 s). The APK on disk before this build (15:03) predated both fix
  commits, so it was rebuilt.
- Installed with `adb install -r "app/build/outputs/apk/release/SplitUp v1.7.6.apk"`
  -> **Success**. `firstInstallTime` stayed `2026-12-24 23:52:30` (data kept);
  `lastUpdateTime=2026-12-25 17:44:29`.
- App relaunched clean to the dashboard (pid 21041). Account
  Sreejith Rajagopalan / punartham1993@gmail.com, Total Personal Spent
  €501,15 and groups Saturday Plan / Hannover Trip unchanged.

## Pending fixes tested

| # | Fix | Result |
|---|-----|--------|
| 1 | Dashboard budget rows show budget use; no-budget rows say "no budget set" with no bar | **PASS** |
| 2 | PDF preview member/transfer counts use plurals (1 member / 1 transfer / 0 transfers) | **PASS** |
| 3 | Archive Group asks for confirmation; Cancel leaves the group untouched | **PASS** |
| 4 | Add Subscription FAB carries the "Add Subscription" screen-reader label | **PASS** |

### 1. Dashboard budget rows — PASS

Scrolled the dashboard category rows (This Month):

- Food & Dining: `€8,30 / €400 (2%)` — budget use, not share of total.
- Transport: `€95,26 / €200 (47%)` — the exact case from the changelog
  (previously printed 33% share-of-total).
- Groceries, Travel, Health & Wellness, Education, Other, Settlement:
  `€X spent · no budget set` with no `/ €0 (...%)` suffix.

### 2. PDF preview plurals — PASS

- Saturday Plan (3 members, 1 pending peer transfer): preview showed
  `3 members` and `1 transfer`.
- Hannover Trip (1 member, 0 transfers): preview showed `1 member` and
  `0 transfers`.
- Cancel closed the dialog and returned to the group detail screen in
  both cases; no PDF was generated.

### 3. Archive Group confirmation — PASS

- Group overflow menu still lists `Archive Group` (alongside Edit Group,
  Export CSV/PDF, Transfer ownership, Delete Group).
- Tapping it opened a dialog: title `Archive 'Saturday Plan'?`, body
  "The group moves to Archived and leaves your active list. Nothing is
  deleted: you can unarchive it any time from the Archived filter.", with
  `Cancel` / `Archive Group` buttons.
- Tapped **Cancel**: back on the Saturday Plan detail screen, total still
  €146,68, member balances unchanged, group still in the active list.
  Nothing was archived; no cloud write was needed to undo.

### 4. Add Subscription FAB label — PASS

- Personal tab -> "Recurring bills and subscriptions" -> Open subscriptions.
- The extended FAB (icon node) has contentDescription `Add Subscription`
  (bounds [728,2546][796,2614]), so screen readers announce it. The screen
  itself rendered normally: "0 Active Subscriptions", €0,00/mo.

## Regression pass

- **Launch / cold start — PASS.** Force-stop + launcher monkey relaunch
  reached the dashboard with data intact; greeting and totals correct.
- **Navigation — PASS.** Dashboard, Personal, Groups, Settings, Group
  detail (Saturday Plan, Hannover Trip), Subscriptions, Data & Backups and
  the Notifications Hub all opened and rendered via uiautomator dumps; no
  blank or stuck screens.
- **Sync Now result (M1) — PASS.** Data & Backups showed
  `All changes synced to cloud`, `Last sync: Dec 25, 2026, 17:46`. Tapping
  Sync Now showed the `Syncing` state; logcat had no sync errors.
- **Notification hub filter (H5) — PASS.** With 1 alert (Savings recurring
  income, badge "1"), tapping the Balances filter (0 items) showed the
  empty state but kept "1 item needs your attention" and all filter chips
  (All (1) / Approvals (0) / Balances (0) / Budgets (0)) visible; tapping
  All restored the alert. The trap from the analysis does not reproduce.
- **Settings — PASS.** Profile, EUR default currency, live rates
  "Last synced: Today, 17:44", app theme System, version footer
  `SplitUp v1.7.6 (32)`.
- **Logcat — PASS.** Filtered for `FATAL EXCEPTION`, `PERMISSION_DENIED`,
  `Query(users` / `Query(user_lookup` list queries, member-resolution
  failures and sync errors across the whole session: none (one unrelated
  system `Health_syncStepStat` line). App pid stayed 21041 throughout.

## Not tested / limitations

- **Archive confirm (positive path)** was not executed — confirming would
  archive a real group. The dialog, its copy and the Cancel path were
  verified; the confirm action is the same code path as before this change.
- **PDF generation itself** was not run (Cancel only); the pluralization
  fix lives in the preview summary, which was checked for 0/1/3 counts.
- **Visual colors** were not assessed (secure window blocks capture, as
  before); screens were checked via the accessibility tree.
- No test data was created, so there was nothing to clean up. Phone
  settings were not changed (font scale 1.0, rotation untouched); the
  temporary `win.xml` dumps on the phone and in `.artifacts/` were removed.

## Result

All 4 pending fixes **PASS** on the POCO F7, regression pass clean. The
tree is ready for the next version bump / release sync whenever the
maintainer chooses; no code changes were needed.
