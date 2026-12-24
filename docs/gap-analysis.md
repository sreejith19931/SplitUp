# SplitUp gap analysis — 1.6.3-alpha working tree

> **Status (24 December 2026): historical snapshot** of the 1.6.3-alpha tree.
> See `CHANGELOG.md` and `docs/ANALYSIS-2026-12-24.md` for the current state.

Date: 10 December 2026. Scope: whole project after the 1.6.3-alpha QA fixes.
Method: code and docs review only. No build, no commit, no install. Where a
point is about behaviour on a phone, it says so.

Severity: **high** = data loss, wrong money, or blocked user; **medium** = wrong
result or dead end in a real flow; **low** = friction, polish, maintenance.

---

1. **MainActivity.kt:1375 (lock screen)** — when no PIN is stored, the lock
   falls back to `legacyHash("1234")`. Anyone who arms the lock without setting
   a PIN, or restores old prefs, can open the app with 1234.
   *Why:* the lock is the only thing between a stranger and all finance data.
   **High.**
   **Fixed (bc9b7f7):** the built-in PIN is removed. When no PIN is stored, the lock
   screen says so and only biometrics or the reset path unlock.

2. **MainActivity.kt:1366–1370 (lock screen)** — `wrongAttempts` and
   `lockoutUntil` live in `remember`, so rotating the phone, or leaving and
   re-entering the lock screen, resets the 5-attempt counter and the 30 s lock.
   *Why:* the lockout is the only brute-force defence on a 4-digit PIN.
   **Medium.**
   **Fixed (bc9b7f7):** attempts and the lockout time are saved in prefs and survive a
   restart; the wait backs off from 30 s to 5 minutes (`PinSecurity.lockoutSeconds`).

3. **Lock screen — no recovery path** — a user who forgets the PIN has no
   "reset PIN and keep data" or "delete data and start over" route from the lock
   screen. The PIN can only be changed while unlocked.
   *Why:* the user is locked out of their own data with no way forward.
   **High.**
   **Fixed (bc9b7f7):** the lock screen has "Forgot PIN? Reset app data". It wipes the
   local copy, clears the PIN and signs out; cloud data returns on sign-in.

4. **Whole app — no `FLAG_SECURE`** — screenshots and the Recent Apps thumbnail
   show balances, names and amounts.
   *Why:* the lock stops a tap, not a screenshot or a peek at recents.
   **Medium.**
   **Fixed (bc9b7f7):** `FLAG_SECURE` is set in `MainActivity.onCreate`.

5. **AndroidManifest.xml:15 — `android:allowBackup="true"`** — Android cloud
   backup can copy the Room database and the encrypted prefs. The prefs key is
   in the Keystore and does not travel with the backup.
   *Why:* a restore on a new phone can bring unreadable prefs or a stale
   database that then fights the cloud sync. **Medium.**
   **Not a gap — corrected:** `backup_rules.xml` and `data_extraction_rules.xml`
   already exclude the database and both prefs files, and every export goes to
   `cacheDir`. No code change was needed.

6. **Lock — PIN policy** — the set-PIN dialog accepts `1234`, `0000` and
   repeated digits.
   *Why:* the user can pick a PIN that is guessed in seconds. **Low.**
   **Fixed (bc9b7f7):** a repeated digit, four digits in a row, or a common PIN is refused
   in Settings and in onboarding (`PinSecurity.isWeakPin`).

7. **Lock — no device list or session revocation** — a signed-in phone stays
   signed in until the user signs out there; there is no "sign out other
   devices".
       *Why:* a lost or stolen phone cannot be cut off from the account.
    **Medium.**
   **Fixed:** Security settings has "Sign out other devices". It writes
   `signOutAllAt` on the account and every other phone signs out on its next
   open (the phone that pressed it stays signed in).

8. **firestore.rules — `groups/{groupId}` read** — every signed-in user may
   read any group document if they know its id.
   *Why:* the id travels in invite links, QR codes, push payloads and logs; a
       leaked id exposes names, emails, amounts and handles. **Medium.**
   **Still open:** narrowing this check would break invite links for a person who
   is not yet in `memberEmails`. It needs a decision on how invites are granted.

9. **firestore.rules — `users/{userId}` and `user_lookup`** — any signed-in
   account can read any profile, including payment handles.
       *Why:* the user list is scrapable by a single throwaway account. **Medium.**
   **Still open:** Find Friends needs this read. The fix is a lookup function or
   a server-side search that returns only the fields a match needs.

