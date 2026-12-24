# Deploy the group read rules

> **Status (24 December 2026):** the repo rules were updated for 1.7.6
> (verified-email checks, member-only receipt/activity writes, storage type and
> size limits) and covered by `firestore-tests/rules.test.js` and
> `firestore-tests/storage.test.js`. They still need a manual
> `firebase deploy --only firestore:rules,storage` after every tester is on a
> build that reads the invite preview. Nothing is deployed by CI.

Current state: `firestore.rules` already closes group read to members only,
keeps invite previews and join requests, and has been tested with the rules
test suite (33 cases in `firestore-tests/rules.test.js`). `firestore.rules.phase1`
is kept only for the historic two-step rollout (old clients that still read the
whole group document). New deployments should deploy `firestore.rules` after
confirming every tester is on a build that reads the invite preview.

## If old testers are still on a pre-preview build

### Step 1 — deploy phase 1

```
firebase deploy --only firestore:rules --config firebase.phase1.json
```

`firestore.rules.phase1` is the older rules set plus the invite preview and
join-request rules. Group read stays open so old builds keep working.

Check after step 1:

- New build: open a group, then **Share invite link**. A share sheet opens with
  a link that has a `token=` part.
- Old build: open a group and one expense. Nothing changed.

### Step 2 — ship the new build to every tester

Give the build to every tester, or wait until the store rollout is at 100%.
This build reads the invite preview and no longer needs open group read.

### Step 3 — deploy the final rules

```
firebase deploy --only firestore:rules
```

`firestore.rules` closes group read to members only and keeps the invite and
join request rules.

Check after step 3:

- A member opens a group and its expenses.
- An invite link still opens the preview and **Ask to join** still works.
- A phone with the old build can no longer open a group it is not a member of.

## Why the order matters

Old builds read the whole `groups/{id}` document to open an invite. The final
rules refuse that read for a non-member. Deploy the final rules while old builds
are still out, and every invite link fails on those phones.

## Test the rules before you deploy

```bash
cd firestore-tests
npm install
RULES_FILE=firestore.rules.phase1 npm test
npm test
```

The first run checks phase 1 (17 cases), the second checks the final file
(33 cases). `firestore-tests/README.md` lists what is covered. A rules
regression has taken the app down twice; always run these before deploying.

Note: the repository has no CI check that the deployed rules equal
`firestore.rules`. Verify the deploy manually in the Firebase console or with
`firebase firestore:rules` output.
