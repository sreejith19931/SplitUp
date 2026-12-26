# Changelog

All notable changes to the SplitUp app will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased] - 2026-12-10 (two-device QA fixes)

### Fixed
- **Two accounts with the same display name could not share a group:** membership was decided by display name, so the second account was shown as "Already in Group" and an invite link made it look like the creator. Membership now uses `memberEmails` when the group stores emails, and falls back to names only for groups without emails (`isAlreadyMemberOfGroup`, Add Member dialog).
- **A settlement confirmed by the payee was reported as recorded but queued as a new expense approval:** the direct-record path now skips the add-approval gate (`skipApproval`), so the dialog and the result agree.
- **Dashboard cash-flow chip used all-time data** while the card used the selected range; the chip now follows the range.
- **"Owe: -€0.00"** no longer prints a minus sign for a zero balance.
- **A cleared category limit still raised "budget exceeded"** (a stored `0.0` limit counted as exceeded at €0 spent): the dashboard chip and the notification-hub budget items now require `limit > 0`. Found on the iQOO after clearing the Groceries limit.
- **The group CSV export could not be re-imported:** the importer read fixed positions (`Title` at 2, `Amount` at 3) while the group export writes `ID,Group,Title,Amount,…`, so a re-import fell into the "No expense rows found" path. Columns are now resolved by header name when a header is present; personal files keep the positional fallback (`group export csv round-trips` test).
- **"Cloud sync completed" was shown while dirty rows remained:** Data Management forced the unsynced badge to false after a sync instead of re-reading the dirty flags, so the badge said synced and the sign-out dialog still warned about unsynced changes. The badge is recomputed from the database after every sync.
- **Dashboard category rows misreported budgets:** rows without a budget showed "€135,60 / €0 (47%)" with a progress bar, and rows with a budget printed share of total spending instead of budget use (Transport showed 33% instead of 47% of its €200 limit). Budget rows now show budget use; rows without a budget show "spent · no budget set" and no bar.
- **PDF statement preview said "1 members" and "1 transfers":** member and transfer counts now use Android plurals in English and German.
- **Archive Group took effect on the first tap with no confirmation**, unlike Leave, Delete and Transfer ownership. It now opens a confirmation dialog; Cancel leaves the group untouched.
- **The "+ Add Subscription" extended FAB had no screen-reader label** (Material3 takes an ExtendedFAB's name from the icon's contentDescription): the icon now carries the "Add Subscription" label.

## [1.7.7] - 2026-12-26 (versionCode 33)

### Fixed
- First production release after closed testing: same verified 1.7.6 code with a new versionCode for Play.
- Dashboard category budget rows show budget use (e.g. Transport 47% of its limit) and "spent, no budget set" without a bar for categories without a budget.
- PDF statement preview counts now use correct plurals (1 member / 1 transfer / 0 transfers) in English and German.
- Archive Group now asks for confirmation first; Cancel leaves the group untouched.
- The Add Subscription button now carries its screen-reader label.
- CI is green again: CodeQL java-kotlin now traces a real Gradle build instead of source-only extraction, and the transient cache outage was re-run clean.

## [1.7.6] - 2026-12-24 (versionCode 32)

### Fixed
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

### Changed
- Data Management's delete-account dialog supports Google-only sign-in without asking for a password.
- R8 keep rules allow shrinking app code again while keeping the reflected constructors that crashed 1.7.1.
- Website and release tooling: honest Play-vs-APK versioning, data-driven legal dates, stricter headers, hardened push relay, and CI checks for the site and scripts.

## [1.7.5] - 2026-12-20 (versionCode 31)

### Fixed
- The What's New text shows the real 1.7.4 items: the Financial Health card, smarter categories, and the dashboard insight line.
- The bug report log hides push tokens.

## [1.7.4] - 2026-12-20 (versionCode 30)

### Changed
- The Financial Health card stays hidden until you add a real income or expense.
- Smarter categories for emergency and medical, functions and parties, bills and rent, and travel. Unknown titles go to Other.
- The dashboard insight line changes.

## [1.7.3] - 2026-12-16 (versionCode 29)

### Changed
- One SplitUp mark on the launcher, splash screen and header, with a clean launch reveal.
- A faster first screen: startup work moved off the launch path.
- Deep links open the right screen on a cold or warm start, including Settings and Personal Expenses.
- Sync, invite and contact lookup fixes from phone testing.

