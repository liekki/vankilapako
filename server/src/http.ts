import { createServer } from "node:http";
import type { IncomingMessage, Server } from "node:http";
import { RateLimiter } from "./rate-limit.ts";
import type { GuessRequest, Store } from "./store.ts";

const MAX_BODY_BYTES = 1024;

type Reply = { status: number; body: unknown };
const failure = (status: number, error: string): Reply => ({ status, body: { error } });

export type AppOptions = {
  store: Store;
  /** Use the address set by the reverse proxy. Only safe when a proxy is always in front. */
  trustProxy?: boolean;
  clock?: () => number;
};

export function createApp({ store, trustProxy = false, clock }: AppOptions): Server {
  const newPlayers = new RateLimiter(60, 60 / 3600, clock);
  const requests = new RateLimiter(20, 5, clock);

  async function route(req: IncomingMessage): Promise<Reply> {
    const path = (req.url ?? "/").split("?")[0];
    switch (`${req.method} ${path}`) {
      case "GET /healthz":
        store.checkHealth();
        return { status: 200, body: { ok: true } };

      case "POST /v1/players":
        if (!newPlayers.allow(clientAddress(req, trustProxy))) return failure(429, "rate_limited");
        return { status: 201, body: { token: store.createPlayer() } };

      case "GET /v1/today":
        return asPlayer(req, (playerId) => ({ status: 200, body: store.today(playerId) }));

      case "POST /v1/guess":
        return asPlayer(req, async (playerId) => {
          const guess = parseGuess(await readBody(req));
          if (!guess) return failure(400, "invalid_request");
          const outcome = store.guess(playerId, guess);
          if (outcome.kind === "conflict") {
            return { status: 409, body: { error: outcome.error, state: outcome.state } };
          }
          const { card, correct, state } = outcome;
          return { status: 200, body: { card, correct, state } };
        });

      default:
        return failure(404, "not_found");
    }
  }

  async function asPlayer(
    req: IncomingMessage,
    handle: (playerId: number) => Reply | Promise<Reply>,
  ): Promise<Reply> {
    const token = /^Bearer ([\w-]{43})$/.exec(req.headers.authorization ?? "")?.[1];
    const playerId = token ? store.findPlayer(token) : null;
    if (playerId === null) return failure(401, "unauthorized");
    if (!requests.allow(String(playerId))) return failure(429, "rate_limited");
    return handle(playerId);
  }

  return createServer(async (req, res) => {
    let reply: Reply;
    try {
      reply = await route(req);
    } catch (error) {
      console.error(`${req.method} request failed:`, error);
      reply = failure(500, "internal_error");
    }
    res.writeHead(reply.status, {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
    });
    res.end(JSON.stringify(reply.body));
  });
}

function clientAddress(req: IncomingMessage, trustProxy: boolean): string {
  const forwarded = trustProxy ? String(req.headers["x-forwarded-for"] ?? "") : "";
  // The last entry is the one our own proxy added; earlier ones can be forged.
  return forwarded.split(",").at(-1)?.trim() || req.socket.remoteAddress || "unknown";
}

async function readBody(req: IncomingMessage): Promise<string | null> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req as AsyncIterable<Buffer>) {
    size += chunk.length;
    if (size <= MAX_BODY_BYTES) chunks.push(chunk);
  }
  return size <= MAX_BODY_BYTES ? Buffer.concat(chunks).toString("utf8") : null;
}

function parseGuess(body: string | null): GuessRequest | null {
  let value: unknown;
  try {
    value = JSON.parse(body ?? "");
  } catch {
    return null;
  }
  if (typeof value !== "object" || value === null) return null;
  const { date, index, color } = value as Record<string, unknown>;
  if (typeof date !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return null;
  if (typeof index !== "number" || !Number.isInteger(index) || index < 0) return null;
  if (color !== "red" && color !== "black") return null;
  return { date, index, color };
}
