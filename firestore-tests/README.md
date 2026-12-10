# Firestore rules tests (gap #38)

These tests run the real `firestore.rules` against the Firestore emulator.
They were added during the gap work but have not been run on this machine yet
(needs Node.js and the Firebase emulator).

## Run

```bash
cd firestore-tests
npm install
npm test
```

The test command starts the emulator, runs `rules.test.js`, and stops it.
`firebase.json` in the project root already points the emulator at
`firestore.rules`.

## What is covered

| Test | Expectation |
|---|---|
| A signed-in non-member can read a group by id | allowed (invite links are capability tokens) |
| A non-member cannot write a group | denied |
| A member can update the group | allowed |
| A member can remove only their own row | allowed |
| A non-owner cannot approve a request | denied |
| Only the addressed owner can change a request status | allowed for owner, denied for the requester |
| A tombstone needs `deletedBy == uid()` | denied without it |
| A user cannot write another user's profile or data | denied |

When you deploy a rules change, run these first. A rules regression has taken
the app down twice.