## [1.7.2] - 2026-12-13 (versionCode 28)

### Fixed
- A member who is settled up shows 0,00 in a group on a German phone, not 0.00.
- A PDF statement shows the date of each row instead of the word "Today".

### Changed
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

## [1.7.1] - 2026-12-11 (versionCode 27)

### Fixed
- Approvals are decided by account, not by display name. A request is addressed to the member who can approve it, so two accounts with the same name no longer receive or block each other's requests.
- The payer of a shared expense is picked by member row, not by a name match.

## [1.7.0] - 2026-12-11 (versionCode 26)

### Changed
- Adding a member is a tap on a member chip. Typing names with commas is gone.
- The paid-by field on the shared expense editor is a drop-down.
- Filter chips stay above the group list, and the group list is drawn again under them.
- The + in the landscape group pane opens the add-expense form.

### Fixed
- Two accounts with the same display name keep separate member rows: the creator, the payer and the invite each resolve by account, and only your own row reads "You".
- A removed invite stays removed and its link is revoked.
- A shared display name carries no address, so an invite keeps its own row.
- The invited account sees the invite banner.
- A join that a stale phone has not pulled is kept, and its leftover invite is dropped.
- At a large text setting the wordmark, the bottom-bar labels, the group header, the split labels and the last list row stay whole and clear of the floating button.

## [1.6.4-alpha] - 2026-12-10

### Fixed
- Lock: no built-in PIN, saved lockout with backoff, "Forgot PIN? Reset app data", screenshots blocked, weak PINs refused.
- Groups: owner is an account, not a display name; only the owner can delete or remove members; members can leave.
- Backup: real restore result, merge by age, investments in the file, investment CSV import.
- Receipts: currency for every offered code; the scanned photo stays with the expense.
- Sync: merge conflicts are reported, future clocks are clamped, stale data is flagged.
- Security: "Sign out other devices".
- Version code 25.

## [1.6.4-alpha] - 2026-12-11 (namesakes, offline identity & UI polish)

### Changed
- **Exchange-rate card shows every supported currency** (including EUR) regardless of which default currency is selected — a hardcoded list had made EUR invisible whenever the default was switched away from it.
- **In-app version label** now reads "SplitUp v1.6.4-alpha (25)".
- **UI density & big-font pass:** group names and expense descriptions/date lines wrap to two lines instead of truncating; all fixed-height buttons/fields are now min-heights, so larger display sizes and font scales (1.3×) never clip button text.

### Fixed
- **A local delete mark deleted the shared group document:** `handleSnapshotUpdates` called `doc.reference.delete()` when the group id was in the phone-side tombstone set, so every restored copy of Saturday Plan was gone within ~10 s of app start. A local mark now only cleans local data; it is cleared when the cloud doc still exists and lists the account, and `verifyGroupActiveOrPurge` no longer purges on a local mark alone.
- **A synced group could copy itself:** a cloud group doc with no `id` field deserialized with a fresh random id (the `Group.id` default), so each pull looked like a new group, was stored and pushed back — Saturday Plan reached more than 40 cloud copies. Every cloud group read now takes the id from the document path (`Group.withDocumentId`); the group document also stores its `id`.
- **A transient network error could permanently delete a group for every member:** when a device's read of the global group doc threw (flaky connection), the catch returned null and the code tombstoned the group in `deleted_groups` and erased it everywhere — this destroyed Saturday Plan on 2026-12-08 (tombstone had no `deletedBy`, which identified the path). A thrown read now never tombstones: the group and its link are kept and the next sync retries. Tombstones are now only written after a *successful* read proving absence, and they record `deletedBy` so they stay rules-removable.
- **The cloud-vs-phone comparison could delete a locally committed group on a lagging query:** the `whereArrayContains` queries are eventually consistent, so a momentarily empty result made clean local groups look "orphaned". Local groups are now only removed after a direct single-doc read *succeeds* and confirms the doc is really gone; any read failure keeps the local copy.

## [1.6.3-alpha] - 2026-12-08 (Bug hunt, audit & UX fixes)

### Changed
- **Behavior change testers will notice: adding an expense to a group as a non-owner now sends an approval request to the owner first** (self-paid adds stay instant). This closes the last gap in the approval model — adds change everyone's balances, so they now get the same owner review as edits, deletes and settlements.
- **Dashboard greeting greets you by first name** ("Hello again, Sreejith 👋") — viewer-local only, per user request.
- **Portal-payment confirmation popup shows "You"** instead of your own display name (e.g. "€16.00 from You to Geetika in 'Saturday Plan'"), consistent with the rest of the viewer-local name handling.

