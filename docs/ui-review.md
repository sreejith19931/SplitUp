# SplitUp UI review

> **Status (24 December 2026): historical snapshot** of the 1.6.4-alpha build.
> UI changes since then are listed in `CHANGELOG.md`; recheck any open item on
> the current 1.7.6 build before acting on it.

Build reviewed: `1.6.4-alpha` (versionCode 25), POCO 25053PC47G (1280 x 2772, 452 dpi).
Date: 10 Dec 2026.

## Counts by severity

- **High: 12**
- **Medium: 40**
- **Low: 16**
- **Total: 68**

## How the screens were captured

The shipping build sets `FLAG_SECURE`, so Android writes a black image for every
screenshot. For this review only, I built a QA copy from the same source with
that one line disabled. It installs as `com.finance.splitup.debug`, side by side
with the real app, and it was uninstalled when the review ended. The real app,
its data and the git tree were not changed.

All screenshots are in `docs/ui-review/`. Screens 01–22 and 37–38 are dark theme
(phone default). Screens 23–35 are light theme, set inside the QA copy to check
both themes.

The test group `UI_Review_Trip` (one pending member, one €40 expense) existed
only in the QA copy and was removed with it.

## Findings

| # | Screen | What it is now | What it should be | Severity | Shot |
|---|--------|----------------|-------------------|----------|------|
| 1 | First launch | The same action has three names: tab `Register`, footer `Sign Up`, top bar `Create Account`, button `Sign Up & Verify Email` | One word everywhere, for example `Create account` | Medium | 01, 02 |
| 2 | First launch | `Try SplitUp as Guest` gives no hint of what a guest is or what is lost | Add one line: "No account. Data stays on this phone only." | Medium | 01 |
| 3 | First launch | A Google failure prints `ensure your Release SHA-1 fingerprint is added to Firebase Console` | `Google sign-in is not set up for this build. Use email instead.` Log the rest | Medium | code: `AuthScreen.kt:426` |
| 4 | Onboarding | The progress bar is already full at step 1, above a form numbered 1–4 | Show `Step 1 of 4`, or remove the bar | Medium | 03 |
| 5 | Onboarding | Budget fields show 400 / 200 / 300 / 250 / 150 as if they were the user's own budgets | Mark them as examples, or start empty with a `Use example budgets` button | Medium | 03 |
| 6 | Onboarding | `Skip Setup` does not say what is kept or skipped | `Skip for now — you can set these in Settings` | Low | 03 |
| 7 | Onboarding | `Complete Setup & Get Started` sits under a long form, below the fold | Keep the main action pinned at the bottom | Medium | 04 |
| 8 | Dashboard, first open | The notification permission sheet appears before any useful content, and both choices look identical | Ask after the first real event, and put the reason on the dashboard instead | Medium | 05 |
| 9 | Dashboard, light theme | The permission sheet is a dark slab with cyan buttons on a light screen | Follow the app theme | Medium | 25 |
| 10 | Dashboard tour | The `🎯 Net Worth Overview` label sits on top of the filter chips and hides `Last 30 Days` | Place the label above or below the target, never over another control | Medium | 06 |
| 11 | Dashboard | `Owe: -€40.00` reads as a double negative; elsewhere the app says `You owe €40.00` | `Owe €40.00` with no minus sign | Medium | 26 |
| 12 | Dashboard | The empty budget chart is a 500 px blank card, and the FAB covers the right edge of the budget row | Collapse the chart when there is no data; add bottom padding for the FAB | Medium | 26 |
| 13 | Dashboard | `ALPHA` badge next to the logo; green `Offline Mode — Local data is saved securely` banner | Drop `ALPHA` from release builds; make the offline banner neutral grey | Low | 07, 26 |
| 14 | Dashboard | `Good day, Friend!` when no name is known | `Welcome to SplitUp!` or ask for a name once | Low | 07 |
| 15 | Cold start | About one second of plain white screen before the app appears | Show the SplitUp logo splash from the first frame | Medium | 42 |
| 16 | Cold start | A guest is returned to the sign-in screen after the app is killed | Reopen directly in guest mode, with `Sign in` offered in Settings | Medium | 42 |
| 17 | Groups list | `-€40.00` in red on a blue card: about 2.5:1 contrast, and red-on-blue reads as an error | White or navy amount on the blue card; keep red for the status pill only | High | 20 |
| 18 | Groups list | The filter row is cut at the right edge (`Archived` shows as a sliver) | Fit 6 chips, or add an edge fade and scroll hint | Medium | 08, 20 |
| 19 | Groups list | Each card shows two red pills, `You owe €40.00` and `Settle Up`; the second only opens the group | One status pill; make the pill itself the settle action, or drop it | Medium | 20 |
| 20 | Groups list | Zero balance is shown as `+€0.00` | `€0.00` or `Settled up` | Low | 08 |
| 21 | Group detail | Header says `Members (1)` while two member chips are visible | Count pending members separately: `1 member • 1 invited` | Medium | 13, 17 |
| 22 | Group detail | Three ways to do one thing: `Settle Up`, `Pay Member`, `Settle Up Now` | One primary `Settle up`; move `Pay someone else` into the menu | Medium | 17 |
| 23 | Group detail | `✨ All Square` in the hero, then `All Members Are Fully Settled Up! 🎉` below | Keep one | Low | 13 |
| 24 | Group detail | Empty state says `Tap + or Scan Receipt` but this screen has no Scan Receipt control | `Tap + to add the first expense` | Medium | 13 |
| 25 | Group detail | The FAB covers the `Your share: €40.00` text on the last expense row | Add 80 dp bottom padding to the list | High | 17 |
| 26 | Group detail | The `Net Status` column header labels a column of amounts that already read as status | Remove it | Low | 17 |
| 27 | Activity feed | `Added 'Dinner' (€40.00) By Akshaya`. I added it; Akshaya was only the payer | Name the person who made the change, with `paid by` as the subtitle | Medium | 19 |
| 28 | Group menu | `QR Invite`, `Export CSV`, `Export PDF` are stacked between `Share` and `Archive` | Group under `Invite` and `Export`; use `Show QR code` | Low | 37 |
| 29 | Add shared expense | `Split Among Members` starts with only `You` ticked, so a "shared" €40 became 100% mine, with no warning | Tick all members by default, and warn when a participant list has one person | High | 14, 16 |
| 30 | Add shared expense | `Expense Date` appears as a heading and again as the field label; `Today` and `Yesterday` chips repeat it | Keep the field only, with the chips | Low | 14 |
| 31 | Add shared expense | `Save Shared Expense` is the last item of a long scroll, never visible on open | Keep the save button pinned above the keyboard | High | 14 |
| 32 | Add personal expense | `Paid By` is asked for a personal expense, and `Today`/`Yesterday` chips repeat the date field | Hide `Paid By` for personal expenses; keep one date control | Low | 31 |
| 33 | Add expense forms | The selected `Expense` entry type is pale grey, while every other selected control in the app is blue | Use the primary container colour for the selected chip | Low | 31 |
| 34 | Add expense forms | Category chips and sub-category chips are clipped at the right edge on the first screen | Same fix as #18 | Medium | 31 |
| 35 | Receipt scanner | No back arrow in the top bar; `OCR` in the title; a torch icon is shown while the camera is off | Add back, use `Scan a receipt`, hide the torch until the camera runs | High | 32 |
| 36 | Receipt scanner | `automatic line-item OCR extraction` | `Reads the items and prices from the photo` | Low | 32 |
| 37 | Settle up dialog | `Pay with Revolut` is cut off at the bottom of the dialog, behind the Close row | Fit all payment options, or make the list clearly scrollable | High | 18 |
| 38 | Settle up dialog | The sheet jumps from `Payment Amount` to `2. Direct App Payment`; there is no step 1 | Remove the number, or add the missing first step | Medium | 18 |
| 39 | Settle up dialog | `Opening a payment app does NOT record the payment — confirm below after you send it.` | `Paying in another app does not count as paid. Come back and tap Confirm.` | Medium | 18 |
| 40 | Settle up dialog | `Confirm Payment`, `Pay with PayPal` and `Pay with Venmo` are three identical blue buttons | One filled primary, the rest outlined | Medium | 18 |
| 41 | Notifications | `1 pending items requiring your attention` | `1 item needs your attention` / `2 items need…` | Low | 27 |
| 42 | Notifications | `Clear All` in red rejects every pending approval request and deletes every alert in one tap | Confirm first: "Clear all 3 alerts? 1 pending request will be declined." | High | 27 |
| 43 | Notifications | Alerts have no time or date | `2 days ago` under each row | Medium | 27 |
| 44 | Notifications | A 200 px gradient hero repeats the title and the count | One compact header row | Low | 27 |
| 45 | Search results | Metadata wraps to three lines and the amount sits on the first line only | Two lines: title, then `Group • Paid by X • Today` with the amount right-aligned on line 1 | Medium | 29 |
| 46 | Search | One item is called `Groups`, `Shared` (filter) and `Group Expenses` (heading) on the same screen | One word: `Groups` | Medium | 29 |
| 47 | Search, empty | A single grey line in an empty page; no recent searches, suggestions or example queries | Show recent searches, or 2–3 example queries | Low | 28 |
| 48 | Settings, guest | The profile card shows `Guest User` and `user@splitupfin.vercel.app`, as if that were a real account | `Guest — data stays on this phone` plus a `Sign in` action | High | 21 |
| 49 | Settings, guest | `Edit Profile` is disabled but still drawn as a full blue button with grey text | Hide it, or show it outlined with "Sign in to edit" | Medium | 23 |
| 50 | Settings, guest | `Sign Out` and `Sign out other devices` are offered to an account that never signed in | `Exit guest mode`; hide the other-devices card | Medium | 22, 35 |
| 51 | Settings | `Last synced: Dec 10, 2026 20:47` next to `Today, 8:45 PM` elsewhere | One format everywhere: `Today, 20:47` | Medium | 21 |
| 52 | Settings | `Common Exchange Rates (Base: 1 EUR)` stays on EUR when the default currency changes | Base the table on the default currency, or say `Base: 1 EUR` in the heading only | Medium | 21 |
| 53 | Settings, guest | `My QR Code` builds a profile QR for a guest with no account | Hide it for guests | Medium | 33 |
| 54 | Find Friends, guest | The banner says `Sign in from Settings`, but Settings has no sign-in button for a guest | Add `Sign in` to Settings, or link the banner straight to sign-in | High | 39 |
| 55 | Find Friends, guest | It asks for contacts access for a feature it says guests cannot use yet | Ask for contacts only after sign-in, or hide the card for guests | Medium | 39 |
| 56 | Find Friends | `Contacts Prominent Disclosure` heading and an `I Understand & Grant Permission` button | `Why SplitUp needs your contacts` and `Allow contacts` | Medium | 39 |
| 57 | Security | `Prominent Disclosure:` plus a full paragraph on Android 13 greyed-out settings inside the card | Two plain sentences, and a `How to enable` link for the rest | Medium | 35 |
| 58 | Security | `Change PIN` is shown when no PIN exists; `Enable with PIN only` looks like a toggle but is a text link | `Set PIN`, then `Change PIN`; make the second a switch row | Medium | 35 |
| 59 | Data & Backups | A guest sees `⚠️ Unsynced changes pending` and `Never synced on this phone` in red | Say `Saved on this phone. Sign in to sync.` | Medium | 34 |
| 60 | Data & Backups | `Backup JSON` / `Restore JSON` with no explanation; export uses a table icon and import uses an upload arrow | `Backup file` / `Restore from file` with a one-line description, and opposite icons | Low | 34 |
| 61 | Data & Backups | The `Clear All App Data` confirm is a blue button | Red `Delete all data`, with a backup reminder | Medium | code: `DataManagementScreen.kt:516` |
| 62 | Create group, invite | The WhatsApp invite appears before the group exists and the link is `…/invite?groupId=new_group` | Create the group first, then send the real link; or say "Invite after you create the group" | High | 12 |
| 63 | Create group, invite | `Since 'Akshaya' is a custom member or not registered on SplitUp` and the message plus link repeated twice | `Akshaya is not on SplitUp yet. Send them this link.` Show the link once | Medium | 12 |
| 64 | Remove member | Dialog title is just `Remove Member`; no undo | Title with the name, plus `You can add them back later`. Consider Undo | Medium | 36 |
| 65 | Delete group | The confirm button is blue, and the body says expenses and balances "will be removed" with no undo | Red `Delete group` and a plain "This cannot be undone" line | High | 38 |
| 66 | All screens, light theme | Status bar time and battery icons are white on the near-white background | Set dark status bar icons in light theme | High | 23, 24, 26, 31, 34, 35 |
| 67 | Settings, rows | The Settings row says `Data Management, Reports & Backups`, the screen title says `Data & Backups` | Same label in both places | Low | 21, 34 |
| 68 | Add shared expense | The recipient row says `Split: You` in the expense history, and nothing explains that one person covers the whole amount | After #29, show `Split: You and Akshaya` or `Not split` | Medium | 17 |

