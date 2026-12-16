# Firestore rules tests (gap #38)

These tests run the real `firestore.rules` against the Firestore emulator.
They run in the `rules.yml` CI workflow and can be run locally.

## Run

```bash
cd firestore-tests
npm install
npm test
```

The test command starts the emulator, runs `rules.test.js`, and stops it.
`firebase.json` in the project root already points the emulator at
`firestore.rules`. To test the historic phase-1 rules:

```bash
RULES_FILE=firestore.rules.phase1 npm test
```

## What is covered

There are 33 cases in `rules.test.js`, including:

- A signed-in non-member cannot read a group document; only the invite preview
  is readable (capability token, no emails/amounts).
- A non-member cannot write a group; owner-only fields stay with the owner.
- A member can update their own row; a member cannot change another member's
  email/uid.
- Owner-only expense subcollection writes and approvals; members read/add.
- Approval requests require the sender's email and group membership; only the
  addressed owner can approve; the sender can withdraw.
- Invite tokens must be unused, unexpired and match the group.
- Group tombstones require `deletedBy == uid()` and only that user can remove.
- A user cannot write another user's profile or data; `user_lookup` is
  readable by signed-in users (known privacy item, see
  `docs/ANALYSIS-2026-12-16.md`).

When you deploy a rules change, run these first. A rules regression has taken
the app down twice.
