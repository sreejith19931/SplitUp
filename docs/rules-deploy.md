# Deploy the group read rules in two steps

The new app writes two collections that today's rules refuse: the invite preview
and join requests. Until step 1 is deployed, nobody can share an invite link.
Until the new build is on every tester's phone, step 2 must wait.

## Step 1 — deploy phase 1 now

```
firebase deploy --only firestore:rules --config firebase.phase1.json
```

`firestore.rules.phase1` is today's rules plus the invite preview and the join
request rules. Group read stays open, so the old app keeps working. This deploy
can break nobody.

Check after step 1:

- New build: open a group, then **Share invite link**. A share sheet opens with a
  link that has a `token=` part.
- Old build: open a group and one expense. Nothing changed.

## Step 2 — ship the new build to every tester

Give the build to every tester, or wait until the store rollout is at 100%.
This build reads the invite preview and no longer needs open group read.

## Step 3 — deploy the final rules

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

```
cd firestore-tests
bun install
RULES_FILE=firestore.rules.phase1 bun x firebase emulators:exec --only firestore --project demo-splitup "bun x mocha rules.test.js --timeout 30000"
bun x firebase emulators:exec --only firestore --project demo-splitup "bun x mocha rules.test.js --timeout 30000"
```

The first run checks phase 1 (17 cases), the second checks the final file
(16 cases).
