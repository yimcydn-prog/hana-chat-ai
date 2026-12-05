const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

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

test("Unauthenticated users cannot read or write any HANA data", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("memories")
      .doc("mem_1")
      .set({
        userId: ALICE_UID,
        fact: "Likes matcha",
        category: "preference",
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});

test("Owner can create and update profile, sessions, messages, and memories", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  // User profile create & partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      preferredLanguage: "bilingual",
      themeMode: "dark",
      voiceSpeed: 1.0,
      voiceVolume: 0.9,
      autoSpeakReplies: false,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "id",
      voiceSpeed: 1.15,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Session create, list, rename update
  const sessionsRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sessions");
  await assertSucceeds(
    sessionsRef.doc("sess_1").set({
      userId: ALICE_UID,
      title: "Midnight Talk",
      lastMessagePreview: "Hai sayang...",
      messageCount: 1,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(sessionsRef.orderBy("updatedAt", "desc").get());
  await assertSucceeds(
    sessionsRef.doc("sess_1").update({
      title: "Renamed Session",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Message create (without null localImagePath) & update
  const msgsRef = sessionsRef.doc("sess_1").collection("messages");
  await assertSucceeds(
    msgsRef.doc("msg_1").set({
      userId: ALICE_UID,
      sessionId: "sess_1",
      role: "hana",
      content: "Malam ini kamu kelihatan capek deh, cerita sini.",
      mood: "HAPPY",
      hasImageAttachment: false,
      hasGeneratedImage: false,
      createdAt: past,
    })
  );
  await assertSucceeds(msgsRef.orderBy("createdAt", "asc").get());
  await assertSucceeds(
    msgsRef.doc("msg_1").update({
      content: "Updated content",
      mood: "SPEAKING",
    })
  );

  // Memory create & delete
  const memoriesRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("memories");
  await assertSucceeds(
    memoriesRef.doc("mem_1").set({
      userId: ALICE_UID,
      fact: "Works as an Android architect and loves late night coffee",
      category: "personal",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(memoriesRef.get());
  await assertSucceeds(memoriesRef.doc("mem_1").delete());
});

test("Cross-user isolation blocks Bob from Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const past = new Date(Date.now() - 5000);
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .set({
        userId: ALICE_UID,
        title: "Private",
        lastMessagePreview: "Secret",
        messageCount: 1,
        createdAt: past,
        updatedAt: past,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .delete()
  );
});

test("Schema validation rejects ghost fields, @DocumentId id key, future timestamps, and immutable changes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  // Reject @DocumentId 'id' inside payload
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_bad")
      .set({
        id: "sess_bad",
        userId: ALICE_UID,
        title: "Bad",
        lastMessagePreview: "",
        messageCount: 0,
        createdAt: past,
        updatedAt: past,
      })
  );

  // Reject ghost field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("memories")
      .doc("mem_bad")
      .set({
        userId: ALICE_UID,
        fact: "Valid fact",
        category: "general",
        isAdmin: true,
        createdAt: past,
        updatedAt: past,
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("memories")
      .doc("mem_future")
      .set({
        userId: ALICE_UID,
        fact: "Future fact",
        category: "general",
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  // Reject immutable createdAt update on session
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_ok")
      .set({
        userId: ALICE_UID,
        title: "Valid",
        lastMessagePreview: "",
        messageCount: 0,
        createdAt: past,
        updatedAt: past,
      })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_ok")
      .update({
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});
