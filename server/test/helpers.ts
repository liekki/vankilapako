import type { AddressInfo } from "node:net";
import { createApp } from "../src/http.ts";
import { Push } from "../src/push.ts";
import type { Contact } from "../src/pages.ts";
import type { Sender } from "../src/sender.ts";
import { Store } from "../src/store.ts";
import type { StoreOptions } from "../src/store.ts";

export const RED = "QH";
export const BLACK = "2S";
export const NOW = new Date("2026-12-30T18:00:00Z");
export const TODAY = "2026-12-30";

export function repeat(code: string, times: number): string[] {
  return Array<string>(times).fill(code);
}

type Options = Partial<StoreOptions> & { deck?: string[]; trustProxy?: boolean; clock?: () => number; sender?: Sender; apple?: Sender; contact?: Contact };

export async function startServer({ deck, trustProxy, clock, sender, apple, contact, ...options }: Options = {}) {
  const store = new Store({
    path: ":memory:",
    now: () => NOW,
    ...(deck && { dealDeck: () => deck }),
    ...options,
  });
  // Rate limiting has its own tests, so other tests run on a clock that always refills.
  let ticks = 0;
  const push = new Push(store, { android: sender ?? { send: async () => "sent" }, ios: apple }, options.now ?? (() => NOW));
  /** Settles when the escape news so far has been sent. */
  let news: Promise<void> = Promise.resolve();
  const onEscape = (playerId: number) => { news = push.announceEscape(playerId); };
  const app = createApp({ store, trustProxy, onEscape, ...(contact && { contact }), clock: clock ?? (() => (ticks += 3_600_000)) });
  await new Promise<void>((resolve) => app.listen(0, "127.0.0.1", resolve));
  const base = `http://127.0.0.1:${(app.address() as AddressInfo).port}`;

  async function call(method: string, path: string, init: { token?: string; body?: unknown; headers?: Record<string, string> } = {}) {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(init.token && { authorization: `Bearer ${init.token}` }),
        ...init.headers,
      },
      ...(init.body !== undefined && {
        body: typeof init.body === "string" ? init.body : JSON.stringify(init.body),
      }),
    });
    const text = await res.text();
    return { status: res.status, text, body: JSON.parse(text) };
  }

  return {
    base,
    call,
    remind: () => push.remind(),
    newsSent: async () => {
      await new Promise((resolve) => setImmediate(resolve)); // The news starts after the answer.
      await news;
    },
    newPlayer: async (): Promise<string> => (await call("POST", "/v1/players")).body.token,
    today: (token: string) => call("GET", "/v1/today", { token }),
    guess: (token: string, index: number, color: string, date = TODAY) =>
      call("POST", "/v1/guess", { token, body: { date, index, color } }),
    async stop() {
      app.closeAllConnections();
      await new Promise((resolve) => app.close(resolve));
      store.close();
    },
  };
}
