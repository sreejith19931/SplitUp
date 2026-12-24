# Phone test — 16 December 2026

> **Status (24 December 2026): historical snapshot** of the 1.7.2 phone test.
> See `CHANGELOG.md` for the fixes made after it.

Device: POCO F7 (`25053PC47G`), serial `304018ed`, Android 17.
Account on phone: `punartham1993@gmail.com` (Sreejith Rajagopalan).
The iQOO phone was not used or touched.
Branch: main (`122ffe3`, app code same as `2ac30c4`). Version stayed `1.7.2` (versionCode 28).

## Build and install

- `./gradlew assembleDebug` succeeded. The debug APK has application id `com.finance.splitup.debug` and is signed with the laptop debug key. It cannot replace the release-signed `com.finance.splitup` app on the phone without uninstalling the app, which would delete the data. So the debug APK was **not** installed.
- `./gradlew assembleRelease` succeeded. The release APK uses the repo release key (`keystore.properties`, alias `splitup`) and the same package `com.finance.splitup`.
- Installed with `adb -s 304018ed install -r "app/build/outputs/apk/release/SplitUp v1.7.2.apk"` -> **Success**.
- **Data was kept.** After install the app opened with the old data: profile Sreejith Rajagopalan / punartham1993@gmail.com, Total Personal Spent €501,15, groups Test, Hannover Trip and Saturday Plan.
- A second release build with the code fixes below was installed with `install -r` -> **Success**, data kept again. `firstInstallTime` stayed 9 Dec 2026 14:54.

## The 8 test areas

| # | Area | Result |
|---|------|--------|
| 1 | Same-name members keep separate balances | **PASS** |
| 2 | CNY shows as CNY and converts correctly | **PASS** |
| 3 | Offline expense delete stays deleted after sync | **PASS** |
| 4 | Personal expense edit keeps time and wins over older data | **PASS** |
| 5 | Backup restore keeps local rows and does not bring back cloud-deleted rows | **PASS** |
| 6 | Removed member no longer sees the group in the cloud | **PASS** (cloud access; one residual local-cleanup fix could not be tested on a second phone) |
| 7 | Contacts disclosure shows before Android permission prompt | **PASS** |
| 8 | Bug report redacts data and opens report page | **PASS** |

### 1. Same-name members — PASS

- Restored a crafted backup group `QA Namesake 16 Dec` with two different accounts both called `Alex Same` (`alex.one@example.com`, `alex.two@example.com`) and me. One shared expense €30 paid by `alex.one@example.com`, split between all three.
- Group screen showed two separate member rows `Alex Same`, each with its own Remove button.
- Member balances breakdown showed `Alex Same (alex.one@example.com)` **+€20,00** and `Alex Same (alex.two@example.com)` **-€10,00**. My balance was **-€10,00**.
- Settlement list showed `You → Alex (alex.one…) €10,00` and `Alex (alex.two…) → Alex (alex.one…) €10,00`.
- Existing group `Test` also showed its two namesakes with separate balances (-€1,87 and +€1,87).

### 2. CNY currency — PASS

- Added personal expense `QA 16 Dec CNY`, 78 CNY, date Yesterday, Food & Dining.
- Currency selector showed `CNY (¥)` with the Chinese flag, not JPY.
- Form showed `Travel Mode: ~ €10,85 (EUR)` with rate 7.19 in Settings. 78 / 7.19 = 10.85 (JPY would be about €0.45).
- Saved row showed `-¥78,00`, group total `€10,85`, `Exchange rate from Dec 16, 2026`, date Yesterday.

### 3. Offline delete — PASS

- Added personal expense `QA 16 Dec Delete`, €12,34, online.
- Turned airplane mode ON. Deleted the expense. It disappeared from the list and Total Personal Spent fell from €527,40 to €515,06.
- Turned airplane mode OFF, opened Data & Backups and tapped Sync Now. Restarted the app. The expense stayed deleted and did not come back.

### 4. Personal expense edit — PASS

- Edited `QA 16 Dec CNY` from 78 CNY to 100 CNY. The edit form kept currency CNY and date Yesterday.
- After Save Changes the row showed `-¥100,00`, total `€13,91`, date still Yesterday.
- Force-stopped and relaunched the app. The edited amount and date were still there.
- Code check: `FinanceViewModel.updateExpense` sets `updatedAt = System.currentTimeMillis()` and keeps the frozen exchange rate when the currency is unchanged.

### 5. Backup restore — PASS

