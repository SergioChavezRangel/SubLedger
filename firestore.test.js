const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_sub_123";
const BOB_UID = "bob_sub_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSubscriptionPayload(uid, overrides = {}) {
  const ts = new Date(Date.now() - 5000);
  return {
    userId: uid,
    name: "Spotify Duo",
    appName: "Spotify",
    websiteUrl: "https://www.spotify.com/account",
    dateType: "RENEWAL",
    targetDateEpochMillis: 1800000000000,
    billingCycle: "MONTHLY",
    price: 16.99,
    currency: "USD",
    category: "STREAMING",
    reminderEnabled: true,
    reminderDaysBefore: 3,
    notes: "Family music plan",
    status: "ACTIVE",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read, list, or write subscriptions", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const col = unauthDb.collection("users").doc(ALICE_UID).collection("subscriptions");

  await assertFails(col.get());
  await assertFails(col.doc("sub_1").get());
  await assertFails(col.doc("sub_1").set(validSubscriptionPayload(ALICE_UID)));
});

test("Authenticated owner: valid Kotlin create, list, partial updates, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("subscriptions");

  // Empty list query matches repository observeSubscriptions()
  await assertSucceeds(col.get());

  // Create mirrors SubscriptionRepository.addSubscription()
  await assertSucceeds(col.doc("sub_1").set(validSubscriptionPayload(ALICE_UID)));
  await assertSucceeds(col.doc("sub_1").get());
  await assertSucceeds(col.get());

  // Partial update: toggle reminder
  await assertSucceeds(
    col.doc("sub_1").update({
      reminderEnabled: false,
      reminderDaysBefore: 7,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update: advance renewal date
  await assertSucceeds(
    col.doc("sub_1").update({
      targetDateEpochMillis: 1802592000000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update: change status
  await assertSucceeds(
    col.doc("sub_1").update({
      status: "PAUSED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update: edit subscription details
  await assertSucceeds(
    col.doc("sub_1").update({
      name: "Spotify Family",
      appName: "Spotify",
      websiteUrl: "https://spotify.com/family",
      dateType: "EXPIRATION",
      targetDateEpochMillis: 1805000000000,
      billingCycle: "YEARLY",
      price: 199.0,
      currency: "USD",
      category: "STREAMING",
      reminderEnabled: true,
      reminderDaysBefore: 14,
      notes: "Annual renewal",
      status: "ACTIVE",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Delete succeeds for owner
  await assertSucceeds(col.doc("sub_1").delete());
});

test("Cross-user isolation: Alice cannot read, list, create, update, or delete Bob's subscriptions", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("subscriptions")
      .doc("bob_sub_1")
      .set(validSubscriptionPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobCol = aliceDb.collection("users").doc(BOB_UID).collection("subscriptions");

  await assertFails(bobCol.get());
  await assertFails(bobCol.doc("bob_sub_1").get());
  await assertFails(bobCol.doc("bob_sub_2").set(validSubscriptionPayload(BOB_UID)));
  await assertFails(
    bobCol.doc("bob_sub_1").update({
      status: "CANCELLED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobCol.doc("bob_sub_1").delete());
});

test("Security bounds: rejects ghost fields, @DocumentId id key, immutable edits, future timestamps, and invalid values", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("subscriptions");

  // Reject @DocumentId 'id' inside payload
  await assertFails(
    col.doc("sub_id_key").set(validSubscriptionPayload(ALICE_UID, { id: "sub_id_key" }))
  );

  // Reject shadow/ghost field
  await assertFails(
    col.doc("sub_ghost").set(validSubscriptionPayload(ALICE_UID, { isVerified: true }))
  );

  // Reject identity spoofing
  await assertFails(
    col.doc("sub_spoof").set(validSubscriptionPayload(BOB_UID))
  );

  // Reject future timestamp
  await assertFails(
    col.doc("sub_future").set(
      validSubscriptionPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
    )
  );

  // Reject negative price and invalid enum
  await assertFails(
    col.doc("sub_neg_price").set(validSubscriptionPayload(ALICE_UID, { price: -5 }))
  );
  await assertFails(
    col.doc("sub_bad_date_type").set(validSubscriptionPayload(ALICE_UID, { dateType: "UNKNOWN" }))
  );
  await assertFails(
    col.doc("sub_long_name").set(validSubscriptionPayload(ALICE_UID, { name: "A".repeat(81) }))
  );
  await assertFails(
    col.doc("sub_bad_reminder").set(validSubscriptionPayload(ALICE_UID, { reminderDaysBefore: 120 }))
  );

  // Create valid doc, then test immutable createdAt & userId mutation and value poisoning on update
  await assertSucceeds(col.doc("sub_valid").set(validSubscriptionPayload(ALICE_UID)));

  await assertFails(
    col.doc("sub_valid").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    col.doc("sub_valid").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    col.doc("sub_valid").update({
      name: "B".repeat(120),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
