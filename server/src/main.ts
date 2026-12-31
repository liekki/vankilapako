import { Fcm } from "./fcm.ts";
import { createApp } from "./http.ts";
import { Push } from "./push.ts";
import { parseCard } from "./rules.ts";
import { Store } from "./store.ts";

const production = process.env.NODE_ENV === "production";
const port = Number(process.env.PORT ?? 5000);
const path = process.env.DB_PATH ?? "vankilapako.db";

// Test-only: deal these cards to everyone, for example TEST_DECK="QH 2S 10D".
const testDeck = process.env.TEST_DECK?.trim().split(/\s+/);
if (testDeck) {
  if (production) throw new Error("TEST_DECK must not be set in production");
  testDeck.forEach(parseCard);
}

const store = new Store({ path, ...(testDeck && { dealDeck: () => testDeck }) });

// Test-only: a stand-in for Google's server.
const fcmUrl = process.env.FCM_URL;
if (fcmUrl && production) throw new Error("FCM_URL must not be set in production");
// Base64, because the JSON has quotes and line breaks.
const encoded = process.env.FCM_SERVICE_ACCOUNT_BASE64;
const serviceAccount = encoded && Buffer.from(encoded, "base64").toString("utf8");
let push: Push | null = null;
try {
  if (serviceAccount) push = new Push(store, new Fcm({ serviceAccount, url: fcmUrl }));
} catch (error) {
  // The game must go on without notifications.
  console.error("The Firebase key can't be used:", error instanceof Error ? error.message : "unknown error");
}
if (!serviceAccount) console.log("FCM_SERVICE_ACCOUNT_BASE64 is not set, so no notifications are sent");

const report = (error: unknown) => console.error("Sending notifications failed:", error);
const reminders = setInterval(() => push?.remind().catch(report), 30_000);

const { CONTACT_NAME: name, CONTACT_EMAIL: email } = process.env;

const server = createApp({
  store,
  ...(name && email && { contact: { name, email } }),
  trustProxy: production,
  onEscape: (playerId) => push?.announceEscape(playerId).catch(report),
});
server.listen(port, () => {
  console.log(`Vankilapako server listening on port ${port}`);
  if (!name || !email) console.log("CONTACT_NAME or CONTACT_EMAIL is not set, so there are no privacy pages");
});

/** Less than the 30 seconds Dokku gives a stopping app. */
const MAX_STOP_MS = 25_000;

for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.once(signal, () => {
    clearInterval(reminders);
    setTimeout(() => {
      console.error("Stopped before everything was finished");
      process.exit(1);
    }, MAX_STOP_MS).unref();
    server.close(async () => {
      // Reminders are already marked as sent, so stopping now would lose them.
      await push?.finished();
      store.close();
      process.exit(0);
    });
    server.closeIdleConnections();
  });
}