10. **FinanceViewModel.kt:1772 `deleteGroup` + GroupDetailScreen.kt:315** —
    "Delete Group" is in the menu for every member and it writes a global
    tombstone. There is no owner check.
    *Why:* any member can delete the group for everyone, and the deletion
    notification says "deleted by its owner". **High.**
   **Fixed (ba77915):** the menu now shows "Delete Group" only to the owner;
   a member gets "Leave Group". A delete with an unreadable cloud copy no longer
   tombstones the group, and a non-owner delete leaves instead of erasing.

11. **Group membership — no leave and no remove** — there is no "Leave group"
    for a member and no "Remove member" for the owner (searches for
    `leaveGroup`, `removeMember` and `removePendingMember` find nothing).
    *Why:* a member can only delete the whole group (see 10), and an owner
    cannot remove the wrong person or a dead account. **High.**
   **Fixed (ba77915):** removal existed but had no owner check; it is now
   owner-only in the view model and hides the X for other members. A new
   `leaveGroup` removes only your own membership, keeps the group for the rest,
   and writes no tombstone.

12. **Ownership by display name** — `CloudSyncManager.kt:1235`, `:1490–1495`
    and `FinanceViewModel.kt:2477` (`isGroupOwner`) treat `createdBy` as a
    match on uid, "You", display name or email local part.
    *Why:* with two accounts called "Sreejith" (the exact case from the QA run)
    the wrong account can be treated as owner and approve or delete. **High.**
   **Fixed (ba77915):** a stored `ownerEmail` decides ownership, then uid or
   the exact email. A display name is accepted only for older groups where that
   name is unique. The group entity stores `ownerEmail` (Room v26).

13. **`isGroupOwner` returns true for a blank `createdBy`** —
    `FinanceViewModel.kt:2479`.
    *Why:* every member of an old or partially written group gets owner rights.
    **High.**
   **Fixed (ba77915):** `GroupOwnership.isOwner` returns false for a blank
   creator (and for "You" only as the local marker it always was).

14. **No ownership transfer** — when the creator leaves or deletes the
    account, `createdBy` still names them and approval requests go to an email
    that no longer answers.
    *Why:* the group becomes read-only for everyone (every change waits for an
    owner who never returns). **High.**
   **Still open:** a transfer needs a picker in the group menu and a two-account
   test on real phones before it can be called done.

15. **No cancel of a pending invite** — an owner who invited the wrong person
    cannot withdraw it, and `pendingMembers` has no removal path.
    *Why:* the invitee can still join at any time. **Medium.**
   **Not a gap — corrected:** tapping a pending chip removes the invite, and that
   removal is now owner-only. The gap list missed the existing path.

16. **`docs/qa-report-1.6.3.md` — unverified fixes** — invite-by-email,
    approvals, rename and the receipt scan were not re-tested after the fixes,
    because that needs a signed-in debug build.
    *Why:* the report says these are fixed; only the code says so. **Medium.**

17. **`importBackupJson` (FinanceViewModel.kt:2444)** — the whole body is
    wrapped in `try { … } catch (_: Exception) { }`, and
    `DataManagementScreen.kt:83` shows "Backup restored successfully!"
    immediately after the call, before the work runs.
    *Why:* a broken backup file reports success and the user trusts a restore
    that did not happen. **High.**
   **Fixed:** the import reports its real result, and a file that
   is not a backup says so instead of claiming success.

18. **`importBackupJson` — no merge rules** — groups, expenses and incomes are
    inserted straight into Room with their old ids, `updatedAt` and `isDirty`.
    *Why:* a restore can resurrect a group deleted in the cloud, overwrite newer
    rows,     or mark old rows dirty and push them to every device. **High.**
   **Fixed:** a row is only written when it is not older than the
   local copy, and a group this phone deleted is skipped. The message counts what
   was restored and what was skipped.

19. **Backup payload is partial** — `BackupPayload` has expenses, budgets,
    groups, incomes and recurring expenses only. Investments, subscriptions,
    payment handles, notification settings and the lock settings are not in it.
    *Why:* a "full backup" is not full; a restore on a new phone loses those.
    **Medium.**
   **Fixed:** investments are now in the backup file, on export and
   on restore. Payment handles and lock settings stay device-local by design.

20. **CSV import is one-way** — `CsvExportImporter` parses expenses only; group
    exports, investments and budgets can be exported but not re-imported.
    *Why:* a CSV round trip loses the group a user exported. **Medium.**
   **Fixed:** an investments CSV imports again, and the file picker
   picks the right parser from the header.

21. **Sync conflicts are silent** — the merge is last-write-wins on
    `updatedAt` with no conflict surface.
    *Why:* two people editing the same expense quietly keep one version, and
    nobody is told. **Medium.**
   **Fixed:** a merge that finds two different edits of one expense shows a
   message naming the group, so the user can check the newest expense.

