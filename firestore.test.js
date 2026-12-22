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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

function validConversationPayload(uid, nowMs = Date.now() - 2000) {
  const ts = new Date(nowMs);
  return {
    userId: uid,
    title: "محادثة جديدة",
    modelMode: "smart",
    personaId: "general",
    lastMessagePreview: "مرحباً!",
    messageCount: 1,
    pinned: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user cannot read or write conversations or messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").set(
      validConversationPayload(ALICE_UID)
    )
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").doc("msg_1").set({
        userId: ALICE_UID,
        conversationId: "conv_1",
        role: "user",
        text: "Hello",
        hasImage: false,
        createdAt: new Date(Date.now() - 1000),
      })
  );
});

test("Owner can create, list, update, and delete conversations matching Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1");

  await assertSucceeds(convRef.set(validConversationPayload(ALICE_UID)));

  // List matches repository query: .orderBy("updatedAt", DESCENDING)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations")
      .orderBy("updatedAt", "desc")
      .get()
  );

  // Action 1: Rename / pin
  await assertSucceeds(
    convRef.update({
      title: "خطة السفر",
      pinned: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Action 2: Update preview & message count
  await assertSucceeds(
    convRef.update({
      lastMessagePreview: "هذه خطة مقترحة...",
      messageCount: 2,
      modelMode: "fast",
      personaId: "writer",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject immutable field mutation (createdAt) or shadow ghost field
  await assertFails(
    convRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    convRef.update({
      title: "Tampered",
      isAdmin: true,
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject @DocumentId "id" key in create payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_2").set({
      id: "conv_2",
      ...validConversationPayload(ALICE_UID),
    })
  );

  await assertSucceeds(convRef.delete());
});

test("Owner can create, list, and delete messages inside an existing conversation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1");
  const msgCol = convRef.collection("messages");

  // Orphan message before parent conversation exists must fail
  await assertFails(
    msgCol.doc("msg_orphan").set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "user",
      text: "Orphan",
      hasImage: false,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(convRef.set(validConversationPayload(ALICE_UID)));

  // User message (modelUsed omitted when null)
  await assertSucceeds(
    msgCol.doc("msg_1").set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "user",
      text: "اشرح لي نظرية النسبية ببساطة",
      hasImage: false,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Model message (modelUsed present)
  await assertSucceeds(
    msgCol.doc("msg_2").set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "model",
      text: "النسبية تعني أن الزمن والمكان نسبيان...",
      hasImage: false,
      modelUsed: "gemini-4-hydrogen",
      createdAt: new Date(Date.now() - 500),
    })
  );

  // List messages ordered by createdAt
  await assertSucceeds(msgCol.orderBy("createdAt", "asc").get());

  // Message update must fail (messages are immutable)
  await assertFails(msgCol.doc("msg_1").update({ text: "Edited" }));

  // Future timestamp must fail
  await assertFails(
    msgCol.doc("msg_future").set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "user",
      text: "Future",
      hasImage: false,
      createdAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(msgCol.doc("msg_1").delete());
});

test("Cross-user access to conversations and messages is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const adminDb = context.firestore();
    await adminDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").set(
      validConversationPayload(BOB_UID)
    );
    await adminDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv")
      .collection("messages").doc("bob_msg").set({
        userId: BOB_UID,
        conversationId: "bob_conv",
        role: "user",
        text: "Secret message",
        hasImage: false,
        createdAt: new Date(Date.now() - 1000),
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").update({
      title: "Hijacked",
      pinned: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").delete()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv")
      .collection("messages").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv")
      .collection("messages").doc("alice_inject").set({
        userId: ALICE_UID,
        conversationId: "bob_conv",
        role: "user",
        text: "Injected",
        hasImage: false,
        createdAt: new Date(Date.now() - 500),
      })
  );
});

function validGamePayload(uid, nowMs = Date.now() - 2000) {
  const ts = new Date(nowMs);
  return {
    userId: uid,
    title: "سباق الفضاء نيون",
    prompt: "اعمل لعبة سباق سفن فضاء بأسلوب نيون",
    genre: "arcade",
    htmlCode: "<!DOCTYPE html><html><head><title>Space</title></head><body><canvas id='c'></canvas></body></html>",
    favorite: false,
    playCount: 0,
    modelUsed: "gemini-4-hydrogen",
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Owner can create, list, update, remix, increment playCount, and delete games", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const gameRef = aliceDb.collection("users").doc(ALICE_UID).collection("games").doc("game_1");

  await assertSucceeds(gameRef.set(validGamePayload(ALICE_UID)));

  // List matches repository query: .orderBy("updatedAt", DESCENDING)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("games")
      .orderBy("updatedAt", "desc")
      .get()
  );

  // Action 1: Favorite / rename
  await assertSucceeds(
    gameRef.update({
      title: "حرب النجوم",
      favorite: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Action 2: Increment playCount
  await assertSucceeds(
    gameRef.update({
      playCount: 1,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Action 3: AI Remix
  await assertSucceeds(
    gameRef.update({
      title: "حرب النجوم v2",
      prompt: "أضف وحش زعيم ومؤثرات انفجار",
      genre: "action",
      htmlCode: "<!DOCTYPE html><html><head><title>Star V2</title></head><body><canvas id='c'></canvas></body></html>",
      modelUsed: "gemini-3.5-flash-lite",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject ghost field
  await assertFails(
    gameRef.update({
      favorite: false,
      isPremium: true,
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject immutable createdAt change
  await assertFails(
    gameRef.update({
      playCount: 2,
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject @DocumentId "id" key on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("games").doc("game_2").set({
      id: "game_2",
      ...validGamePayload(ALICE_UID),
    })
  );

  await assertSucceeds(gameRef.delete());
});

test("Cross-user access to saved games is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).collection("games").doc("bob_game").set(
      validGamePayload(BOB_UID)
    );
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("games").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("games").doc("bob_game").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("games").doc("bob_game").update({
      favorite: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("games").doc("bob_game").delete());
});