### Refactoring & Tests (P2 round)
- **Dashboard aggregation extracted & unit-tested:** the ViewModel's 7-flow combine body (spent, income, cash-flow, category percentages, group owed/owes, budget overages, subscription counting) moved into a pure `DashboardAggregator`; covered by 6 new tests in `DashboardAggregatorTest`.
- **Money-math property suite:** `SettlementMathPropertyTest` adds 8 tests (settlement zeroing, money conservation, custom-split remainder, FX conversion, no-overpayment).
- **`CalculateGroupSettlementsUseCase` hardened:** negative entity amounts are logged and clamped so one bad row cannot corrupt settlement suggestions.
- **Group restore split** out of the full cloud fetch into `restoreGroupsFromCloud` (own-docs + shared-by-uid + shared-by-email + local tombstone purge).

### Fixed
- **Retrying an unchanged approval request withdrew it instead of no-oping:** the dedup check in `createApprovalRequest` ran AFTER the supersede-withdraw, whose exclude-list was always empty — so the "Already pending" path set the live request to WITHDRAWN (owner saw it vanish), and re-edits transiently withdrew-then-recreated the request. The withdraw now runs after the dedup early-return and spares the request being updated.
- **A group could be tombstoned as deleted mid-creation:** `syncGroupToCloud` wrote the user's subcollection link before the global group doc; a fetch in that window saw the link without a global doc and deleted the group everywhere. Both docs are now written in one atomic batch (global doc included), and the merged expense list is computed BEFORE the write so the doc mirror can't lag the subcollection.
- **A failed expense-subcollection write could erase edits on other devices:** fetching replaced the group's expense list with the subcollection contents; if a push wrote the group doc but the subcollection merge failed, every fetching device silently lost those edits. The fetch now merges the doc mirror with the subcollection by per-expense `updatedAt` (new `mergeFetchedGroupExpenses`, unit-tested) and never resurrects tombstoned ids.
- **Members joining via email-matched groups overwrote the whole group doc** with their (possibly stale) fetched copy — the write is now a field-level update with `arrayUnion` for member uids.
- **Self rename could be reverted by other devices:** `syncUserDisplayNameChange` didn't stamp `updatedAt` on renamed expenses, so the per-expense LWW merge treated the rename as a legacy row and kept the old name. Renames now stamp and win.
- **Adding an expense bypassed the approval model:** edits, deletes and settlements by non-owners required the owner's approval, but an ADD (which changes everyone's balances) applied unilaterally. Non-owner, non-payer-self adds now go through an `EXPENSE_ADD` approval request (self-paid adds stay friction-free).
- **App re-locked instantly when returning from PayPal/Venmo/Revolut** (biometric timeout 0): the direct payment-URL launches never set `isExternalActionInProgress` (only UPI and app-fallback paths did). All portal launches now set it.

### Fixed (P0/P1 audit batch)
- **Spurious biometric re-lock after payment-portal roundtrips** (lock timeout > 0): the elapsed-time check measured against a stale previous-backgrounding stamp, so even a 10-second PayPal trip could lock the app. External-action stops now still record the timestamp; only the timeout==0 instant re-lock is waived during a portal roundtrip.
- **Every quiet sync re-downloaded all data**: the delta sync fell back to a FULL fetch whenever the delta query came back empty — including on every no-change cycle. Full sweeps are now capped at one per 6 hours (legacy `updatedAt == 0` rows still get their periodic safety net); an empty delta otherwise means done.
- **A request whose change was already applied showed an actionable card**: a PENDING approval whose target expense already matches the payload (owner approved on another device, status write raced) is now auto-reconciled to APPROVED instead of inviting a double-apply (e.g. duplicate settlement). Predicate unit-tested (`ApprovalReconcileTest`).
- Approval requests are only ever created for a **real email owner** — a memberEmails row without an `@` now falls back to direct apply instead of queueing an undeliverable request.
- Silent exception swallows in FinanceViewModel network paths (registered-user fetch, approval flow, currency/handle cloud writes, activity-log undo, contact-join check) now log with context for field diagnosability.

