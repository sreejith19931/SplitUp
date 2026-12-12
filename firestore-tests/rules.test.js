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
const { doc, getDoc, setDoc, updateDoc } = require("firebase/firestore");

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
  });
});

function asOwner() {
  return env.authenticatedContext("uid-owner", { email: "owner@x.com" }).firestore();
}
function asFriend() {
  return env.authenticatedContext("uid-friend", { email: "friend@x.com" }).firestore();
}
function asStranger() {
  return env.authenticatedContext("uid-stranger", { email: "stranger@x.com" }).firestore();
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

it("a signed-in user can create their own join request", async () => {
  await assertSucceeds(
    setDoc(doc(asStranger(), "groups/g1/join_requests/uid-stranger"), {
      groupId: "g1",
      uid: "uid-stranger",
      email: "stranger@x.com",
      name: "Stranger",
      requestedAt: 2,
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