## What already looks good

- One type family (Manrope) and one colour token set. Light and dark themes are
  both complete, with no default Material pink or lavender anywhere.
- Card corners (16–24 dp) and inner padding are consistent across all screens, so
  the app reads as one product.
- Every list I opened has a designed empty state with an icon, a plain sentence
  and, in most cases, a button.
- Dangerous group and account actions name the group and say what is removed, and
  the Danger Zone is a red-outlined card that is easy to tell apart.
- The group header (`1 • Created by You • Trip`) and the member chips with
  `(Creator)` and `(Pending)` make roles clear at a glance.
- Amounts always use the currency symbol and two decimals, and negative balances
  are red with a minus sign in every list.
- The settle-up card tells the user that opening a payment app does not record the
  payment. The rule is right; only the wording needs work.
- Add expense guesses the category from the title and shows what it picked.
- Offline is stated in a banner, and the app keeps working locally.
- The first-run tour exists, can be skipped, and does not block the app.

## Not covered

- Approvals (approve/reject), because a second signed-in account is needed. The
  code was read, not the screen.
- Cloud pull, merge notices and network error states. I did not force a failure.
- Receipt capture and allocation screens past the camera permission wall.
- Biometric and PIN lock screens, notifications from the system tray, and the
  account-deletion dialog.