- Crafted backup JSON (not an export from this phone) with group `QA 16 Dec Group` (cloud group id `32c30c68-5fb3-418a-8984-c99ac9ab01f6`) and two backup rows: `QA Backup Keep Row` €11 and `QA Backup Deleted Row` €7. Pushed it to `/sdcard/Download/` and used Data & Backups -> Restore from file.
- First restore: log `Backup import: Restored 2 item(s)`. The group had the existing local shared expense €20 plus the two backup rows = €43.
- Added a local-only row `QA Local Only Row` €5 (total €43, balance changed as expected).
- Deleted `QA Backup Deleted Row` online and waited for sync.
- Restored the same backup file again. Result: total **€36** = €20 existing + €5 local-only + €11 keep row. `QA Local Only Row` stayed, `QA Backup Keep Row` stayed, and the cloud-deleted `QA Backup Deleted Row` did **not** come back.
- The restore snapshot reads cloud tombstones (`deletedExpenseIds` + personal deletion tombstones); `BackupRestorePolicy.mergeGroupExpenses` starts with local rows and skips tombstoned backup rows.

### 6. Removed member — PASS (cloud access)

- To have a real account id to remove, restored a small backup variant of the QA group that had member `QA Removed` with uid `qa-removed-uid` and email `qa.removed@example.com`.
- Removed `QA Removed` in the group screen (confirm `Remove QA Removed?`). The member disappeared, member count changed to `1 member • 1 invited`, and the member stayed gone after restart and Sync Now.
- The group document update reached the cloud (no `Failed syncGroupToCloud` error; group later matched in the compare log).
- Cloud access is removed by the group document: their uid and email are dropped from `memberUids`/`memberEmails` and `members`/`memberAccounts`, and `firestore.rules` allows a group read only when the caller is in `memberUids` or `memberEmails`. The shared-group queries (`whereArrayContains("memberUids"...)` and `whereArrayContains("memberEmails"...)`) cannot return the group to them either.
- **Bug found and fixed:** the owner's phone tried to delete `users/{removedUid}/groups/{groupId}`. Rules `users/{userId}/**` are owner-only, so this write always failed with `PERMISSION_DENIED` (seen in logcat: `Write failed at users/qa-removed-uid/groups/32c30c68-…`). Also, a removed member's fetch treated that `PERMISSION_DENIED` like a network error and kept the stale link and local copy. Fix: removed the impossible cross-user write, and in `fetchAllUserDataFromCloud` a `PERMISSION_DENIED` group read now deletes the account's own stale link and local group copy. A network error still keeps the local copy.
- Limitation: only one phone/account was allowed, so the removed member's view on a second phone was verified by code and rules, not on a live second device. The new local-cleanup path was unit tested (`isAccessRevoked`) but not run against a second account.

### 7. Contacts disclosure — PASS

- `READ_CONTACTS` was denied.
- Create Group -> `Grant Contacts Access` showed the SplitUp disclosure dialog first: title "Optional Contacts Access", explanation, and buttons "Continue / Enable" and "Not Now (Optional)".
- Only after tapping Continue did Android show `GrantPermissionsActivity` ("Allow SplitUp to access contacts…"). Tapped "Don't allow" to put the permission back to denied.

### 8. Bug report — PASS

- Settings -> Report a bug opened. Summary showed `Removed: 12 group names.`
- Preview log had group names replaced with `<group>`; a search of the preview found no member names, amounts, emails or file paths. Only UUIDs and timestamps remained.
- Tapping `Open the report page` opened Chrome at `splitupfin.vercel.app/report`.

## Regression pass

- **Create group — PASS.** Created `QA 16 Dec Group` in the app (name, member search, custom member `QA Twin`, created dialog, invite link). Cloud sync of the new group showed transient `PERMISSION_DENIED`/cloud read errors at first, then the group appeared in the cloud IDs and matched in the compare log. Group creation worked.
- **Add shared expense and split — PASS.** Added `QA 16 Dec Shared` €20 paid by You, split equally between You and QA Twin. Group showed You **+€10,00**, QA Twin **-€10,00**, and the history row was correct. Later added another €5 row; split updated to +€12,50 / -€12,50.
- **Settle up — PASS.** Tapped Settle up on the QA group (`QA Twin → You`, €12,50) -> Confirm Payment -> "Settlement Recorded!" -> both balances became €0,00; history added `Payment: QA Twin to You` €12,50.
- **Dark mode — PASS with a limitation.** Settings -> App Theme: System / Light / Dark. Tapping Dark and Light changed the selection and the app kept running. On-screen colors could not be checked from screenshots because screen capture of the app is black (secure window); this was checked only as selector state and no crash.
- **Large text — PASS.** Set system font scale to 1.5 and 2.0. The activity recreated, Settings still rendered, no crash (at 2.0 some rows look tight/clipped in the bounds dump). Restored font scale 1.0.
- **Rotation — PASS.** Set landscape rotation (`user_rotation=1`): window became 2772x1280, Settings rendered in landscape, no crash. Restored portrait and auto-rotate (`user_rotation=0`, `accelerometer_rotation=1`).

