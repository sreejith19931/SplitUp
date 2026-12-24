// Firestore rules tests (gap #38).
//
// The suite runs against one rules file:
//   RULES_FILE=firestore.rules.phase1  -> phase 1 (group read still open)
//   RULES_FILE=firestore.rules         -> the final rules (member-only read)
// With no RULES_FILE it tests firestore.rules.
//
// An invited person reads only groups/{groupId}/invite/{token}; a join is a
// request the owner applies.
const fs = require("fs");
const path = require("path");
const assert = require("assert");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc, deleteDoc } = require("firebase/firestore");

const RULES_FILE = process.env.RULES_FILE || "firestore.rules";
const PHASE1 = /phase1/.test(RULES_FILE);

let env;

before(async () => {
  console.log(`Testing ${RULES_FILE} (${PHASE1 ? "phase 1" : "final"})`);
  env = await initializeTestEnvironment({
    projectId: "demo-splitup",
    firestore: {
      rules: fs.readFileSync(path.join(__dirname, "..", RULES_FILE), "utf8"),
    },
  });
});

after(async () => {
  await env.cleanup();
});

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "groups/g1"), {
      name: "Trip",
      members: ["Sreejith", "Pooja"],
      pendingMembers: [],
      memberUids: ["uid-owner"],
      memberEmails: ["owner@x.com", "friend@x.com"],
      createdBy: "Sreejith",
      ownerEmail: "owner@x.com",
      updatedAt: 1,
    });
    await setDoc(doc(db, "groups/g1/invite/tok1"), {
      groupId: "g1",
      groupName: "Trip",
      ownerName: "Sreejith",
      memberCount: 2,
      createdAt: 1,
      expiresAt: 2,
      used: false,
    });
    // A token that has not expired yet, and one that was already used.
    await setDoc(doc(db, "groups/g1/invite/tok-fresh"), {
      groupId: "g1",
      groupName: "Trip",
      ownerName: "Sreejith",
      memberCount: 2,
      createdAt: 1,
      expiresAt: 4102444800000,
      used: false,
    });
    await setDoc(doc(db, "groups/g1/invite/tok-used"), {
      groupId: "g1",
      groupName: "Trip",
      ownerName: "Sreejith",
      memberCount: 2,
      createdAt: 1,
      expiresAt: 4102444800000,
      used: true,
    });
    // A second group with no owner yet, for the legacy tombstone rule.
    await setDoc(doc(db, "groups/g-legacy"), {
      name: "Old trip",
      members: ["Sreejith"],
      memberUids: ["uid-owner"],
      memberEmails: ["owner@x.com"],
      createdBy: "Sreejith",
      updatedAt: 1,
    });
    await setDoc(doc(db, "groups/g1/join_requests/req1"), {
      groupId: "g1",
      uid: "uid-friend",
      email: "friend@x.com",
      name: "Pooja",
      requestedAt: 1,
    });
    await setDoc(doc(db, "approval_requests/r1"), {
      status: "PENDING",
      ownerEmail: "owner@x.com",
      requestedByEmail: "friend@x.com",
    });
    await setDoc(doc(db, "users/uid-owner"), { email: "owner@x.com" });
    await setDoc(doc(db, "users/uid-friend"), { email: "friend@x.com" });
    await setDoc(doc(db, "user_lookup/owner@x.com"), {
      uid: "uid-owner",
      email: "owner@x.com",
      name: "Sreejith",
    });
  });
});

function asOwner() {
  return env.authenticatedContext("uid-owner", { email: "owner@x.com", email_verified: true }).firestore();
}
function asFriend() {
  return env.authenticatedContext("uid-friend", { email: "friend@x.com", email_verified: true }).firestore();
}
function asStranger() {
  return env.authenticatedContext("uid-stranger", { email: "stranger@x.com", email_verified: true }).firestore();
}
// Claims a member's email address but has never verified it.
function asUnverifiedFriendEmail() {
  return env.authenticatedContext("uid-unverified", {
    email: "friend@x.com",
    email_verified: false,
  }).firestore();
}

// ---------- Group document: members only ----------

it("a member can read the group", async () => {
  await assertSucceeds(getDoc(doc(asOwner(), "groups/g1")));
});