- Landscape and font-scale 1.5x/2.0x. Both need a separate pass.

## The 10 I would do first

1. **#29** Tick all members in `Split Among Members` by default; the current default silently creates a debt.
2. **#62** Stop generating invite links before the group exists; `groupId=new_group` is a broken invite.
3. **#66** Set dark status bar icons in light theme; the clock and battery are invisible today.
4. **#48 / #54** Give guests a real identity row and a real `Sign in` path, instead of a fake email and a dead end.
5. **#17** Take the red amount off the blue card; red on blue is unreadable and reads as an error.
6. **#42** Confirm before `Clear All` in Notifications, because it declines approvals silently.
7. **#37** Fix the clipped `Pay with Revolut` button in the settle-up dialog.
8. **#31 / #25** Keep the save button on screen and stop the FAB covering list text.
9. **#35** Put a back arrow on the receipt scanner and hide the torch until the camera is on.
10. **#65** Make the delete-group confirm red, and say that it cannot be undone.

## Fix status

Every finding is marked below with the commit that carries its fix.
`Fixed` means the code check passed (a unit test or the build, and where stated a check on the QA copy).
`Fixed, phone check pending` means the change is in and builds, but only a phone can confirm the layout or OS behaviour.

- Fixed: 13
- Fixed, phone check pending: 54
- Not fixable: 1
- Still open: 0