## Bugs found

### Fixed in code (with tests)

1. **Stale "not yet uploaded" count after a successful sync** — real bug, fixed.
   - Observed: Data & Backups showed `All changes synced to cloud` and `2 record(s) not yet uploaded. Tap Sync Now to retry.` Tapping Sync Now did not clear it.
   - Cause: `pushAllLocalDataToCloud` cleared only the `personal-data` failure key after a successful batch. Per-row keys (`expense:<id>`, `group:<id>`, etc.) recorded by earlier single pushes were never cleared. Deleting a row also did not clear its failure key.
   - Fix: `PushFailureLog.clear(keys)` / `PushFailures.clearBatch` clear all keys for rows uploaded (or deleted) when the batch succeeds, except a group explicitly skipped for having no expense source. `deletePersonalFromCloud` / retry-pending also clear the matching row key.
   - Tests: `PushFailureKeysTest.aSuccessfulBatchClearsEveryKeyItUploaded`.
   - Phone check after reinstall: Sync Now cleared the message completely (`All changes synced to cloud`, no "not yet uploaded" line) and logged no errors.

2. **Group push still scanned the `users` collection, which R54 rules refuse** — real bug, fixed.
   - Observed: logcat showed `Failed to resolve member UIDs from Firestore` with `PERMISSION_DENIED` during group sync/removal.
   - Cause: `syncGroupToCloud` still ran `db.collection("users").get()` to resolve member emails to uids; the batch push also fell back to that scan. Rules R54 allow reading only your own user document, so the list/scan is always denied. `syncGroupToCloud` therefore resolved no uids from emails at all.
   - Fix: both paths now resolve each email with one exact `user_lookup/{email}` get (`resolveUidByEmail`), never a collection scan.
   - Phone check after reinstall: Sync Now and group update logs had no `Failed to resolve member UIDs` or `PERMISSION_DENIED` errors; the QA group still verified matching in the cloud.

3. **Removed-member link cleanup used a forbidden cross-account write; removed member kept local copy on permission denied** — real bug, fixed.
   - Observed: logcat `Write failed at users/qa-removed-uid/groups/32c30c68-… PERMISSION_DENIED` when removing a member.
   - Cause: `removeGroupMember` tried to delete another user's `users/{uid}/groups/{groupId}` link, but rules make `users/{userId}/**` owner-only. Also `fetchAllUserDataFromCloud` treated `PERMISSION_DENIED` on the group read like a transient network failure and kept the stale user link and local group.
   - Fix: removed the impossible cross-user delete (revocation now relies on the group document membership fields + rules); a `PERMISSION_DENIED` group read in the user-link loop now deletes the user's own stale link and local group copy (`CloudSyncManager.isAccessRevoked`). Network errors still keep the copy.
   - Tests: `GroupSafetyTest` (`a permission-denied group read means the member was removed`, `a network error is not a removed member`).

### Open / not fixed

- **Removed member's local copy cleanup not verified on a second device.** Only the POCO was allowed; the new `PERMISSION_DENIED` cleanup path is unit tested but not run on a live removed account.
- **Theme colors not visually verified.** Screen capture is black for this app (secure window), so dark/light was checked by selector state and no crash only.
- **Contacts disclosure** wording is clear; no issue found.
- **`CloudSyncManager.deleteLookupFor` legacy list query** was found during the follow-up log check and fixed in the next follow-up section.

## Follow-up fixes — 16 December 2026

The two open contacts bugs from the phone test were fixed:

1. **`FinanceViewModel.fetchRegisteredUsers()`** no longer lists `user_lookup` or `users`. `ContactDiscoveryPolicy.candidateEmails` builds a bounded, deduplicated email list from data the phone already knows: device contacts, existing group member emails/accounts, and recent friends. It drops self, phone numbers and broken addresses, and caps at 200. Each email is checked with one exact `user_lookup/{email}` document read; found profiles fill `registeredUsers` and `registeredUserEmails`.
2. **`checkContactJoinedNotifications()`** no longer scans `users`. `ContactDiscoveryPolicy.pendingChecks` picks one contact per email (not self, not a phone number, not already notified). Each is checked with one exact `user_lookup/{email}` read. `ContactDiscoveryPolicy.contactsToNotify` returns only registered contacts that were not notified yet, so the "Friend Joined SplitUp!" note is posted once per contact.