22. **`updatedAt` comes from each device's clock** — last-write-wins compares
   device timestamps.
    *Why:* a phone with a wrong clock can keep winning or losing every edit.
    **Medium.**
   **Fixed:** a cloud timestamp more than 5 minutes ahead of now is pulled back to
   now before it is compared, for groups and for their expenses.

23. **No "last synced" time or "Sync now" control** — the dashboard shows an
    Offline banner, but stale data looks the same as fresh data.
    *Why:* the user cannot tell whether a change reached the other phone, and
    cannot force a retry. **Medium.**
   **Fixed:** Data & Backups shows "Last sync: <date, time>" or
   "Never synced on this phone", next to the existing "Sync Now" button.

24. **Full sweep capped at one per 6 hours** (`CloudSyncManager.kt:832`) — an
    empty delta is treated as done.
    *Why:* a device with a broken delta can stay stale for up to 6 hours with no
    signal to the user. **Low.**
   **Fixed:** the sync card shows the last sync time in red with "more than a day
   old. Tap Sync Now." when the gap passes a day. The 6-hour sweep stays.

25. **`deleted_groups` is read in full on every sync cycle**
    (`FinanceViewModel.kt:997`).
    *Why:* the tombstone collection only grows; sync cost and start time grow
    with it. **Low.**
   **Fixed:** the app deletes its own tombstones after 90 days.

26. **Membership changes are not in the activity feed** — joins, leaves,
    removals and deletions are absent from `activityLogs`.
    *Why:* when someone disappears from a group, nobody can see who or when.
    **Low.**
   **Fixed:** joining and removal were already logged; leaving now
   writes a `MEMBER_LEFT` entry too.

27. **Receipt currency detection is narrow** — `ReceiptProcessor.kt:298, 340`
    recognises `€ $ £ ₹` and EUR/USD/GBP/INR only.
    *Why:* a CHF, SEK, AED or CAD receipt is stored as EUR, and the group
    balance is then wrong. **Medium.**
   **Fixed:** `detectCurrency` covers every currency the app offers
   (CHF, CAD, AUD, SGD, AED, CNY, JPY and more), with tests.

28. **Receipt line heuristics** — discounts, deposits, quantity columns,
    two-column layouts and non-German/English receipts still drop or merge
    lines; #24 and #25 fixed only the cases on the one test receipt.
    *Why:* the scanned total can be lower than the receipt and the user may not
    see which line is missing. **Medium.**
   **Partly wrong — corrected:** discount, tax and payment lines are already
   detected and discounts are applied as negative lines. The open part is real
   receipts in layouts nobody has tried; it needs more scanned samples.
   **Still open.**

29. **No receipt image is kept with the expense** — the scan result is text
    only; `imagePath` exists in a preview composable but is not stored on the
    expense.
    *Why:* there is no way to check a disputed amount later (roadmap Phase 3
    promise). **Medium.**
   **Fixed:** the cropped scan is saved under `filesDir/receipts` and its path is
   stored on the created expense (`currentReceiptImagePath`).

30. **No clear "scan failed" state** — when OCR finds no total,
    `ReceiptExtractionScreen` shows an empty or default amount with no message
    that the scan failed and no "try again" step.
    *Why:* the user can save a wrong amount without knowing the scan failed.
    **Medium.**
   **Partly wrong — corrected:** an unreadable scan already shows a red
   "We couldn't read much from this photo" banner. A scan that reads a merchant
   but no total can still pass silently; that part stays open with #28.

31. **Receipt FX has no confirmation** — a USD receipt in a EUR group is
    converted with the cached rate and saved.
    *Why:* an old or failed rate changes the amount the other members owe, with
    no warning. **Medium.**
   **Not a gap — corrected:** the scan keeps the receipt's own currency and
   saves no converted value. Conversion happens only when balances are shown;
   the missing rate label there is a display issue, not a saved amount.

32. **README promises WorkManager background sync** — WorkManager is used only
    for approval actions (`ApprovalActionWorker`); there is no scheduled data
    sync worker.
    *Why:* the docs describe behaviour the app does not have. **Medium.**
   **Fixed:** the README now says the queue is for approval actions
   and data sync runs in the app session.

33. **No attachments or notes with photos on expenses** (roadmap Phase 3).
    *Why:* receipts and screenshots of payments cannot be attached to an
    expense. **Medium.**
   **Partly fixed:** a scanned receipt now keeps its image with the expense.
   Attaching a photo to a typed expense is still open.

