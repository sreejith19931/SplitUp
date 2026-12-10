// Firestore rules tests (gap #38).
// Run with: npm test  (starts the emulator from the project-root firebase.json)
const fs = require("fs");
const path = require("path");
const assert = require("assert");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc } = require("firebase/firestore");

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-splitup",
    firestore: {
      rules: fs.readFileSync(path.join(__dirname, "..", "firestore.rules"), "utf8"),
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

it("a signed-in non-member can read a group by id (invite capability)", async () => {
  await assertSucceeds(getDoc(doc(asStranger(), "groups/g1")));
});

it("a non-member cannot write a group", async () => {
  await assertFails(updateDoc(doc(asStranger(), "groups/g1"), { name: "Hijacked" }));
});

it("a member can update the group", async () => {
  await assertSucceeds(updateDoc(doc(asOwner(), "groups/g1"), { name: "Trip 2026" }));
});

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