### Changed
- Complexity reduction (−900 lines net): approval + settlement logic split into `FinanceViewModelApprovals.kt`, approval cloud-sync + push delivery split into `CloudSyncApprovals.kt`, group dialogs/QR/PDF/approval-card composables split into `GroupDetailSections.kt`; the 6 duplicated persist+sync blocks collapsed into `persistAndSyncGroup`/`persistNewGroup`; dead code removed (`GroupExpenseEntity` + Room v25 migration dropping the mirror table, unused VM/PDF/MainActivity functions).

## [1.6.2-alpha] - 2026-12-07 (Play readiness & sync integrity)

### Added
- **Approval-request transparency for requesters:** when a change needs the owner's (or payee's) approval, the group page now shows "Your change is awaiting approval" with the approver's name, the affected expense card is badged "⏳ Edit/Delete pending approval", and retrying the same unchanged request says "Already pending" instead of silently re-sending — the owner now receives exactly ONE request per change (re-edits replace the earlier request's payload). Approved/declined decisions are pushed to the requester directly.
- **Group Activity Feed now survives reinstalls and shows other members' actions:** every activity entry is mirrored to a shared cloud subcollection (idempotent), and opening a group catches up the last 100 entries — the feed no longer resets to empty on a fresh install.
- Pending approval requests load straight on the group page (catch-up fetch in addition to the push/poll paths) — actionable approval cards now on the default tab too.
- CSV import of transactions from the Data & Backups screen (silent — no budget warnings or category learning for historical data; both `1,234.56` and `1.234,56` amounts, quoted fields).
- Account deletion wipes all cloud data **before** deleting the auth user (token revocation used to make every subsequent Firestore delete fail rules-reviewer-critical), with a clean recovery path when recent-login is required.

