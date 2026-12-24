// Storage rules tests (M9 + M6).
//
// Runs the real storage.rules (and firestore.rules, because storage.rules uses
// cross-service firestore.get for group membership/ownership) against the
// Firebase emulators. Started by `npm test` together with rules.test.js.
const fs = require("fs");
const path = require("path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, setDoc } = require("firebase/firestore");
const { ref, uploadBytes, deleteObject, getBytes } = require("firebase/storage");

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-splitup",
    firestore: {
      rules: fs.readFileSync(path.join(__dirname, "..", "firestore.rules"), "utf8"),
    },
    storage: {
      rules: fs.readFileSync(path.join(__dirname, "..", "storage.rules"), "utf8"),
    },
  });
});

after(async () => {
  await env.cleanup();
});

beforeEach(async () => {
  await env.clearStorage();
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "groups/g1"), {
      name: "Trip",
      members: ["Sreejith", "Pooja", "Ravi"],
      memberUids: ["uid-owner", "uid-friend", "uid-other"],
      memberEmails: ["owner@x.com", "friend@x.com", "other@x.com"],
      createdBy: "Sreejith",
      ownerEmail: "owner@x.com",
      updatedAt: 1,
    });
  });
});

function contextFor(uid, email, verified = true) {
  return env.authenticatedContext(uid, { email, email_verified: verified }).storage();
}
const asOwner = () => contextFor("uid-owner", "owner@x.com");
const asFriend = () => contextFor("uid-friend", "friend@x.com");
const asOther = () => contextFor("uid-other", "other@x.com");
const asStranger = () => contextFor("uid-stranger", "stranger@x.com");
const asUnverifiedFriend = () => contextFor("uid-unverified", "friend@x.com", false);

const JPEG = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10]);
const RECEIPT = "group_receipts/g1/e1.jpg";

function imageMeta(uploaderUid) {
  return {
    contentType: "image/jpeg",
    customMetadata: uploaderUid ? { uploadedBy: uploaderUid } : {},
  };
}

it("M9: a group member can upload an image receipt", async () => {
  await assertSucceeds(
    uploadBytes(ref(asFriend(), RECEIPT), JPEG, imageMeta("uid-friend"))
  );
  await assertSucceeds(getBytes(ref(asOwner(), RECEIPT)));
});

it("M9: a stranger cannot upload to a group's receipts", async () => {
  await assertFails(
    uploadBytes(ref(asStranger(), RECEIPT), JPEG, imageMeta("uid-stranger"))
  );
});

it("M9: a non-image upload is refused", async () => {
  await assertFails(
    uploadBytes(ref(asFriend(), RECEIPT), new Uint8Array([1, 2, 3]), {
      contentType: "application/pdf",
    })
  );
});

it("M9: an oversized image upload is refused", async () => {
  const big = new Uint8Array(5 * 1024 * 1024 + 1);
  big[0] = 0xff;
  big[1] = 0xd8;
  await assertFails(
    uploadBytes(ref(asFriend(), RECEIPT), big, {
      contentType: "image/jpeg",
      customMetadata: { uploadedBy: "uid-friend" },
    })
  );
});

it("M9: the uploader may replace their own receipt, another member may not", async () => {
  await assertSucceeds(
    uploadBytes(ref(asFriend(), RECEIPT), JPEG, imageMeta("uid-friend"))
  );
  await assertFails(
    uploadBytes(ref(asOther(), RECEIPT), JPEG, imageMeta("uid-other"))
  );
  await assertSucceeds(
    uploadBytes(ref(asFriend(), RECEIPT), JPEG, imageMeta("uid-friend"))
  );
});

it("M9: only the uploader or the group owner may delete a receipt", async () => {
  await assertSucceeds(
    uploadBytes(ref(asFriend(), RECEIPT), JPEG, imageMeta("uid-friend"))
  );
  await assertFails(deleteObject(ref(asOther(), RECEIPT)));
  await assertFails(deleteObject(ref(asStranger(), RECEIPT)));
  await assertSucceeds(deleteObject(ref(asOwner(), RECEIPT)));
});

it("M9: the uploader can delete their own receipt", async () => {
  await assertSucceeds(
    uploadBytes(ref(asFriend(), RECEIPT), JPEG, imageMeta("uid-friend"))
  );
  await assertSucceeds(deleteObject(ref(asFriend(), RECEIPT)));
});

it("M6: an unverified email matching a member address cannot upload or read group receipts", async () => {
  await assertSucceeds(
    uploadBytes(ref(asFriend(), RECEIPT), JPEG, imageMeta("uid-friend"))
  );
  await assertFails(
    uploadBytes(ref(asUnverifiedFriend(), "group_receipts/g1/e2.jpg"), JPEG, imageMeta("uid-unverified"))
  );
  await assertFails(getBytes(ref(asUnverifiedFriend(), RECEIPT)));
});