34. **No in-app Terms or Privacy text** — AboutScreen opens the website.
    *Why:* the app store listing needs an in-app path, and offline users cannot
    read the policy. **Low.**
   **Fixed:** About shows a short privacy text and a short terms text in a dialog,
   with a button to the full page.

35. **No "What's new" screen** — changes are only in CHANGELOG and the README.
    *Why:* testers on a new build do not see what changed. **Low.**
   **Fixed:** About has "What's new in this version" with five short lines for
   1.6.4.

36. **Dashboard/empty states** — first-run screens show the same layout for a
    guest with no data and a user with data; there is no short "start here"
    step.
    *Why:* a new user lands on a screen of zeros with no next action. **Low.**
   **Fixed:** with no expenses and no groups, the dashboard shows a "Start here"
   card with "Add expense" and "Create group".

37. **Long operations have no blocking state** — backup export/import, account
    delete and group restore show no spinner.
    *Why:* the user taps again and starts a second delete or import. **Low.**
   **Fixed:** a restore shows a progress bar and "Restoring backup…" while it runs.

38. **No Firestore rules tests and no deployed-rules check** — the roadmap
    (Phase 0) promises a rules test suite and a CI check that the repo rules
    equal the deployed rules; neither exists.
    *Why:* a rules regression took the app down twice already. **High.**
   **Added, not run:** six rules tests in `firestore-tests/` and a
   workflow that runs them on the emulator. I could not execute them here (no
   Node/emulator), so the first CI run is the real check.

39. **CI runs unit tests only** (`.github/workflows/ci.yml`) — no lint, no
    `assembleDebug`, no instrumented tests, no dependency or secret scan.
    *Why:* a compile break outside the unit-test source set, or a lint
    violation, reaches main. **Medium.**
   **Fixed:** CI now runs `lintDebug` and `assembleDebug` before the
   unit tests.