### Fixed
- **Group balances could silently absorb another member into yours:** the members/memberEmails parallel arrays were written in invite order while members kept join order, so the signed-in user's own row could carry another member's email — the balance calculator then treated that member as self and collapsed all their payments and shares into you. Saturday Plan showed "You are owed €35.23" when in fact the user owed €36.66 and the other member was owed €54.61 in total. Self is now resolved by display name first, the email-by-index shortcut no longer runs for expense names, and group pushes rebuild the email array name-aligned from the users directory (self's row validated against the signed-in email). Corrupted cloud docs (Saturday Plan, Hannover Trip, Test 2) were repaired.
- **Groups containing receipt-scanned expenses were silently un-syncable:** `ReceiptLineItem` had no no-arg constructor, so any cloud doc with line items failed to deserialize and the whole group doc was dropped from realtime and fetch sync — affected groups were fully invisible after a reinstall. All scanned-receipt line items now round-trip correctly.
- Personal expenses list, dashboard expense sections and group expense history are sorted chronologically (string sorts put 'Nov…' above 'Dec…' and Today/Yesterday sections mid-list); dashboard groups now order by real activity instead of random UUID order.
- Signing back in after a reinstall/wipe no longer shows Quick Setup for existing accounts: the cloud onboarding check uses exponential retry (up to ~22s) and completing setup is non-destructive — existing budgets/profile are kept ('Welcome back — your existing settings were kept.').
- OneSignal push taps now route to the referenced group (click listener, matching v5 API); notification taps from the relay no longer dead-end.
- Deep-link invite joins are idempotent (no duplicate 'Member Joined' push), links are consumed on first handling, profile QR links are no longer treated as group ids, and pasted full invite URLs work in the join dialog.
- Simultaneous joins use a transactional member append — concurrent joiners can no longer drop off the members list.
- Balance self-resolution (`getUserNetBalance`/settlements) uses the signed-in email so stale display names no longer yield 0.00/'Settled up' or wrong settlement rows; Groups 'Total Net Balance' excludes archived groups.
- Recurring expense toggle on the expense path actually creates the recurrence; recurring reminder key includes the cycle date so each cycle re-alerts; recurring/subscription alert amounts format with 2 decimals.
- Unset category budgets no longer phantom-trigger warnings (`-1` sentinel, `limit > 0` gating); budget analytics and spend-vs-budget comparisons filter to 'This Month'.
- Update checker: stable releases supersede same-version alpha/beta builds.
- Recent searches saved after a debounce instead of every keystroke; clearing all data also wipes pending-payment store and receipt images.
- Removing a member notifies the removed member and works without a live cloud group lookup.

### Changed
- Cloud sync fallback for relay `ONESIGNAL_APP_ID` (env-overridable); CI secrets refreshed.

## [1.6.1-alpha] - 2026-12-05 (device QA fixes)

### Added
- Approval request cards (notification hub + group detail) show the exact requested change as a field-by-field diff (title, amount, paid-by, date, split, category) instead of a generic summary.
- PayPal / Venmo / Revolut payments open the payer's payment app directly when the payee hasn't set a handle (Play Store → website fallbacks); the settlement is still recorded and the payee is notified.

### Changed
- Expense owner (payer) or group owner can now edit/delete their own expenses without an approval round-trip.
- Approval pushes and action cards are delivered only to the addressed approver, and undeliverable requests are never created — changes without an addressable approver (e.g. name-only payee settlements) apply directly.

### Fixed
- Subscription "Mark Paid" now advances the next due date (Monthly/Weekly/Yearly, skipping missed cycles) so a paid bill stops reminding immediately.
- Date picker opens on the field's real date for UTC+ time zones (Material3 expects UTC-midnight millis; CET showed the previous day).
- Dashboard summary card pages are reachable via tappable indicator dots (swipe inside the nested scroll hierarchy was unreliable on some devices).
- Group names are trimmed on create/edit (no more trailing spaces in dialogs and notifications).

## [1.6-alpha] - 2026-12-04 (versionCode 20)

### Added
- **Payment detector overhaul:** German decimal amount parsing (12,50 € no longer parses as 1250), European bank/wallet app recognition (PayPal, Revolut, N26, ING, Sparkasse, DKB, Trade Republic, Klarna), German expense/income keywords, false-positive filtering (balance statements, OTP, order/shipping, promos), 90 s dedup debounce, and stable per-transaction notification IDs.
- **Detected-payment review inbox:** detections persist on-device; new "Detected Payments" screen lists them with Review & Add / Dismiss. Payment notifications are grouped with a tappable group summary; Dashboard shows a review chip when items are pending.
- **Detection modes:** choose "Ask me first" (review inbox) or "Auto-save" (straight to Personal expenses with a confirmation notification; falls back to the inbox if the save fails) in Security & App Protection.
- **Due-date reminders:** daily worker reminds about subscriptions, recurring bills and income 2 days before they are due (deduplicated per item per day), including overdue nudges.
- **Receipt scanner (German):** detects dd.mm.yyyy / dd.mm.yy / ISO / slash dates with DATUM-keyword preference and normalizes to the app format; date and Netto (before tax) fields in the verification screen; Netto/Brutto (after tax) shown on the cost-allocation screen; date pre-fills allocation and Add Expense.

### Fixed
- Tapping the collapsed payment-notification group no longer opens the app without review options.
- Dashboard date correctness: last-month expenses with EU-format date strings (CSV imports) no longer count into "This Month"; Budget & Category Analytics card and budget alerts now follow the selected month range; CSV import normalizes European dates and amounts (1.234,56 no longer imports as 0).
- Guest data loss on app update (cold-start sign-out wipe) and guest→account data transfer.
- Push delivery via server-side relay (no secrets in APK); approval flows now reliably notify owners/requesters.
- Date picker always opened on today instead of the expense's real date.
- Pink wash restored for negative amounts across screens.

### Removed
- Sample/demo receipt paths from the scanner and receipt screens (empty states instead).

## [1.5-alpha] - 2026-11-25

### Added
- **Investments & Assets Tracking:**
  - New `InvestmentEntity` (Room v23) with categories (Stocks, Mutual Funds, Crypto, Real Estate, Provident Fund, Gold, Bonds), broker/platform, and BUY/SELL/DIVIDEND_RETURN transaction types.
  - Full add/edit/delete with cloud sync, delta sync, and LWW conflict guards.
  - Personal Expenses screen: dedicated Investments tab with portfolio total and per-asset cards (tap to edit).
  - Dashboard "Investments & Assets" summary card; Insights "Portfolio Asset Allocation" breakdown; Investments CSV export and full-app-summary PDF section.
- **Replay Interactive Product Tour** button in About screen.

### Fixed
- Pull-path LWW guards for expenses/incomes/recurring/investments: older remote records can no longer clobber newer local edits.
- Pulled incomes/recurring/investments now insert clean (no timestamp bump) — eliminates the re-push echo every sync cycle.
- "Add Investment" button on the Investments tab now opens the Investment form (previously opened the Expense form).
- Centralized large-amount notification thresholds (income €200, expense €200, investment €500 EUR-equivalent).
- Settings row labels wrap to two lines instead of clipping under large system fonts.
- Demo tour scrim now blocks touches on background content and navigation bar; system back is owned by the tour; step badge centered above the highlighted target.
- Live FX rates persist across restarts (no more hardcoded-rate balances before first refresh); migrated to `api.frankfurter.dev`.
- Notification-shade Approve/Decline moved to WorkManager with an owner re-verification guard (no more 10s broadcast-window risk).
- PIN hashing upgraded to salted PBKDF2 (transparent migration from legacy unsalted SHA-256 on next successful unlock).
- CSV export neutralizes spreadsheet formula injection (=, +, -, @ prefixes).
- `user_lookup` collection replaces full `users` collection scans for contact matching and member-uid resolution.

## [1.4] - 2026-11-15

### Added
- **Actionable Push Notifications & Dedicated Channels:**
  - Implemented background `NotificationActionReceiver` for inline **Approve** and **Decline** quick actions directly in the notification shade without opening the app.
  - Configured 4 dedicated Android notification channels with distinct importance levels (Budget alerts, Group approvals, Payments, Subscriptions).
  - Added precise deep-linking routing straight to target screens and groups.
- **Group Governance & Owner Approvals:**
  - Added creator-only `requireApproval` settings and approval workflow (`GroupApprovalRequestEntity`) for unowned group expense edits and deletions.
  - Configured default group sorting by latest activity (`updatedAt` and expense timestamps).
- **Full-Screen Notifications Hub:**
  - Replaced legacy notification sheets with a full-screen `NotificationsScreen` featuring smooth vertical slide-in transitions and direct alert navigation.
- **Smart Budgets & AI OCR Enhancements:**
  - Integrated category spending limits, mid-month pacing rate forecasting, and ML Kit receipt scanning for discounts and coupons.
- **Security & Offline Sync:**
  - Added configurable **Biometric Lock Timeout Delay** (*Immediately, 1m, 5m, 15m*) in Security Settings.
  - Added real-time **Offline Sync Badge** and robust multi-user Cloud Firestore persistence.
- **Interactive Product Demo Tour:**
  - Implemented a window-level guided product walkthrough (`DemoTourOverlay`) that automatically navigates users through Dashboard, Quick Actions, Personal Expenses, Groups, and Settings with full system-bar scrim protection.
- **Security PIN Enhancements:**
  - Upgraded Fallback PIN setup during onboarding and security settings to require double-entry confirmation (`Confirm 4-Digit PIN`).
- **3-Dot Overflow Menus:**
  - Added clean `MoreVert` 3-dot overflow menus to the top app bars for Personal Expenses and Groups screens.
- **JIT Onboarding & Compact UI:**
  - Streamlined onboarding by replacing upfront permission walls with Just-In-Time (JIT) requests and optimized compact group cards.

### Fixed
- Fixed auto-distribute exact split residual distribution bug.
- Standardized group and personal expense card font scales for visual balance.
- Fixed notification clear persistence bug by adding `dismissedNotifications` to `remember` keys.
- Fixed group "Settled up" status calculation to verify pending member transfers.
- Fixed archived group tab selection lock in `GroupsScreen`.
- Fixed fallback PIN recognition bug by aligning custom hash storage with `"security_pin_hash"`.
- Suppressed positive cash flow banner when net cash flow is exactly zero.
- Configured guest fallback email to `user@splitupfin.vercel.app` and deactivated profile editing in guest mode.

## [1.3] - 2026-11-13

### Added
- **Spending Insights & Trends:** Added `InsightsScreen` with monthly overview and category breakdown.
- **App-Wide UI Polish:** Added pulsing loading animation, celebratory settlement dialog, and Navigation 3 transitions.
- **Universal App Links & Vercel Domain:** Upgraded to `splitupfin.vercel.app` with Android App Links verification.

## [1.2] - 2026-11-13

### Added
- **Authentication & Security:** Guest mode, biometric lock, 4-digit PIN, and email verification.
- **Dashboard & Personal Expenses:** Pull-to-refresh sync, interactive donut chart filtering, and cash flow summary.
- **Group Expenses & Invitations:** Split progress bars, "Settle Up" shortcuts, and member invitation workflow.
- **Search & Subscriptions:** Recent search history persistence and recurring bills manager.

### Fixed
- Fixed archived groups persistence and pre-sign-out unsynced offline changes check.