| # | Status | Commit | Check |
|---|--------|--------|-------|
| 1 | Fixed | `8c6d66d` | Seen in QA copy (shots 44-46) |
| 2 | Fixed | `8c6d66d` | Seen in QA copy (shots 44-46) |
| 3 | Fixed | `8c6d66d` | Code + build |
| 4 | Fixed | `8c6d66d` | Seen in QA copy (shots 44-46) |
| 5 | Fixed | `8c6d66d` | Seen in QA copy (shots 44-46) |
| 6 | Fixed | `8c6d66d` | Seen in QA copy (shots 44-46) |
| 7 | Fixed | `8c6d66d` | Seen in QA copy (shots 44-46) |
| 8 | Fixed | `fe7e52f` | Seen in QA copy (shots 48-49) |
| 9 | Not fixable | `fe7e52f` | Android draws and themes this system sheet; the app cannot. The app now shows its own theme-following card before asking (#8). |
| 10 | Fixed | `fe7e52f` | Seen in QA copy (shots 48-49) |
| 11 | Fixed | `fe7e52f` | Seen in QA copy (shots 48-49) |
| 12 | Fixed, phone check pending | `fe7e52f` | Layout/colour check on phone |
| 13 | Fixed, phone check pending | `fe7e52f` | Layout/colour check on phone |
| 14 | Fixed, phone check pending | `fe7e52f` | Layout/colour check on phone |
| 15 | Fixed, phone check pending | `152b7d4` | Cold start and restart on phone |
| 16 | Fixed, phone check pending | `152b7d4` | Cold start and restart on phone |
| 17 | Fixed, phone check pending | `34df03c` | Group card layout on phone |
| 18 | Fixed, phone check pending | `34df03c` | Group card layout on phone |
| 19 | Fixed, phone check pending | `34df03c` | Group card layout on phone |
| 20 | Fixed, phone check pending | `34df03c` | Group card layout on phone |
| 21 | Fixed | `339b746` | Unit test UiCopyTest |
| 22 | Fixed, phone check pending | `339b746` | Group detail layout on phone |
| 23 | Fixed, phone check pending | `339b746` | Group detail layout on phone |
| 24 | Fixed, phone check pending | `339b746` | Group detail layout on phone |
| 25 | Fixed, phone check pending | `339b746` | Group detail layout on phone |
| 26 | Fixed, phone check pending | `339b746` | Group detail layout on phone |
| 27 | Fixed, phone check pending | `152b7d4` | Activity row text on phone |
| 28 | Fixed, phone check pending | `339b746` | Group detail layout on phone |
| 29 | Fixed, phone check pending | `2bf8041` | Form layout and default ticks on phone |
| 30 | Fixed, phone check pending | `2bf8041` | Form layout and default ticks on phone |
| 31 | Fixed, phone check pending | `2bf8041` | Form layout and default ticks on phone |
| 32 | Fixed, phone check pending | `2bf8041` | Form layout and default ticks on phone |
| 33 | Fixed, phone check pending | `2bf8041` | Form layout and default ticks on phone |
| 34 | Fixed, phone check pending | `2bf8041` | Form layout and default ticks on phone |
| 35 | Fixed, phone check pending | `b7872ff` | Scanner top bar on phone |
| 36 | Fixed, phone check pending | `b7872ff` | Scanner top bar on phone |
| 37 | Fixed, phone check pending | `dc8da53` | Dialog fit at 2.0x font on phone |
| 38 | Fixed, phone check pending | `dc8da53` | Dialog fit at 2.0x font on phone |
| 39 | Fixed, phone check pending | `dc8da53` | Dialog fit at 2.0x font on phone |
| 40 | Fixed, phone check pending | `dc8da53` | Dialog fit at 2.0x font on phone |
| 41 | Fixed | `740e810` | Unit test UiCopyTest |
| 42 | Fixed | `740e810` | Unit test UiCopyTest |
| 43 | Fixed, phone check pending | `740e810` | Alert rows and header on phone |
| 44 | Fixed, phone check pending | `740e810` | Alert rows and header on phone |
| 45 | Fixed, phone check pending | `f8111d6` | Search layout on phone |
| 46 | Fixed, phone check pending | `f8111d6` | Search layout on phone |
| 47 | Fixed, phone check pending | `f8111d6` | Search layout on phone |
| 48 | Fixed, phone check pending | `fc744a7` | Guest card and rates on phone |
| 49 | Fixed, phone check pending | `fc744a7` | Guest card and rates on phone |
| 50 | Fixed, phone check pending | `fc744a7` | Guest card and rates on phone |
| 51 | Fixed, phone check pending | `fc744a7` | Guest card and rates on phone |
| 52 | Fixed, phone check pending | `fc744a7` | Guest card and rates on phone |
| 53 | Fixed, phone check pending | `fc744a7` | Guest card and rates on phone |
| 54 | Fixed, phone check pending | `391d92c` | Find Friends guest state on phone |
| 55 | Fixed, phone check pending | `391d92c` | Find Friends guest state on phone |
| 56 | Fixed, phone check pending | `391d92c` | Find Friends guest state on phone |
| 57 | Fixed, phone check pending | `fc744a7` | Security rows on phone |
| 58 | Fixed, phone check pending | `fc744a7` | Security rows on phone |
| 59 | Fixed, phone check pending | `fc744a7` | Data screen on phone |
| 60 | Fixed, phone check pending | `fc744a7` | Data screen on phone |
| 61 | Fixed, phone check pending | `fc744a7` | Data screen on phone |
| 62 | Fixed, phone check pending | `391d92c` | Create + invite flow on phone |
| 63 | Fixed, phone check pending | `391d92c` | Create + invite flow on phone |
| 64 | Fixed, phone check pending | `dc8da53` | Confirm dialogs on phone |
| 65 | Fixed, phone check pending | `dc8da53` | Confirm dialogs on phone |
| 66 | Fixed, phone check pending | `152b7d4` | Light-theme status bar on phone |
| 67 | Fixed, phone check pending | `fc744a7` | Settings row label on phone |
| 68 | Fixed, phone check pending | `339b746` | Expense history row on phone |

## How the fixes were checked

- `./gradlew assembleDebug` and `./gradlew assembleRelease` both succeed.
- `./gradlew testDebugUnitTest`: 243 tests, 0 failures. The new
  `UiCopyTest` covers the member count (#21), the alert sentence (#41), the
  Clear All warning (#42) and the split names (#68).
- A QA copy with `FLAG_SECURE` off was installed on the POCO for five
  screenshots (folder `docs/ui-review/fix-verify/`). The phone was needed by
  another task, so the copy was uninstalled, `FLAG_SECURE` was restored, and
  the remaining checks are left to the two-phone test.
- `FLAG_SECURE` is on in the real app.