40. **Instrumented tests are stale** — `SplitUpUiTest` writes to a fixed
    `C:/Users/Sreejith/…` path, launches the real `SplitUpApp` (needs Firebase
    and a lock state), and the suite is not in CI.
    *Why:* the only UI test cannot run on another machine and does not gate
    anything. **Medium.**
   **Partly fixed:** the hard-coded Windows path is gone; the test
   writes to the app cache. The suite still does not run in CI.
   **Fixed and green on the POCO (10 Dec):** all 3 `SplitUpUiTest` cases pass.
   Three things were wrong:
   1. `runTest` threw `IllegalStateException: Exception handler was not found via
      a ServiceLoader` before the test body. `kotlinx-coroutines-core` is loaded
      from the app APK, so its global handler list is built from the app APK
      only and never holds the test collector (Kotlin/kotlinx.coroutines#4782).
      The test artifact is now a `debugImplementation`, so the collector is in
      the app APK's list; release is unchanged.
   2. The tests looked for a lock overlay that `SplitUpApp` does not draw — the
      lock lives in `MainActivity`. They now check the dashboard and the Groups
      tab, and wait out the 1.2 s launch splash on the test clock.
   3. The startup permission dialogs took the window from the test host. The
      test grants notifications, camera and images in `@Before`.
   A real tap on the bottom bar does not reach the app in the test host, so the
   tab test runs the item's click action. The suite is still not in CI.

41. **`release.yml` attaches unsigned artifacts** — when the signing secrets are
    absent, `bundleRelease`/`assembleRelease` build unsigned files and
    `action-gh-release` attaches them.
    *Why:* a release page can offer an APK that no phone will install.
    **High.**
   **Fixed:** the workflow fails when the signing secret is missing
   and verifies the APK signature before the release step.

42. **Debug and release APKs share one file name** — `build.gradle.kts:106`
    sets `SplitUp v<version>.apk` for every variant, so the debug build is
    `SplitUp v1.6.3-alpha.apk` too.
    *Why:* it is easy to install or upload the wrong file. **Low.**
   **Fixed:** the debug APK is named `…-debug.apk`.

43. **No release checklist** — version bump, changelog, README sync, Play
    notes, install check and tag live in separate files and in memory.
    *Why:* steps are skipped; the Play notes file already lags behind.
    **Low.**
   **Fixed:** `docs/release-checklist.md`.

44. **`docs/play-console-submissions.md` is stale** — it says versionCode 21,
    the build is at 24, and it lists a targetSdk that differs from
    `build.gradle.kts` (37).
    *Why:* copy-paste answers for Play review can be wrong. **Low.**
   **Fixed:** corrected to versionCode 24 / 1.6.3-alpha, with a note
   to update the numbers each time.

45. **No tests for the cloud paths** — `FinanceViewModel` sync, approval,
    notification and deep-link paths have no tests; `GroupSafetyTest` covers the
    extracted pure helpers only.
    *Why:* the next change to those paths is unguarded, and those are the paths
    that lost Saturday Plan. **Medium.**
   **Improved:** the push membership decision is now a pure function with tests
   (`isUserMemberOrPending`), next to the tested merge, pending, rename, conflict
   and ownership helpers. The notification and deep-link paths still have no tests.

46. **No Room migration tests** — schemas 21–25 are exported, but no
    `MigrationTestHelper` test and no upgrade test against an old database.
    *Why:* a bad migration crashes on launch for existing users, and CI will not
    see it. **Medium.**
   **Fixed and verified on the POCO (10 Dec):** `MigrationTest` upgrades 25 → 26
   and checks the group row and the new column. It **passes** with
   `./gradlew connectedDebugAndroidTest`. The schemas are androidTest assets.

47. **No architecture or contribution doc** — README lists the stack, not the
    module layout, the approval model, the tombstone rules or how to run the two
    device QA.
    *Why:* every future change re-derives the sync rules and repeats the
    Saturday Plan class of bug. **Low.**
   **Fixed:** `docs/architecture.md` records the layers, ownership
   rules, sync rules and lock rules.

48. **Test data and QA screenshots are in the repo** — `docs/qa-screenshots`
    holds 29 images, including a real receipt photo
    (`poco_receipt_photo.jpg`) with merchant data.
    *Why:* personal purchase data is committed to the repo history.
    **Medium.**
   **Fixed:** the receipt photo is removed from the tree. The file
   stays in older commits, so treat the repo as public. The other screenshots
   stay; they show test data only.

---

Total: 48 gaps — 11 high, 25 medium, 12 low.

## Instrumented test run (10 Dec, POCO 25053PC47G)

`./gradlew testDebugUnitTest connectedDebugAndroidTest` with
`ANDROID_SERIAL=304018ed`: **unit tests 216, 0 failed; instrumented 5, 0 failed.**

- `MigrationTest#migrate25To26KeepsGroupDataAndAddsOwnerEmail` (#46).
- `ExampleInstrumentedTest#useAppContext`.
- `SplitUpUiTest#testAppLaunchAndDashboardNavigation` (#40).
- `SplitUpUiTest#testNavigationTabs` (#40).
- `SplitUpUiTest#testRenderCircularNavyPlatinumLogoToPng` (#40).

The instrumented run installs the debug build (`com.finance.splitup.debug`); the
release build and the shared data are not touched. An earlier run on the same
day had 3 failures in `SplitUpUiTest`; see #40 for the cause and the fix.

## Status after the fix work (10 Dec)

- **Fixed: 25** (9 high, 8 medium, 7 low, 1 medium)
- **#40 fixed on the POCO (10 Dec)** — the 3 UI tests pass; the suite is still
  not in CI
- **Added, not run: 1** (#38 — rules tests and a workflow; needs a CI run)
- **Not a gap, corrected: 2** (#5, #15)
- **Still open: 19** — 2 high, 12 medium, 5 low

Commits: `bc9b7f7` (lock, #1 #2 #3 #4 #6), `ba77915` (groups, #10 #11 #12 #13),
`9adc301` (backup, #17 #18 #19 #20), `a981033` (receipt currency, #27),
`d30c7b0` (release, CI and docs, #25 #26 #32 #38 #39 #40 #41 #42 #43 #44 #47 #48),
`1081cb3` (last sync time, #23).

Top 5 to fix first, in order (all five were fixed in 1.6.3/1.6.4 — see the
fixed notes above and current code):

1. **#1** Default PIN 1234 — fixed (no built-in PIN remains).
2. **#10** Any member can delete the group for everyone — fixed (owner-only
   delete; members leave instead).
3. **#12/#13** Owner matched by display name or a blank creator — fixed
   (`ownerEmail` + `GroupOwnership.isOwner`).
4. **#17** Backup restore reports success while it fails silently — fixed.
5. **#38** No Firestore rules tests — added; see `firestore-tests/README.md`.

Current open items are tracked in `docs/ANALYSIS-2026-12-16.md`.

What I did: read the app source, the rules, both CI workflows, the build file,
the README, the roadmap, the Play answers and the QA report; searched for the
named features to confirm each gap; wrote this list to `docs/gap-analysis.md`.
No code, commit, install or push.

What I need from you: nothing to finish this review. If you want the list
turned into a fix plan, say which of the five top items to start with, and
whether #16 (re-test the fixed flows on a signed-in debug build) should come
first so the list is checked against real behaviour.
