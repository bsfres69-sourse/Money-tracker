const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user cannot read or write expenses or settings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("expenses").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_1")
      .set({
        userId: ALICE_UID,
        title: "Кофе",
        amount: 250.0,
        category: "FOOD",
        spentAtMillis: Date.now(),
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("budget")
      .get()
  );
});

test("Owner can list empty expenses and create, update, delete valid expense", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Empty subcollection list must succeed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").get()
  );

  // Create without optional note and without @DocumentId 'id'
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_1")
      .set({
        userId: ALICE_UID,
        title: "Продукты",
        amount: 1450.5,
        category: "FOOD",
        spentAtMillis: Date.now() - 5000,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Partial update adding optional note and changing amount
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_1")
      .update({
        title: "Продукты и фрукты",
        amount: 1620.0,
        note: "Ужин и завтраки",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Delete own expense
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_1")
      .delete()
  );
});

test("Rejects invalid expense payloads, ghost fields, future timestamps, and immutable field tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_valid")
      .set({
        userId: ALICE_UID,
        title: "Такси",
        amount: 420,
        category: "TRANSPORT",
        spentAtMillis: Date.now(),
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject 'id' field in payload
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_with_id")
      .set({
        id: "exp_with_id",
        userId: ALICE_UID,
        title: "Такси",
        amount: 420,
        category: "TRANSPORT",
        spentAtMillis: Date.now(),
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject ghost field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_ghost")
      .set({
        userId: ALICE_UID,
        title: "Такси",
        amount: 420,
        category: "TRANSPORT",
        spentAtMillis: Date.now(),
        isAdmin: true,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject negative or zero amount
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_zero")
      .set({
        userId: ALICE_UID,
        title: "Бесплатно",
        amount: 0,
        category: "OTHER",
        spentAtMillis: Date.now(),
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject invalid category
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_bad_cat")
      .set({
        userId: ALICE_UID,
        title: "Что-то",
        amount: 100,
        category: "CRYPTO",
        spentAtMillis: Date.now(),
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject explicit null for optional note
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_null_note")
      .set({
        userId: ALICE_UID,
        title: "Обед",
        amount: 500,
        category: "FOOD",
        note: null,
        spentAtMillis: Date.now(),
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_future")
      .set({
        userId: ALICE_UID,
        title: "Обед",
        amount: 500,
        category: "FOOD",
        spentAtMillis: Date.now(),
        createdAt: new Date(Date.now() + 60000),
        updatedAt: created,
      })
  );

  // Reject modifying createdAt on update
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("expenses")
      .doc("exp_valid")
      .update({
        createdAt: new Date(Date.now() - 500),
        updatedAt: new Date(Date.now() - 500),
      })
  );
});

test("Cross-user isolation: Alice cannot read or write Bob's expenses or settings", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("expenses")
      .doc("bob_exp")
      .set({
        userId: BOB_UID,
        title: "Подписка",
        amount: 299,
        category: "SUBSCRIPTIONS",
        spentAtMillis: Date.now() - 1000,
        createdAt: new Date(Date.now() - 5000),
        updatedAt: new Date(Date.now() - 5000),
      });
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("budget")
      .set({
        userId: BOB_UID,
        monthlyLimit: 50000,
        savingsGoal: 10000,
        currencyCode: "RUB",
        createdAt: new Date(Date.now() - 5000),
        updatedAt: new Date(Date.now() - 5000),
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("expenses").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("expenses")
      .doc("bob_exp")
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("expenses")
      .doc("bob_exp")
      .update({ amount: 1 })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("expenses")
      .doc("bob_exp")
      .delete()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("budget")
      .get()
  );
});

test("Owner can create and update budget settings at 'budget' doc only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("budget")
      .set({
        userId: ALICE_UID,
        monthlyLimit: 60000,
        savingsGoal: 12000,
        currencyCode: "RUB",
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("budget")
      .update({
        monthlyLimit: 55000,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Reject non-'budget' doc id
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("other_doc")
      .set({
        userId: ALICE_UID,
        monthlyLimit: 50000,
        savingsGoal: 5000,
        currencyCode: "RUB",
        createdAt: created,
        updatedAt: created,
      })
  );
});
