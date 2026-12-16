# SplitUp architecture notes

Short notes on the parts that are easy to break. Gap #47.

## Layers

- `ui/screens` — Compose screens. No cloud calls; they call `FinanceViewModel`.
- `viewmodel/FinanceViewModel.kt` — state, local writes, cloud pushes.
  Approval and settlement logic is in `FinanceViewModelApprovals.kt`.
- `data/` — Firestore (`CloudSyncManager`, `CloudSyncApprovals`), Room
  (`data/db`), CSV/PDF, receipts, currency, lock helpers.
- `domain/` — pure math (`CalculateGroupSettlementsUseCase`, aggregators).

## Local data

- Room `AppDatabase`, version 29. Schemas are exported to `app/schemas`; keep
  them in git and bump the version with a migration for every column change.
- A row has `updatedAt` and `isDirty`. Dirty rows are pushed, then marked clean.

## Group ownership (gaps #12/#13)

- `Group.ownerEmail` decides who owns a group. Older groups have no value.
- `GroupOwnership.isOwner` is the only owner check. It uses the email, then the
  uid, then the exact email stored in `createdBy`, then a display name **only
  when that name is unique in the group**. Never add a bare name check.
- Owners may delete, approve and remove members. Everyone else may leave.

## Sync rules

- One group document holds the merged expense list plus `deletedExpenseIds`.
- Per-expense last-writer-wins on `updatedAt`; deleted ids never come back.
- Writes to `deleted_groups` are tombstones. Only the deleter may remove one.
  Tombstones older than 90 days are pruned by the app.
- A group that still exists in the cloud clears a stale local tombstone. Do not
  write a local tombstone for a group the user is only leaving.

## Lock

- PIN: `PinSecurity` (PBKDF2 + salt, weak-PIN check, backoff table).
- Attempts and lockout are in `EncryptedPrefs` (`security_pin_attempts`,
  `security_pin_lockout_until`).
- No built-in PIN. No PIN stored means only biometrics unlock, and the lock
  screen offers "Forgot PIN? Reset app data".

## Tests

- `./gradlew testDebugUnitTest` — unit tests, run in CI. Cloud sync, restore,
  ownership, approvals and Play policy notes need the latest fixes tracked in
  `docs/ANALYSIS-2026-12-16.md`.
- Firestore rules tests: see `firestore-tests/README.md`.
- Instrumented tests live in `app/src/androidTest` and are not in CI yet.