// Phase 1 keeps group read open on purpose: the old app needs it to open an
// invite. The final rules close it.
if (PHASE1) {
  it("a signed-in non-member can still read a group (phase 1)", async () => {
    await assertSucceeds(getDoc(doc(asStranger(), "groups/g1")));
  });
} else {
  it("a signed-in non-member cannot read a group by id", async () => {
    await assertFails(getDoc(doc(asStranger(), "groups/g1")));
  });
}

it("a non-member cannot write a group", async () => {
  await assertFails(updateDoc(doc(asStranger(), "groups/g1"), { name: "Hijacked" }));
});

it("a member can update the group", async () => {
  await assertSucceeds(updateDoc(doc(asOwner(), "groups/g1"), { name: "Trip 2026" }));
});

// ---------- Owner-only fields on the group document ----------

it("a non-owner member cannot change the owner", async () => {
  await assertFails(updateDoc(doc(asFriend(), "groups/g1"), { ownerEmail: "friend@x.com" }));
});

it("a non-owner member cannot change who needs approval", async () => {
  await assertFails(updateDoc(doc(asFriend(), "groups/g1"), { requireApproval: false }));
  await assertFails(updateDoc(doc(asFriend(), "groups/g1"), { approvalMode: "NONE" }));
});

it("a non-owner member cannot add or remove another member", async () => {
  // Member uids: another account may not be added or dropped.
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), {
      memberUids: ["uid-owner", "uid-friend", "uid-other"],
    })
  );
  // A shorter member row list is refused too.
  await assertFails(updateDoc(doc(asFriend(), "groups/g1"), { members: ["Sreejith"] }));
});

it("a non-owner member may add their own uid", async () => {
  await assertSucceeds(
    updateDoc(doc(asFriend(), "groups/g1"), { memberUids: ["uid-owner", "uid-friend"] })
  );
});

it("the owner may change any owner field", async () => {
  await assertSucceeds(updateDoc(doc(asOwner(), "groups/g1"), { requireApproval: false }));
});

// ---------- R53: non-owners cannot change shared internals ----------

it("a non-owner member cannot change shared expenses on the group doc", async () => {
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), { expenses: [{ id: "e1", amount: 1 }] })
  );
});

it("a non-owner member cannot rename or reorder the member list", async () => {
  await assertFails(updateDoc(doc(asFriend(), "groups/g1"), { members: ["Pooja", "Sreejith"] }));
  await assertFails(updateDoc(doc(asFriend(), "groups/g1"), { name: "Hijacked" }));
});

it("a non-owner member cannot change accounts, invites or tombstones", async () => {
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), { memberAccounts: [] })
  );
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), { pendingMembers: ["new@x.com"] })
  );
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), { removedMemberKeys: ["owner@x.com"] })
  );
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), { deletedExpenseIds: ["e1"] })
  );
});

it("a non-owner member cannot remove another member's email", async () => {
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1"), { memberEmails: ["friend@x.com"] })
  );
});

it("only the owner can delete a shared group", async () => {
  await assertFails(deleteDoc(doc(asFriend(), "groups/g1")));
  await assertSucceeds(deleteDoc(doc(asOwner(), "groups/g1")));
});

// ---------- R54: profiles and lookup are not enumerable ----------

it("a user cannot read another user's profile", async () => {
  await assertFails(getDoc(doc(asFriend(), "users/uid-owner")));
  await assertSucceeds(getDoc(doc(asFriend(), "users/uid-friend")));
});

it("a signed-in user cannot list every user lookup document", async () => {
  const { getDocs, collection } = require("firebase/firestore");
  await assertFails(getDocs(collection(asStranger(), "user_lookup")));
});

it("a signed-in user can read one lookup document by exact email", async () => {
  await assertSucceeds(getDoc(doc(asStranger(), "user_lookup/owner@x.com")));
});

// ---------- Group expenses: the owner alone edits and deletes ----------

it("a member can add a group expense", async () => {
  await assertSucceeds(
    setDoc(doc(asFriend(), "groups/g1/expenses/e1"), { title: "Dinner", amount: 20 })
  );
});

it("a non-owner member cannot edit or delete a group expense", async () => {
  // The row really exists, so a refusal is a rule refusal, not a missing row.
  await assertSucceeds(
    setDoc(doc(asOwner(), "groups/g1/expenses/e1"), { title: "Dinner", amount: 20, paidBy: "Pooja" })
  );
  await assertFails(updateDoc(doc(asFriend(), "groups/g1/expenses/e1"), { amount: 1 }));
  await assertFails(deleteDoc(doc(asFriend(), "groups/g1/expenses/e1")));
});

