# SplitUp 1.6.3-alpha — two-device QA report

> **Status (24 December 2026): historical snapshot** of the 1.6.3-alpha build
> (versionCode 24). Later fixes are in `CHANGELOG.md`.

**Date:** 10 Dec 2026
**Build:** `1.6.3-alpha` (versionCode 24), release build on both phones (no skew: iQOO from Play 10 Dec, POCO sideloaded 9 Dec, both versionCode 24)
**Phones:**
- POCO F7 (`25053PC47G`, Android 17, 1280×2772, density 452) — USB, `punartham1993@gmail.com`, profile "Sreejith Rajagopalan"
- iQOO 11 (`I2212`, Android 16, 1080×2400, density 396) — wireless ADB, `sreejithrajagopalan@gmail.com`, profile "sreejith rajagopalan"

Both accounts have the **same display name**. That is the main stress case for this app, and it found the worst defects.

**Method:** UI driven over adb (`uiautomator` dumps, `input tap/swipe/text`), a screenshot at each check, `logcat` watched on both phones. Test data was named `QA 10 Dec …` and is deleted. No app install, no data wipe, no account deletion, no real payment.

**Result:** no crash on either phone. Group sync, approvals, settlements, offline add, exports, subscriptions, budgets, themes and multi-window resizing work. The same-name case breaks group identity and can corrupt a shared group's creator. 25 defects recorded; all 25 have a change in the working tree, with unit tests. Only code-level checks back the sync, invite and rename fixes; no fix is installed on a phone yet, so no fix is confirmed there. An independent review of the tree found two data-loss paths in the first drafts (the rename write was not gated, and a pending filter matched display names) — both are fixed and tested before the commit. The receipt scan on a real receipt added #24 and #25. Split screen cannot be entered on either phone (OEM limitation, evidence in Phase 4).

---

## P0 — Same display name breaks group identity

**1. A second account with the same name cannot be invited or join as a separate member.**

Steps:
1. POCO creates group "QA 10 Dec Group".
2. POCO → Add Member → search `sreejithrajagopalan@gmail.com`.
3. The result says "✨ Found on SplitUp: sreejith rajagopalan" but the button is replaced by **"Already in Group"** (screenshot `qa-screenshots/poco_addmember3.png`).
4. iQOO opens the group invite link. It lands on the group as **"You (Creator)"** with **Members (1)** (screenshot `qa-screenshots/iqoo_invite2.png`).

Expected: the second account is invited and joins as a second member.
Actual: the app treats the second account as the creator, because membership is decided by display name.

Cause:
- `GroupDetailSections.kt:142` builds `existingMembers` from member **names** plus `selfName`, then compares the contact name.
- `FinanceViewModel.kt:1623` `isUserMatch()` matches by name (`nameMatches`), so the invitee "is" the creator.
- `FinanceViewModel.kt:2019` `joinGroupViaInvite()` therefore never appends the second member.

Impact: two people with the same name can never share a group. Balances cannot be split between them.

**2. A profile rename rewrites the creator of a shared group.**

Steps:
1. After defect 1, the iQOO believes it created the group.
2. iQOO → Edit Profile → rename to "Sreejith iqoo QA" → Save.
3. POCO's group header changed to **"Created by Sreejith iqoo QA"**.

Expected: a rename changes only the user's own name.
Actual: the cloud group document's `createdBy` was rewritten, because the rename path treats every group whose `createdBy` matches the old name as the user's own.

Impact: shared group metadata can be corrupted by a rename. Same class as the earlier "Saturday Plan" losses.
File: `FinanceViewModel.kt:364` (the rename loop writes `createdBy = updatedCreator` by name).

---

## P1 — Invite and settlement state

**3. Accepting an invitation never clears the pending state.**

Steps:
1. iQOO invites POCO by email (works when names differ).
2. POCO taps **Accept** → toast "Invitation Accepted! 🎉 You joined the group".
3. The "Pending Group Invitations 📩 … Accept / Decline" banner stays on the Groups list and on the group page.
4. It is still there after a force-stop and relaunch.
5. On iQOO the member list shows the person twice: "Sreejith Rajagopalan" and "Sreejith Rajagopalan (Pending)".

Expected: the invite disappears and the member appears once.
Actual: the pending entry is never removed from the cloud document. The accept write is likely denied by `firestore.rules` (the user is not yet in `memberEmails`), and the local copy is then overwritten by the next fetch.
File: `FinanceViewModel.joinGroupViaInvite()` (`FinanceViewModel.kt:2032`) and `firestore.rules` (group write for a pending member).

**4. "Settlement Recorded!" is shown when the settlement is only pending approval.**

Steps:
1. POCO → Settle Up → Confirm Payment €19.
2. Dialog: "🎉 Settlement Recorded! Debt successfully settled and recorded… Outstanding balances have been updated."
3. Balances do not change on either phone.
4. iQOO shows a pending approval: "New expense: 'Payment: Sreejith iqoo QA to Sreejith Rajagopalan' — €19.00".
5. After iQOO approves, both phones show €0.00.

