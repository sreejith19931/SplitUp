# Phase 3 UI fixes: layout notes

Each item says what changed, what a tester should see, and what could not be
checked here (no phone install in this phase, and the app sets `FLAG_SECURE`,
so no screenshot can be taken).

## 1. Dates and numbers follow the device language

Changed: `LocaleFormats` (new) formats a date and an amount. A German phone
shows `13. Dez. 2026` and `1.234,56`; an English phone shows `Dec 13, 2026` and
`1,234.56`. The database keeps one fixed date form, and the screen converts it.
Used on the expense rows, the dashboard totals, the spending chart and the
rate-date lines.

Check at 1.5x text: the row date and the amount stay on their own lines, and
the amount does not wrap in the middle of a group of digits.

## 2. Animated amount

Changed: the animation runs on a Long of cents, from the value already on
screen. The first draw shows the amount at once; a later change moves from the
old value to the new one.

Check: open the dashboard with a large balance (over 100,000). The digits do not
change after the animation ends, and the first frame is not zero.

## 3. Receipt and QR dialogs

Changed: the receipt image takes at most half the screen height, the QR code
45% of the screen width.

Check on a small phone (360x640) at 1.5x text: the dialog buttons stay on
screen in both dialogs.

## 4. Date field

Changed: `DatePickerFieldToModal` is a real `OutlinedButton` with a label above
it. TalkBack now announces "Date, button" and the date.

Check: with TalkBack on, focus the field and confirm it says it is a button and
reads the selected date.

## 5. Receipt breakdown line

Changed: "Assigned to" is 12 sp and wraps to two lines.

Check at 1.5x text: a long member list wraps instead of being cut.

## 6. Light-mode error container

Changed: `errorContainer` is `#FEE2E2` with `#991B1B` text, so an error card no
longer looks like a normal card.

Check in Light mode on Settings (delete account) and the data screen: the error
card is visibly red, and its text has enough contrast.

## 7. Screens not in the first review

`BudgetScreen`, `SubscriptionsScreen`, `AboutScreen`, `OnboardingSetupScreen`
were not touched by this phase. Note only: they still need a 1.5x and 2.0x pass
on a phone.

## 8. Landscape and tablet

Note only: the adaptive nav was not changed. The forms and dialogs still need a
landscape check on a phone; nothing in this phase changes their height rules
except the two dialogs above.

## 9. Notification channels

Changed: `NotificationHelper.createAllNotificationChannels(context)` is the one
creator. The names come from string resources, with German translations.
`CloudSyncWorker`, `RecurringExpenseWorker`, `PaymentNotificationListenerService`,
`CloudSyncApprovals` and `SplitUpMessagingService` all call it.

Check: Settings > Apps > SplitUp > Notifications shows the channel names in the
phone language, and no second channel with the same purpose.

## 10. Notification titles

Changed: emoji removed from every title and body ("High Income Recorded",
"Settlement Approved!", "Group Member Left").

Check: a settlement and a group join show plain text titles.

## 11. WhatsApp invite button

Changed: the button says "Send via WhatsApp" only when WhatsApp is installed;
otherwise it says "Share the invite link", which is what it does.

Check on a phone without WhatsApp: the button opens the share sheet and says so.

## 12. Group not found

Changed: the empty state carries a "Back to groups" button.

Check: open a deleted group from a notification; the button returns to the list.

## 13. Profile QR

Changed: the email is masked (`s•••••••@example.com`) with a "Show email" /
"Hide email" button.

Check: the masked form shows on open, the button reveals and hides it.

## 14. Spending chart TalkBack

Changed: the chart description names every slice with its amount, not only the
total.

Check: with TalkBack on, focus the chart and confirm each category is read.