it("the owner can edit and delete a group expense", async () => {
  await assertSucceeds(
    setDoc(doc(asOwner(), "groups/g1/expenses/e1"), { title: "Dinner", amount: 20 })
  );
  await assertSucceeds(updateDoc(doc(asOwner(), "groups/g1/expenses/e1"), { amount: 25 }));
  await assertSucceeds(deleteDoc(doc(asOwner(), "groups/g1/expenses/e1")));
});

it("a stranger cannot touch a group expense", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/expenses/e2"), { title: "Fake", amount: 1 })
  );
});

// ---------- Invite preview ----------

it("a stranger can read an invite preview", async () => {
  await assertSucceeds(getDoc(doc(asStranger(), "groups/g1/invite/tok1")));
});

it("a stranger cannot create an invite document", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/invite/tok2"), {
      groupId: "g1",
      groupName: "Trip",
      ownerName: "Sreejith",
      memberCount: 2,
      createdAt: 1,
      expiresAt: 2,
      used: false,
    })
  );
});

it("a stranger cannot overwrite an invite document", async () => {
  await assertFails(updateDoc(doc(asStranger(), "groups/g1/invite/tok1"), { used: true }));
});

it("a member can create an invite document", async () => {
  await assertSucceeds(
    setDoc(doc(asOwner(), "groups/g1/invite/tok3"), {
      groupId: "g1",
      groupName: "Trip",
      ownerName: "Sreejith",
      memberCount: 2,
      createdAt: 1,
      expiresAt: 2,
      used: false,
    })
  );
});

// Phase 1 proof: the invite a member writes can be read by a stranger, which is
// what makes a shared link work before the final rules are deployed.
if (PHASE1) {
  it("a member can create an invite document that a stranger can read (phase 1)", async () => {
    await assertSucceeds(
      setDoc(doc(asOwner(), "groups/g1/invite/tok4"), {
        groupId: "g1",
        groupName: "Trip",
        ownerName: "Sreejith",
        memberCount: 2,
        createdAt: 1,
        expiresAt: 2,
        used: false,
      })
    );
    await assertSucceeds(getDoc(doc(asStranger(), "groups/g1/invite/tok4")));
  });
}

// ---------- Join requests ----------

it("a stranger cannot read join requests", async () => {
  await assertFails(getDoc(doc(asStranger(), "groups/g1/join_requests/req1")));
});

it("the owner can read join requests", async () => {
  await assertSucceeds(getDoc(doc(asOwner(), "groups/g1/join_requests/req1")));
});

it("a signed-in user can create their own join request with a live token", async () => {
  await assertSucceeds(
    setDoc(doc(asStranger(), "groups/g1/join_requests/uid-stranger"), {
      groupId: "g1",
      uid: "uid-stranger",
      email: "stranger@x.com",
      name: "Stranger",
      requestedAt: 2,
      token: "tok-fresh",
    })
  );
});

it("a join request without a token is refused", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/join_requests/uid-stranger"), {
      groupId: "g1",
      uid: "uid-stranger",
      email: "stranger@x.com",
      name: "Stranger",
      requestedAt: 2,
    })
  );
});

it("a join request with a used or expired token is refused", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/join_requests/uid-stranger"), {
      groupId: "g1",
      uid: "uid-stranger",
      email: "stranger@x.com",
      name: "Stranger",
      requestedAt: 2,
      token: "tok-used",
    })
  );
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/join_requests/uid-stranger"), {
      groupId: "g1",
      uid: "uid-stranger",
      email: "stranger@x.com",
      name: "Stranger",
      requestedAt: 2,
      token: "tok-expired-nothing-here",
    })
  );
});

it("a user cannot create a join request for another uid", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/join_requests/uid-other"), {
      groupId: "g1",
      uid: "uid-other",
      email: "stranger@x.com",
      name: "Stranger",
      requestedAt: 2,
      token: "tok-fresh",
    })
  );
});

it("a user cannot update a join request", async () => {
  await assertFails(updateDoc(doc(asOwner(), "groups/g1/join_requests/req1"), { name: "Changed" }));
});

// ---------- Unchanged rules ----------

it("a user cannot write another user's private data", async () => {
  await assertFails(setDoc(doc(asFriend(), "users/uid-owner/expenses/e1"), { amount: 1 }));
});

