# Firestore & Storage rules tests (gap #38)

These tests run the real `firestore.rules` and `storage.rules` against the
Firestore and Storage emulators. They run in the `rules.yml` CI workflow and
can be run locally.

## Run

```bash
cd firestore-tests
npm install
npm test
```

The test command starts both emulators, runs `rules.test.js` and
`storage.test.js`, and stops them. `firebase.json` in the project root already
points the emulator at `firestore.rules` and `storage.rules`. To test the
historic phase-1 Firestore rules:

```bash
RULES_FILE=firestore.rules.phase1 npm test
```

## What is covered

There are 57 cases in `rules.test.js`, including:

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
- Unverified email addresses cannot write group data (M6).
- A legacy ownerless group can be claimed once by a verified member, and only
  with that member's own email and no other field changed (M7).
- Activity log entries are immutable after creation; only the owner can delete
  them (M8).

`storage.test.js` adds 8 cases for group receipt images: member uploads,
stranger/non-image/oversized refusals, replace/delete limited to the uploader
or the group owner (via the `uploadedBy` custom metadata and `isGroupOwner`),
and unverified-email denials.

When you deploy a rules change, run these first. A rules regression has taken
the app down twice.
