import { Apns } from "./apns.ts";
import { Fcm } from "./fcm.ts";
import { createApp } from "./http.ts";
import { Push } from "./push.ts";
import { parseCard } from "./rules.ts";
import type { Sender } from "./sender.ts";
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

const push = new Push(store, {
  android: sender("Firebase", ["FCM_SERVICE_ACCOUNT_BASE64"], "FCM_URL", ([account], url) =>
    new Fcm({ serviceAccount: fromBase64(account!), url })),
  ios: sender("Apple", ["APNS_KEY_BASE64", "APNS_KEY_ID", "APNS_TEAM_ID"], "APNS_URL", ([key, keyId, teamId], url) =>
    new Apns({ key: fromBase64(key!), keyId: keyId!, teamId: teamId!, url })),
});

/** Undefined without a working key: the game, and the other platform, must go on. */
function sender(
  service: string, settings: string[], urlSetting: string, create: (values: string[], url?: string) => Sender,
): Sender | undefined {
  // Test-only: a stand-in for the service, or Apple's own test service.
  const url = process.env[urlSetting];
  if (url && production) throw new Error(`${urlSetting} must not be set in production`);
  const missing = settings.filter((name) => !process.env[name]);
  if (missing.length > 0) {
    console.log(`No notifications are sent through ${service}, because these are not set: ${missing.join(", ")}`);
    return undefined;
  }
  try {
    return create(settings.map((name) => process.env[name]!), url);
  } catch (error) {
    console.error(`The ${service} key can't be used:`, error instanceof Error ? error.message : "unknown error");
    return undefined;
  }
}

/** The keys are in base64, because they have quotes and line breaks. */
function fromBase64(value: string): string {
  return Buffer.from(value, "base64").toString("utf8");
}

const report = (error: unknown) => console.error("Sending notifications failed:", error);
const reminders = setInterval(() => push.remind().catch(report), 30_000);

const { CONTACT_NAME: name, CONTACT_EMAIL: email } = process.env;

const server = createApp({
  store,
  ...(name && email && { contact: { name, email } }),
  trustProxy: production,
  onEscape: (playerId) => push.announceEscape(playerId).catch(report),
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