it("only the addressed owner may approve a request", async () => {
  await assertFails(updateDoc(doc(asFriend(), "approval_requests/r1"), { status: "APPROVED" }));
  await assertSucceeds(updateDoc(doc(asOwner(), "approval_requests/r1"), { status: "APPROVED" }));
});

it("a tombstone without deletedBy is refused", async () => {
  await assertFails(setDoc(doc(asOwner(), "deleted_groups/g1"), { deletedAt: 1 }));
  await assertSucceeds(
    setDoc(doc(asOwner(), "deleted_groups/g1"), { deletedAt: 1, deletedBy: "uid-owner" })
  );
});

it("a non-owner member cannot tombstone a group", async () => {
  await assertFails(
    setDoc(doc(asFriend(), "deleted_groups/g1"), { deletedAt: 1, deletedBy: "uid-friend" })
  );
});

it("a legacy group without an owner can still be tombstoned by a member", async () => {
  await assertSucceeds(
    setDoc(doc(asOwner(), "deleted_groups/g-legacy"), { deletedAt: 1, deletedBy: "uid-owner" })
  );
});

// ---------- Approval requests need a group the sender belongs to ----------

it("a member can create an approval request for their own group", async () => {
  await assertSucceeds(
    setDoc(doc(asFriend(), "approval_requests/r2"), {
      status: "PENDING",
      groupId: "g1",
      ownerEmail: "owner@x.com",
      requestedByEmail: "friend@x.com",
    })
  );
});

it("a non-member cannot create an approval request for a group", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "approval_requests/r3"), {
      status: "PENDING",
      groupId: "g1",
      ownerEmail: "owner@x.com",
      requestedByEmail: "stranger@x.com",
    })
  );
});

// ---------- In-app notification inbox (H2.1) ----------

function notification(overrides = {}) {
  return {
    title: "Approval Needed",
    body: "Pooja requested to edit an expense",
    senderUid: "uid-friend",
    senderName: "Pooja",
    groupId: "g1",
    groupName: "Trip",
    timestamp: 1,
    ...overrides,
  };
}

it("a group member can create an incoming notification for a group peer", async () => {
  await assertSucceeds(
    setDoc(doc(asFriend(), "users/uid-owner/incoming_notifications/n1"), notification())
  );
});

it("a user cannot create an incoming notification stamped with someone else's uid", async () => {
  await assertFails(
    setDoc(
      doc(asFriend(), "users/uid-owner/incoming_notifications/n2"),
      notification({ senderUid: "uid-owner" })
    )
  );
});

it("a non-member cannot create an incoming notification for a group", async () => {
  await assertFails(
    setDoc(
      doc(asStranger(), "users/uid-owner/incoming_notifications/n3"),
      notification({ senderUid: "uid-stranger" })
    )
  );
});

it("a notification without a groupId is refused", async () => {
  await assertFails(
    setDoc(
      doc(asFriend(), "users/uid-owner/incoming_notifications/n4"),
      notification({ groupId: "" })
    )
  );
});

it("a sender cannot update or delete a notification in another inbox", async () => {
  await assertSucceeds(
    setDoc(doc(asFriend(), "users/uid-owner/incoming_notifications/n5"), notification())
  );
  await assertFails(
    updateDoc(doc(asFriend(), "users/uid-owner/incoming_notifications/n5"), { title: "Changed" })
  );
  await assertFails(deleteDoc(doc(asFriend(), "users/uid-owner/incoming_notifications/n5")));
});

it("the owner can read and delete their own incoming notifications", async () => {
  await assertSucceeds(
    setDoc(doc(asFriend(), "users/uid-owner/incoming_notifications/n6"), notification())
  );
  await assertSucceeds(getDoc(doc(asOwner(), "users/uid-owner/incoming_notifications/n6")));
  await assertSucceeds(deleteDoc(doc(asOwner(), "users/uid-owner/incoming_notifications/n6")));
});

// ---------- Shared activity log (H2.3) ----------

function activityLog(overrides = {}) {
  return {
    id: "log1",
    groupId: "g1",
    timestamp: 1,
    actorName: "Pooja",
    actionType: "EXPENSE_ADD",
    description: "added an expense",
    referenceId: "",
    payloadJson: "",
    isUndone: false,
    ...overrides,
  };
}

it("a group member can write an activity log entry", async () => {
  await assertSucceeds(
    setDoc(doc(asFriend(), "groups/g1/activityLogs/log1"), activityLog())
  );
});