Design choice: no shared index document and **no change to `firestore.rules`** (and no rules test change). Exact `user_lookup/{email}` reads are already allowed and covered by `firestore-tests/rules.test.js`; listing the collection stays denied. A shared index document would expose the user list to every signed-in account, so the private per-email design is safer.

Unit tests added in `ContactDiscoveryPolicyTest` (4 tests): candidate emails come from contacts/groups/recent friends with self and non-emails removed; dedupe and 200 cap; joined checks skip self, phone numbers, duplicates and notified contacts; only registered pending contacts are notified once.

Phone check on the POCO (`304018ed`): release APK built with the repo release key and installed with `install -r` -> **Success**, data kept (Test, Hannover Trip, Saturday Plan; net balance +€1,87). On Find Friends, typed `Sreejith` without an `@` (so no typed-email lookup ran). The list showed **On SplitUp (1)** with **Sreejith rajagopalan / sreejithrajagopalan@gmail.com**, from the group member email lookup. Logs after app start, search and Sync Now had **no `PERMISSION_DENIED`**, no `Query(users` or `Query(user_lookup` list query, and no sync errors; Sync status showed `All changes synced to cloud`.

Limitation: `READ_CONTACTS` stayed denied on the POCO, so `checkContactJoinedNotifications` returned early with no contacts on the phone; its selection/notification logic is covered by the unit tests. No test data was added; temporary `window_dump.xml` and helper files were removed.

### Last open item fixed — `deleteLookupFor` (account deletion)

- **Change:** `CloudSyncManager.deleteLookupFor` no longer runs `user_lookup.whereEqualTo("email", address).get()`. It now reads the exact `user_lookup/{email}` document (id lowercased and trimmed) and deletes that same document only when it exists, using a new testable helper `CloudSyncManager.deleteExactLookupDocument`. No collection query and no `firestore.rules` change.
- **Unit tests:** added 3 tests in `AccountDeletionTest`: exact email read then delete (normalised id), missing document read only with no delete, blank email does nothing. Full suite: **540 tests, 0 failures, 0 errors**. `./gradlew testDebugUnitTest assembleRelease` -> **BUILD SUCCESSFUL**.
- **Phone check:** installed the new release APK on the POCO (`304018ed`) with `install -r` -> **Success**, `firstInstallTime` unchanged (data kept). Started the app and checked logcat: no `PERMISSION_DENIED`, no `Query(users` or `Query(user_lookup` list query, and no lookup failure logs. I did not run account deletion on the real account because that would delete Sreejith's account and data.

## Cleanup after testing

- Deleted personal QA expense `QA 16 Dec CNY`; Total Personal Spent returned to **€501,15** and existing rows Hofbräukeller / Edeka / Freie Tankstelle were present.
- Deleted QA groups `QA Namesake 16 Dec` (local) and `QA 16 Dec Group` (owner delete -> cloud tombstone; the id now appears in the deleted group tombstones log). Groups list is back to Test, Hannover Trip and Saturday Plan; Total Net Balance +€1,87.
- Removed test backup files from `/sdcard/Download/` and local temp files.
- Restored phone settings: screen brightness 14 (was raised to 128 for screenshots), font scale 1.0, auto-rotate on, portrait rotation 0, app theme System. Contacts permission stayed denied.

## Code changes and checks

Files changed (no commit, no push, version unchanged at 1.7.2 / 28):

- `app/src/main/java/com/finance/splitup/data/CloudSyncManager.kt`
- `app/src/main/java/com/finance/splitup/data/PushFailures.kt`
- `app/src/main/java/com/finance/splitup/data/ContactDiscoveryPolicy.kt` (follow-up)
- `app/src/main/java/com/finance/splitup/viewmodel/FinanceViewModel.kt`
- `app/src/test/java/com/finance/splitup/data/GroupSafetyTest.kt`
- `app/src/test/java/com/finance/splitup/data/PushFailureKeysTest.kt`
- `app/src/test/java/com/finance/splitup/data/AccountDeletionTest.kt` (last follow-up)
- `app/src/test/java/com/finance/splitup/data/ContactDiscoveryPolicyTest.kt` (follow-up)

Checks run: `./gradlew testDebugUnitTest assembleRelease` -> **BUILD SUCCESSFUL**. Unit test results after the last follow-up: **540 tests, 0 failures, 0 errors**. Release APK installed on the POCO with `install -r`, data kept.