Expected: a message that says the settlement is waiting for approval, or apply it directly.
Actual: success text is shown before the change is applied.
File: `GroupDetailDialogs.kt` (settle-up success dialog) and `FinanceViewModelApprovals.recordSettlementPayment()`.

**5. The requester keeps a stale "pending approval" badge after the owner approves.**

Steps:
1. POCO edits the iQOO-paid "QA 10 Dec Taxi" from €10 to €12.
2. POCO shows "⏳ Your edited expense is awaiting approval from Sreejith iqoo QA" and the card is badged "⏳ Edit pending approval".
3. iQOO approves. Amount becomes €12.00 and balances update on both phones.
4. POCO still shows the ⏳ note and badge until the app is restarted.

Expected: the badge clears when the decision arrives.
Actual: the decision is not applied to the requester's UI live.
File: `FinanceViewModelApprovals.kt` (approval decision handler — pending flag is not cleared on the requester's copy).

---

## P2 — Notifications, dashboard, data and forms

**6. Duplicate push notifications.** After two group expenses, the iQOO shade held 6 × "💰 New Group Expense Logged" (3 per expense), 3 × "👥 Group Member Joined" and 2 × "New Group Expense 💰". One event should give one notification. File: `FinanceViewModel.kt:1061` and `:2201` (client-side notify) plus `SplitUpMessagingService` (FCM path) — deduplicate by event id.

**7. Notification hub "Approvals (0)" while an approval is pending.** The shade said "Approval Needed ✋ • QA 10 Dec Group" and the group page showed the card, but the hub tab showed 0 and no card (screenshot `qa-screenshots/iqoo_hub2.png`). File: `NotificationsScreen.kt` (Approvals tab filter/counter).

**8. Settle Up mixes the two directions.** The header says "Payment: Sreejith iqoo QA → You" (correct: iQOO owes POCO), but the section below says "2. Direct App Payment to Sreejith Rajagopalan" and shows the other user's PayPal handle. The payer/payee chips also allow "You → You" (screenshot `qa-screenshots/poco_settle2.png`). File: `GroupDetailDialogs.kt` (settle-up sheet).

**9. Dashboard cash-flow chip uses all-time data.** POCO showed "💡 Positive cash flow" next to "Net Cash Flow -€277.07" for "This Month" (screenshot `qa-screenshots/poco_dash2.png`). The chip read `viewModel.netCashFlow` (all-time, `DashboardScreen.kt:667`), while the card uses the selected range. Fixed in the tree; not installed.

**10. "Owe: -€0.00".** The minus sign is hard-coded (`DashboardScreen.kt:466`), so a zero balance shows "-€0.00". Fixed in the tree; not installed.

**11. Amount field does not take focus on the iQOO add-expense form.** Tapping inside the Amount box three times left focus in the title, so the amount text was appended to the title ("QA 10 Dec Offline5"). A TAB key moved focus correctly. Reproduced again on the POCO investment form. Coordinates were inside the field; the shell `input text` bypasses the keyboard, so a finger tap may behave differently — still, the field does not request focus on its own tap. File: `AddExpenseScreen.kt` / `AddGroupExpenseScreen.kt` amount field.

**12. Personal total is unstable and unlabeled.** "Total Personal Spent" showed €413.62, then €506.69, then €494.19 with no personal data change, and it never matched the dashboard range. The header is all-time while the dashboard is "This Month", and the same total stays visible on the Incomes and Investments tabs. File: `PersonalExpensesScreen.kt` header card.

**13. Incomes tab contradicts itself.** "Total Recorded Income +€500.00" with "One-Time Incomes (0)" and "No income recorded yet". The €500 recurring income is counted in the total but not listed. File: `PersonalExpensesScreen.kt` incomes tab.

**14. Landscape layout loses the list.** On the Personal screen in landscape the expense list is not visible and the FAB sits on top of the Investments tab (screenshot `qa-screenshots/poco_land.png`). File: `PersonalExpensesScreen.kt` layout.

**15. FAB covers the last expense card** in portrait (amount and delete icon hidden). The list needs bottom padding. File: `PersonalExpensesScreen.kt`.

**16. Registered user gets the "not registered" WhatsApp dialog.** On iQOO, Invite for a user shown as "Found on SplitUp" opened "Since 'Sreejith Rajagopalan' is a custom member or not registered on SplitUp, send them an invite link via WhatsApp!". File: `GroupDetailSections.kt` invite button.

**17. A cleared category budget still raises "1 budget exceeded".**

Steps (iQOO):
1. Personal → Manage Budgets → set Groceries to €10 → save.
2. Add "QA 10 Dec Groceries" €20 → dashboard shows "⚠️ 1 budget exceeded" (correct, screenshot `qa-screenshots/iqoo_budgetchip.png` is the pre-clear state).
3. Reopen Manage Budgets, clear the Groceries field → Done (total drops to €1300, the field is empty).
4. Dashboard: "Total Spent €0.00 · Net Cash Flow €0.00" but still **"⚠️ 1 budget exceeded"** (screenshot `qa-screenshots/iqoo_phantom_chip.png`, dump `text="€0.00" … text="⚠️ 1 budget exceeded"`).

Expected: a cleared limit stops counting as exceeded.
Actual: the empty field is stored as `0.0`; the dashboard chip counts `spent >= limit` without a `limit > 0` guard, so €0 ≥ 0 is "exceeded".
Cause: `DashboardScreen.kt:631` (chip) and `NotificationsScreen.kt:175` (hub budget items). `DashboardAggregator.kt:88` already had the guard, so only the two copies drifted.
Fixed in the tree (`limit > 0.0 && spent >= limit`), unit test `unset category budget does not count as exceeded`.

**18. The group CSV export cannot be re-imported.**

Steps (POCO):
1. Group → ⋮ → Export CSV → save the file (header `ID,Group,Title,Amount,PaidBy,Date,SplitAmong,Currency,Category`).
2. Data & Backups → Import CSV Transactions → pick that file.
3. Result: "No expense rows found in that file". Nothing imported.

A generic CSV with `Date,Title,Amount,Category` imports 2 rows in both decimal styles (`1,234.56` → €1234.56, `2.345,67` → €2345.67), so the parser works; the layouts do not match.

Expected: a file the app exported can be imported again.
Actual: the importer reads fixed positions (`Title` = token 2, `Amount` = token 3) while the group export writes `Group` at token 2 and `Title` at token 3, so every row is treated as a broken amount.
Cause: `CsvExportImporter.kt:98-140`. Fixed in the tree (header-name lookup with the positional fallback), unit test `group export csv round-trips instead of importing zero rows`.

**19. "Cloud sync completed" while dirty rows remain.**

Steps (POCO):
1. Delete QA expenses and a QA group, then Data & Backups → Sync Now.
2. The badge switches to "✨ All changes synced to cloud" and the toast says "Cloud sync completed successfully!".
3. Leave and re-enter Data & Backups: the badge is back to **"⚠️ Unsynced changes pending"**.
4. Settings → Sign Out shows the red "unsynced offline changes" warning right after the sync.

Expected: one source of truth — if rows are still dirty, the sync did not complete.
Actual: `DataManagementScreen.kt:147` forced `hasUnsyncedChanges = false` instead of re-reading the flags, so the screen and the sign-out dialog disagreed. Fixed in the tree (re-read `hasUnsyncedChanges()` and adapt the toast). The underlying reason dirty rows survive the push (likely rows re-marked dirty by the incoming fetch) is **not fixed** and needs a DB-level look on a debug build.

---

## P2 — Security lock (iQOO run)

**20. The PIN fallback never opens by itself after a failed or cancelled biometric prompt.**

Steps (iQOO, lock enabled):
1. Launch the app. The system prompt covers the screen: "SplitUp Security / Unlock SplitUp using biometrics or device PIN / Use password".
2. Press Back (cancel).
3. The app shows the two buttons "Unlock with Biometrics" and "Enter PIN Fallback".

Expected: the PIN pad opens at once, because the callback sets the PIN mode.
Actual: the callback writes an outer `isPinMode` (`MainActivity.kt:1270`, set at `:1304`, `:1308`, `:1312`), while the UI reads a second, shadowed `var isPinMode` declared inside the `Column` (`:1346`). The flag never reaches the UI, so the pad opens only after a tap on "Enter PIN Fallback".
Evidence: `qa-screenshots/iqoo_lock_screen.png`, dump `text="Unlock with Biometrics" … text="Enter PIN Fallback"`.

**21. The lock can be enabled on the iQOO without any biometric confirmation.**

Steps:
1. Settings → Security & App Protection.
2. Toggle "Biometric Security Lock" on.
3. The dialog "Set Fallback PIN to Enable Biometrics" opens at once. No fingerprint prompt appears (POCO shows "Confirm your fingerprint to enable biometric lock").
4. Save PIN → the switch is on and the lock arms.

Expected: a fingerprint (or device credential) confirms the owner before the lock is armed.
Actual: `activity as? FragmentActivity` is null on this device and the `else` branch opens the PIN dialog and then calls `toggleBiometricLock(true)` (`SecuritySettingsScreen.kt:133-137`, `:331`).
Evidence: dumps `ibio1.xml` (dialog text), `u_sec4.xml` (switch on, timeout chips), screenshots `iqoo_lock_on_timeout.png`, `iqoo_timeout_1min.png`.

**22. Wrong PIN has no attempt limit.**

Steps (iQOO, lock armed):
1. Cancel the system prompt, tap "Enter PIN Fallback".
2. Enter `0000`. Text "Incorrect PIN" under the field.
3. Clear the field and enter `0000` again, twice.

Actual: "Incorrect PIN" each time; no delay, no attempt counter, no lockout, no data wipe (dumps `u_wrong.xml`, `u_wrong2.xml`, `u_wrong3.xml`).
Risk: a 4-digit PIN has 10 000 combinations and can be tried without limit.
File: `MainActivity.kt:1370-1383` — the length check sets the error but keeps no counter.
Note: the phone refuses `screencap` while the password field has focus ("Capturing failed"), so the evidence is the accessibility dump plus the code, not a picture.

**23. A PIN-only owner cannot lock the app at all.**

The lock overlay renders only when `isBiometricLockEnabled` (`MainActivity.kt:488`), and the enable flow requires a successful fingerprint on POCO (§ above). So an owner who cannot use the sensor cannot protect the app with the PIN it already stores. On iQOO the enable flow skips the check entirely (#21).
Fix: add a PIN-only mode, or let the enable prompt accept the device credential.

---

## P2 — Receipt OCR on a real receipt (POCO, user photo)

The user took a photo of a paper receipt (ALNA GECI STORE, Passionsstraße 32, 86150 Augsburg, 18.11.2026, 5 items, SUMME €21,85, 7 % VAT €1,43, Nettobetrag €20,4x). Flow: Scan Receipt → Gallery → Auto Crop → "Crop & Run OCR" → "Proceed to Cost Allocation".

Pass: ML Kit ran offline, confidence 80–85 %. The date was read as "Nov 18, 2026" (correct), Total as 21.85 (correct), Netto as 20.40 (receipt 20.4x). Empty-state, crop, rotate and Add Item are usable.

**24. "Match Total" sets the total to the net amount and then claims the items match.**

Steps: on "ML Kit OCR Scan Results" with Netto 20.40, Total 21.85 and Items Sum 83.64, tap "Match Total".
Expected: Total and the item rows reconcile to one number, or the button reports that it cannot.
Actual: Total becomes **20.40** (the net amount, not the receipt's 21.85) and the banner switches to **"✅ Total matches item prices"** while it still prints **"Items Sum: €83.64"**. The allocation screen then shows "Netto €20.40 / Tax €0.00 / Brutto €20.40 / To Split €20.40", so the expense is 1.45 short of the receipt. Screenshots `poco_receipt_match.png`, `poco_receipt_alloc.png`.
File: the receipt editor screen (`ReceiptScanScreen.kt` / `ExtractedReceiptDetails`), "Match Total" handler and the match banner condition.

**25. Line-item extraction turns every receipt line into an item, and swaps name and price.**

On the same receipt the app detected **8 items** (the receipt has 5). Rows: "Datum und Uhrzeit" €18.11, "QA 10 Dec Receipt" €6.36, "6,99 1 0,21 B" €6.78, "4,99 1 0,15 B" €4.84, "Card(AMEX)" €21.85, "7,00 % B" €1.43. The item **name** column holds raw line text or an amount, and the **price** column holds the last number on the line, so the sum is €83.64.
Expected: 5 items with product names and unit prices (6.36 / 0.78 / 4.84 / 3.87 / 6.36), and the payment and tax lines excluded.
Actual: every non-empty line becomes an item, header/footer lines included, so the sum is meaningless and the discrepancy banner fires (€1.45 shown against €83.64).
Files: the OCR line-item parser and the item editor mapping (receipt screen + `ReceiptModels`/line-item builder).

Pass: the Merchant field is editable; the address line was used as the merchant name ("Fasanenst raße 32"), which is weak but editable. The date and total parsing are correct before "Match Total". The receipt was not saved as an expense, so no test data was added.

## P3 — Small issues

- Category chips round to whole euros (€21 / €45 / €88 / €136) while the total is €289.57, so the chips do not add up. File: `SpendingChartComponent.kt` (chip amount formatting).
- Group activity feed count differs between phones (1 on iQOO, 7 on POCO) after the same events. File: `GroupDetailScreen.kt` (activity feed query/render).
- The group invite banner and the member "(Pending)" row are shown to a user who is already a member (same root cause as #3). File: `GroupsScreen.kt` (banner) and `GroupDetailScreen.kt` (member list).
- Greeting is random per launch ("Good day", "Great to see you", "Welcome back"); fine, but the iQOO showed the lowercase profile name. File: `DashboardScreen.kt` (greeting).
- Huge amounts print without thousands separators in the budget projection: "Projected: €1000000063.31 / Limit: €400.00" after entering 999999999.99. Cosmetic. File: `AddExpenseScreen.kt` (budget warning format).
- The Insights screen has no month filter and no tappable chart in this build — only category bars (screenshot `qa-screenshots/iqoo_ins2.png`). If the plan expected both, this screen needs them; the dashboard range chips are the only filters. File: `InsightsScreen.kt`.

---

## Phase 1 — Baseline

| Check | POCO F7 | iQOO 11 | Evidence |
|---|---|---|---|
| App starts, correct account | pass | pass | Settings shows `punartham1993@gmail.com` / `sreejithrajagopalan@gmail.com` |
| Sync badge state | "✨ All changes synced" after Sync Now, then "Unsynced changes pending" (#19) | synced | dumps `poco_syncstate`, `iqoo_*` |
| No crash in first 2 minutes | pass | pass | logcat sweep: no FATAL/Exception |
| Version skew | none | none | both `1.6.3-alpha` versionCode 24 |

---

## Phase 2 — Single-device sweep

Status: **pass** / **fail** / **n/a** (control absent on that screen) / **blocked** (hardware).

| Item | POCO F7 | iQOO 11 | Evidence |
|---|---|---|---|
| Session restore after kill | pass | pass | force-stop → launch restored profile and data; cold start 548 ms / 567 ms |
| Sign-out / sign-in | pass | pass | POCO: unsynced warning → Sync Now → Google picker (`punartham1993@gmail.com`) → dashboard €277.07, profile restored. iQOO: same flow, warning, sign-in |
| Guest mode | not exercised | pass | "Offline Mode — Local data is saved securely", dashboard €0 |
| PIN setup | pass | pass | PIN 1234 saved; no lock at launch while the lock is off. Enabling the lock on POCO needs a fingerprint first (#23); on iQOO the PIN dialog opens with no biometric check (#21) |
| Wrong PIN | **pass** (user-confirmed) | **fail #22** | iQOO: `0000` → "Incorrect PIN" on three attempts, no delay or lockout (dumps `u_wrong.xml`, `u_wrong2.xml`, `u_wrong3.xml`). POCO: the user cancelled the prompt, opened "Enter PIN Fallback" and typed `0000`; the wrong-PIN message appeared as expected |
| Lock timeout | **pass** (user-confirmed) | **pass** | POCO "1 Min": the user left the app for 70 s; it locked (fingerprint asked), and with "Immediately" it locked on every relaunch. iQOO: lock on every return; "1 Min" no lock after 15 s, lock after 72 s (`iqoo_timeout_1min.png`) |
| PIN fallback opens by itself | **fail #20** | **fail #20** | prompt cancelled → "Unlock with Biometrics" / "Enter PIN Fallback" instead of the PIN pad (`poco_lock_screen.png`, `iqoo_lock_screen.png`) |
| Biometric unlock | blocked | blocked | needs a real finger — see Blocked |
| Dashboard greeting, card paging, month switch | pass | pass | 4-dot pager, This Month / 30 Days / This Year / All all switch the card |
| Dashboard cash flow chip | fail #9 | fail #9 | screenshot `poco_dash2.png` |
| Dashboard budget / review chips | pass | **fail #17** | `iqoo_phantom_chip.png` |
| Dashboard group owed/owes | pass | pass | "Owed: +€0.00 / Owe: -€0.00" after cleanup; correct signs with data |
| Personal add / edit / delete | pass | pass | category auto-detect, date chips, payment method, delete confirm |
| Personal split modes, rounding | n/a | n/a | personal entries have no split; group split covered in Phase 3 |
| Personal search, sorting, empty states | pass | pass | search finds by title; "No expenses yet" states |
| Budgets: limits | pass | pass | €10 Groceries limit, form warning "Projected: €20.00 / Limit: €10.00" |
| Budgets: no phantom warning | fail #17 (after clear) | fail #17 | iQOO cleared limit still counted |
| Insights: pacing | pass | pass | "Financial Health: Good pacing. Spending matches historical averages." |
| Insights: month filters, chart taps | n/a | n/a | screen exposes neither; bars only (`iqoo_ins2.png`), dashboard donut is not tappable |
| Subscriptions: create | not exercised | pass | "QA 10 Dec Netflix" €5 Monthly, "Next: Dec 10, 2026" |
| Subscriptions: Mark Paid advances due date | not exercised | pass | after Log Expense: "Next: Jan 10, 2027" (`iqoo_subpaid.png`) |
| Subscriptions: reminders | not exercised | not observed | due-date change verified; the daily worker did not fire during the run |
| Investments: buy + totals | pass | not exercised | €100 "QA 10 Dec Fund" → Total €100.00, Portfolio (1); deleted → €0 |
| Investments: sell / dividend / allocation chart | not exercised | not exercised | no holdings action exposed on the card (only Log/Delete) |
| Groups: create (trimmed name) | pass | pass | long name accepted, trimmed and wrapped |
| Groups: archive / unarchive | pass | not exercised | "Group 'QA 10 Dec Archive' archived"; Archived chip lists it; menu offers Unarchive |
| Groups: add member | pass | pass | Find Friends + Add Member by email |
| Groups: remove member | not exercised | not exercised | left for the owner flow |
| Groups: QR and deep-link invite | pass | pass | QR dialog; deep link opened the right group (`iqoo_invite2.png`) |
| Groups: Find Friends | pass | pass | ⋮ → Find Friends |
| Group expenses: payer ≠ self, custom split | pass | pass | payer chips, custom amounts, sum check |
| Group expenses: edit/delete rules | fail #5 | fail #5 | approval badge stays after approval |
| Group expenses: settle up | fail #4, #8 | fail #4, #8 | `poco_settle2.png` |
| Group expenses: payment portals, popup says "You" | pass | not exercised | Settle Up shows "You" as payer and "Direct App Payment to Akshay Narayan Sivasubramanian"; "Pay with PayPal" was not opened, no money sent (`poco_settle3.png`) |
| Receipts: camera permission JIT | not re-exercised this run | not re-exercised this run | the Scan Receipt entry point was opened, no camera prompt was triggered |
| Receipts: OCR, German dates, allocation, Netto/Brutto | blocked | blocked | no paper receipt — see Blocked |
| Data: CSV export + formula guard | pass | not exercised | share sheet; `escapeCsv` quotes/neutralises `= + - @` (unit-tested) |
| Data: CSV import, both decimal styles | pass | not exercised | `1,234.56` → €1234.56, `2.345,67` → €2345.67 (generic file) |
| Data: group CSV round-trip | fail #18 | not exercised | "No expense rows found in that file" |
| Data: PDF report | pass | not exercised | PDF built, system "Open with" sheet |
| Data: refresh | pass | not exercised | pull-to-refresh and Sync Now on POCO |
| Settings: notification channels | pass | pass | 4 app channels: Group Activity, Subscriptions & Recurring Bills, Account & Security Alerts, Reports & AI Insights |
| Settings: permission denial | pass | not exercised | POST_NOTIFICATIONS revoked → app usable, no crash; granted again afterwards |
| Settings: notification hub | fail #7 | fail #7 | Approvals tab 0 with a pending request (`iqoo_hub2.png`) |
| Settings: currency, theme, About/tour | pass | pass | currency panel, Light/Dark applied, About and tour open |

---

## Phase 3 — Two-device matrix

### Re-run: invite by email, 10 Dec 13:13 (installed build)

Method: POCO creates "QA 10 Dec group" → group page → Add Member → search `sreejithrajagopalan@gmail.com`. The iQOO was idle on its Groups tab ("No Groups Found").

| Step | Result |
|---|---|
| Group created on POCO | pass — header "QA 10 Dec group", "1 • Created by You • Trip", Members (1), "You (Creator)" |
| Search the iQOO email | result card "✨ Found on SplitUp: Sreejith rajagopalan / sreejithrajagopalan@gmail.com" |
| Add B | **fail** — the card shows **"Already in Group"**, no Add/Invite action; a second card "Sreejith rajagopalan — Already in Group — On SplitUp • Sends Group Invitation" offers only "Member" |
| B accepts the invite | **blocked** — no invite was created, so there was nothing to accept |
| Both phones show one group | n/a — the iQOO still shows "No Groups Found"; POCO shows one group with 1 member |

The defect is unchanged on the installed build: membership is decided by display name (`FinanceViewModel.kt:1623`, `GroupDetailSections.kt:142`), so the two "Sreejith" accounts are treated as one person. The fix in the working tree (email-based membership) is not installed. Evidence: `qa-screenshots/poco_addmember_again.png`; logcat: no FATAL/Exception on either phone during the flow.

Test data: the group was deleted again after this check.

| Item | Result | Evidence |
|---|---|---|
| Invite by email, both see one group | fail #1 | invitee is treated as creator when names match |
| Approvals: request reaches the other phone | pass | push + in-app card |
| Approvals: approve / decline | pass | amounts and balances update on both |
| Approvals: retry unchanged → "Already pending" | not re-exercised this run | fix listed in the 1.6.3 changelog; not re-run on the installed build |
| Approvals: edit / delete need approval | pass | diff card "€10.00 → €12.00" |
| Approvals: settlement needs payee approval | pass | iQOO approved, both sides €0 |
| Same-name safety: "You" labels | pass | member rows show "You" for self |
| Same-name safety: balances not merged | fail #1 | one member only, creator/self confusion |
| Same-name safety: settlement rows | fail #8 | direction mixed in the dialog |
| Same-name safety: activity feed and push text | fail #P3 | feed counts differ per phone (1 vs 7); push text names the person |
| Sync: offline add then online | pass | airplane mode add kept and pushed |
| Sync: concurrent edit (last write wins) | not exercised this run | needs two edits inside the same sync window |
| Sync: force-stop mid-write | not exercised this run | force-stop after a completed add was tested (session restore, pass) |
| Sync: quiet sync is delta-only | code-verified, not measured | `whereGreaterThan(updatedAt)` delta path; no full re-download seen in logcat |
| Sync: delete on A does not delete the group for B | not exercised this run | — |
| Push: OneSignal on the right phone | pass | iQOO got the group pushes (in duplicate, #6) |
| Push: Approve/Decline in the shade, opens group, background and killed | not exercised this run | shade actions were not tapped |

---

## Phase 4 — Edge and platform

| Item | POCO F7 | iQOO 11 | Evidence |
|---|---|---|---|
| Airplane mode / Wi-Fi drop and rejoin | pass | pass | wireless ADB reconnected; offline add synced after going online |
| Process death and rotation | pass | pass | state restored, no crash; landscape `poco_land.png` (#14) |
| Split screen | OS limitation | OS limitation | `cmd activity supports-split-screen-multi-window` = `true` on both, but the shell ignores the split: `am start --windowingMode 3` then `4` leaves `dumpsys` tasks in `mode=3`/`mode=4` with bounds `Rect(0,0-1280,2772)` / `Rect(0,0-1080,2400)` (fullscreen). The POCO recents chevron menu lists App info / Kill / Bubble / Uninstall / Lock / Screenshot / Clear — no Split. Long-press, drag and `input motionevent` drag sequences produce no split; iQOO shows a brief black stage, then the fullscreen app. `enable_freeform_support` is null on both. Layout checked at 1280×1386 instead (`poco_halfheight.png`): dashboard, chips, FAB and nav fit with no overlap |
| Large font and display size | pass | pass | 1.3× font reflows (`poco_bigfont_personal.png`); half-height display size pass, then restored with `wm size reset` |
| Dark / light theme | pass | pass | both themes rendered; POCO restored to Light |
| TalkBack labels and touch targets | pass | pass | icon buttons carry content-desc (Notifications, Global Search, Add Expense, Toggle Balance Privacy, Collapse, donut description, Delete Investment, Log Expense); most targets ≥135 px (~48 dp); a few inline icon nodes are ~84×136 px inside larger rows |
| Denied camera / notification permissions | pass | pass | camera JIT prompt; notifications revoked → app usable, no crash |
| Rapid double-taps | pass | pass | repeated Save on a blocked form and double taps on dialogs created no duplicates |
| Back gesture on each screen | pass | pass | back from screens, dialogs and the share sheet returns one level; double back exits to launcher |
| Huge / zero / negative amounts | pass | pass | 0 and -5 disable "Save Expense" (`poco_zero.png`); 999999999.99 accepted, no overflow |
| Long and emoji names | pass | pass | long name wraps in header and list (`poco_longgroup.png`); group emoji picked from the icon grid (adb `input text` cannot send emoji, so an emoji inside the name was not typed) |
| Cold start | pass 548 ms | pass 567 ms | `am start -W` after force-stop |
| Memory | pass 138 MB PSS | pass 137 MB PSS | after the full flow |
| Full logcat sweep | pass | pass | no `FATAL EXCEPTION` or app exception on either phone |

---

## Blocked by hardware

- **Receipt OCR**: no longer blocked. A real receipt was scanned on the POCO; results and defects #24/#25 are above. The camera permission prompt was granted at first use.
- **Biometric unlock**: done by the user's finger on the POCO — the app asked for the fingerprint on relaunch and unlocked. `cmd fingerprint fingerdown` authenticates nothing ("virtualized sensors only"), so the shell cannot repeat it.
- **Screenshots of PIN entry**: the iQOO blocks `screencap` while the password field has focus ("Capturing failed"); UI dumps are the evidence.

**Disclosure:** the iQOO app PIN was set to **1234** during the PIN test and left in place — the app has no remove-PIN path (an empty PIN is rejected with "PIN must be exactly 4 digits."). The user should change it in Settings if needed.

---

## What was fixed in the working tree (not installed on the phones)

`./gradlew testDebugUnitTest` passes: **189 tests, 0 failures** (23 classes).

1. **Membership by email, not name** — `FinanceViewModel.isAlreadyMemberOfGroup()` decides by `memberEmails` when the group stores any email, and falls back to names only for groups without emails. Used by `joinGroupViaInvite()` (read and transaction). Fixes #1.
2. **Add Member dialog** — `GroupDetailSections.isAlreadyInGroup()` checks a contact's email against `memberEmails`/self email. Fixes the false "Already in Group".
3. **Settlement confirmed by the payee** — `addGroupExpense(..., skipApproval = true)` for the direct-record branches. Fixes #4.
4. **Dashboard cash-flow chip** follows the selected range; **"Owe:"** no longer prints a minus for zero. Fixes #9, #10.
5. **Unset budget guard** — the dashboard chip and notification-hub budget items require `limit > 0`; test `unset category budget does not count as exceeded`. Fixes #17.
6. **CSV import by header name** — the group export round-trips; test `group export csv round-trips instead of importing zero rows`. Fixes #18.
7. **Rename no longer rewrites another owner's group** — `syncUserDisplayNameChange()` changes `createdBy` only when every stored member email is the signed-in user's (a single-account group). Fixes #2.
8. **Accepting an invite now promotes the pending row** — `CloudSyncManager` email-match branch adds the user to `members`, removes them from `pendingMembers` (name, email and local-part), and writes both fields. Fixes #3.
9. **Approval decisions clear the requester's badge** — `FinanceViewModelApprovals` reconciles decided requests on refresh and applies the approved payload locally; new `applyApprovalDecisionLocally(requestId, status)`. Fixes #5 at refresh time. The live path still needs a `requestId` on the decision push (open).
10. **One notification per event** — `NotificationHelper.post()` and `SplitUpMessagingService` drop identical content inside 20 s and derive the notification id from the content, so repeats replace instead of stacking. The second local "New Group Expense" post is removed. Fixes #6.
11. **Notification hub approvals** — the hub refreshes group approval requests on open and the tab count, badge and "Clear All" all use the same filtered list. Fixes #7.
12. **Settle Up direction** — the dialog matches the viewer's own name exactly, ignores a payer/payee chip that clashes (no silent direction flip), refuses the same person on both sides, and takes the PayPal handle from the selected payee. Fixes #8.
13. **Amount field focus** — both add-expense forms request focus on a press inside the Amount box. Fixes #11.
14. **Personal screen** — the header total is labelled and filtered to the visible list, it is hidden on Incomes/Investments, recurring income is listed with the matching total, the landscape list is visible, and the list has bottom padding for the FAB. Fixes #12–#15.
15. **Registered user invite** — a contact marked "On SplitUp" gets a real in-app invitation (pending, so the other account accepts it); only unknown names take the WhatsApp dialog. Fixes #16.
16. **Sync badge** — after Sync Now, Data Management re-reads the dirty flags; cloud mirror inserts now use `insertGroupClean()` unless a uid/email repair is needed, so a quiet sync no longer marks rows dirty. Fixes the root of #19.
17. **Security lock** — one `isPinMode` state (PIN pad opens on a cancelled or failed prompt), 5-attempt limit with a 30 s lockout, a PIN-only enable path ("Enable with PIN only"), no silent arming without a PIN, and the overlay falls back to the PIN pad when biometrics are unavailable. Fixes #20–#23.
18. **Live approval decisions** — when a group update carries a decision for one of my pending requests, `reconcileMyDecidedRequestsInGroup()` runs on the spot, so the badge clears without a restart. Fixes the live half of #5.
19. **Receipt "Match Total"** — the expected total now comes from the item prices (net amount only when there are no items) and the match banner needs both numbers above zero. Fixes #24.
20. **Receipt line items** — date/time lines are skipped, "CARD(AMEX)" and "7,00 % B" are recognised as payment and tax rows, a row needs two letters to count as a product, and German header words (Datum, Uhrzeit, Kasse, Rückgeld, Netto, Brutto …) are rejected. Test `testGermanReceiptDatePaymentAndTaxLinesAreNotItems`. Fixes #25.

Tests that guard these: `GroupSafetyTest` (pending promotion, push merge not deleting a same-named invitee's row or resurrecting my own, rename-creator guard) and `ReceiptProcessorTest` (German receipt lines).

**Install check (POCO, 10 Dec):** the debug build (`com.finance.splitup.debug`, side by side with the Play build) installed and started without a crash and with no FATAL in logcat. Guest mode reaches Settings → Security & App Protection, which now shows the new "Enable with PIN only" action; it opens the "Set Security PIN" dialog ("This PIN protects the app on launch…"). I cancelled the dialog, so no PIN or lock was left on the debug app.

Still open: sign in on the debug build and re-run invite, approvals, rename and the receipt scan; the Play build on both phones still shows the old behaviour.

## Blocked tests — need your hand or a physical item (installed build)

Nothing awaits your hand. The POCO lock, wrong PIN, 1 Min timeout and biometric unlock were all exercised by the user. Split screen stays an OEM limitation.

What is left is a build: install the working tree on both phones and re-run Phase 3 (invite by email, approvals, same-name) and the receipt scan.

---

## Cleanup (both phones)

- Deleted: "QA 10 Dec Groceries" (iQOO), "QA 10 Dec Insight" (iQOO), "QA 10 Dec Netflix" subscription and its logged €5 expense (iQOO), "QA 10 Dec Import Comma" / "QA 10 Dec Import Dot" (POCO), "QA 10 Dec Fund" investment (POCO), "QA 10 Dec Archive" group (POCO), "QA 10 Dec A Very Long Group Name …" group (POCO).
- Budget: Groceries limit cleared (iQOO total back to €1300).
- Settings: POCO theme back to Light, display size reset (`wm size reset`, 1280×2772), stay-awake off; notification permission re-granted.
- iQOO: biometric lock switched off again and the timeout returned to "Immediately" (`iqoo_lock_off.png`); the app PIN stays **1234** (no remove path — an empty PIN is rejected with "PIN must be exactly 4 digits.").
- Both phones are unlocked on the SplitUp dashboard, lock off, no `QA 10 Dec` entry left in Personal, Investments, Subscriptions, Groups (active or archived).