it("a stranger cannot write an activity log entry", async () => {
  await assertFails(
    setDoc(doc(asStranger(), "groups/g1/activityLogs/log1"), activityLog())
  );
});

it("a non-owner member cannot delete an activity log entry", async () => {
  await assertSucceeds(
    setDoc(doc(asOwner(), "groups/g1/activityLogs/log1"), activityLog())
  );
  await assertFails(deleteDoc(doc(asFriend(), "groups/g1/activityLogs/log1")));
});

it("the owner can delete activity log entries when deleting the group", async () => {
  await assertSucceeds(
    setDoc(doc(asOwner(), "groups/g1/activityLogs/log2"), activityLog({ id: "log2" }))
  );
  await assertSucceeds(deleteDoc(doc(asOwner(), "groups/g1/activityLogs/log2")));
});

// ---------- M6: unverified email addresses carry no membership ----------

it("an unverified email matching a member address cannot read the group", async () => {
  await assertFails(getDoc(doc(asUnverifiedFriendEmail(), "groups/g1")));
});

it("an unverified email matching a member address cannot write the group", async () => {
  await assertFails(
    updateDoc(doc(asUnverifiedFriendEmail(), "groups/g1"), { memberEmails: ["friend@x.com"] })
  );
});

it("an unverified email cannot create an approval request as a member", async () => {
  await assertFails(
    setDoc(doc(asUnverifiedFriendEmail(), "approval_requests/r-unverified"), {
      status: "PENDING",
      groupId: "g1",
      ownerEmail: "owner@x.com",
      requestedByEmail: "friend@x.com",
    })
  );
});

it("an unverified email cannot write its user lookup document", async () => {
  await assertFails(
    setDoc(doc(asUnverifiedFriendEmail(), "user_lookup/friend@x.com"), {
      uid: "uid-unverified",
      email: "friend@x.com",
      name: "Impostor",
    })
  );
});

it("an unverified email cannot write an activity log entry", async () => {
  await assertFails(
    setDoc(doc(asUnverifiedFriendEmail(), "groups/g1/activityLogs/log-u"), activityLog())
  );
});

// ---------- M7: legacy ownerless groups can be claimed once ----------

async function seedLegacyClaimGroup(id) {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, `groups/${id}`), {
      name: "Legacy trip",
      members: ["Sreejith", "Pooja"],
      memberUids: ["uid-owner", "uid-friend"],
      memberEmails: ["owner@x.com", "friend@x.com"],
      createdBy: "Sreejith",
      updatedAt: 1,
    });
  });
}

it("M7: a member can claim a legacy group without an owner once", async () => {
  await seedLegacyClaimGroup("g-claim");
  await assertSucceeds(
    updateDoc(doc(asOwner(), "groups/g-claim"), { ownerEmail: "owner@x.com", updatedAt: 2 })
  );
  // Write-once: once owned, another member can no longer re-claim it.
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g-claim"), { ownerEmail: "friend@x.com", updatedAt: 3 })
  );
});

it("M7: a stranger cannot claim a legacy group", async () => {
  await seedLegacyClaimGroup("g-claim2");
  await assertFails(
    updateDoc(doc(asStranger(), "groups/g-claim2"), { ownerEmail: "stranger@x.com" })
  );
});

it("M7: a claim must stamp the caller's own verified email and nothing else", async () => {
  await seedLegacyClaimGroup("g-claim3");
  await assertFails(
    updateDoc(doc(asOwner(), "groups/g-claim3"), { ownerEmail: "friend@x.com" })
  );
  await assertFails(
    updateDoc(doc(asOwner(), "groups/g-claim3"), { ownerEmail: "owner@x.com", name: "Hijacked" })
  );
  await assertFails(
    updateDoc(doc(asUnverifiedFriendEmail(), "groups/g-claim3"), { ownerEmail: "friend@x.com" })
  );
});

// ---------- M8: activity log entries are immutable ----------

it("M8: an activity log entry cannot be rewritten after it is written", async () => {
  await assertSucceeds(setDoc(doc(asFriend(), "groups/g1/activityLogs/log1"), activityLog()));
  await assertFails(
    updateDoc(doc(asFriend(), "groups/g1/activityLogs/log1"), { description: "edited" })
  );
  await assertFails(
    updateDoc(doc(asOwner(), "groups/g1/activityLogs/log1"), { description: "edited" })
  );
});
