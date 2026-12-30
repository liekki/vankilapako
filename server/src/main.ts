import { createApp } from "./http.ts";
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
const server = createApp({ store, trustProxy: production });
server.listen(port, () => console.log(`Vankilapako server listening on port ${port}`));

for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.once(signal, () => {
    server.close(() => {
      store.close();
      process.exit(0);
    });
    server.closeIdleConnections();
  });
}
