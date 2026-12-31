import { createServer } from "node:http";
import type { IncomingMessage, Server } from "node:http";
import { parseCode, parseName } from "./blocks.ts";
import type { Block, BlockError } from "./blocks.ts";
import { buildPages } from "./pages.ts";
import type { Contact } from "./pages.ts";
import { RateLimiter } from "./rate-limit.ts";
import type { Platform } from "./sender.ts";
import type { GuessRequest, Store } from "./store.ts";

const MAX_BODY_BYTES = 1024;
const MAX_PUSH_BODY_BYTES = 8192;
/** An iPhone's address becomes part of a URL. */
const PUSH_ADDRESS: Record<Platform, RegExp> = { android: /^[\x21-\x7e]{1,4096}$/, ios: /^[0-9a-f]{1,4096}$/i };

/** `after` runs once the answer has been sent. */
type Reply = { status: number; body: unknown; after?: () => void };
const failure = (status: number, error: string): Reply => ({ status, body: { error } });

export type AppOptions = {
  store: Store;
  /** Use the address set by the reverse proxy. Only safe when a proxy is always in front. */
  trustProxy?: boolean;
  clock?: () => number;
  /** Called after answering the guess that let the player escape. */
  onEscape?: (playerId: number) => void;
  /** Shown on the privacy pages, which are missing without it. */
  contact?: Contact;
};

export function createApp({ store, trustProxy = false, clock, onEscape, contact }: AppOptions): Server {
  const pages = buildPages(contact);
  const newPlayers = new RateLimiter(60, 60 / 3600, clock);
  const requests = new RateLimiter(20, 5, clock);
  // New players are free to create, so guessing join codes is limited by address.
  const codes = new RateLimiter(30, 1 / 60, clock);

  async function route(req: IncomingMessage): Promise<Reply> {
    const path = (req.url ?? "/").split("?")[0];
    switch (`${req.method} ${path}`) {
      case "GET /healthz":
        store.checkHealth();
        return { status: 200, body: { ok: true } };

      case "POST /v1/players":
        if (!newPlayers.allow(clientAddress(req, trustProxy))) return failure(429, "rate_limited");
        return { status: 201, body: { token: store.createPlayer() } };

      case "DELETE /v1/player":
        return asPlayer(req, (playerId) => {
          store.deletePlayer(playerId);
          return { status: 200, body: { deleted: true } };
        });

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
          const { card, correct, state, escapedNow } = outcome;
          return {
            status: 200,
            body: { card, correct, state },
            ...(escapedNow && onEscape && { after: () => onEscape(playerId) }),
          };
        });

      case "PUT /v1/push":
        return asPlayer(req, async (playerId) => {
          const body = parseObject(await readBody(req, MAX_PUSH_BODY_BYTES));
          const platform = body?.platform;
          if (platform !== "android" && platform !== "ios") return failure(400, "invalid_request");
          if (typeof body?.token !== "string" || !PUSH_ADDRESS[platform].test(body.token)) {
            return failure(400, "invalid_request");
          }
          store.setPushAddress(playerId, platform, body.token);
          return { status: 200, body: { on: true } };
        });

      case "DELETE /v1/push":
        return asPlayer(req, (playerId) => {
          store.clearPushAddress(playerId);
          return { status: 200, body: { on: false } };
        });

      case "GET /v1/block":
        return asPlayer(req, (playerId) => ({ status: 200, body: { block: store.block(playerId) } }));

      case "POST /v1/blocks":
        return asPlayer(req, async (playerId) => {
          const name = parseName(parseObject(await readBody(req))?.name);
          if (!name) return failure(400, "invalid_request");
          return blockReply(store.createBlock(playerId, name), 201);
        });

      case "POST /v1/blocks/join":
        return asPlayer(req, async (playerId) => {
          if (!codes.allow(clientAddress(req, trustProxy))) return failure(429, "rate_limited");
          const body = parseObject(await readBody(req));
          const name = parseName(body?.name);
          if (!name || typeof body?.code !== "string") return failure(400, "invalid_request");
          const code = parseCode(body.code);
          return blockReply(code ? store.joinBlock(playerId, code, name) : "unknown_code");
        });

      case "POST /v1/block/leave":
        return asPlayer(req, (playerId) => {
          store.leaveBlock(playerId);
          return { status: 200, body: { block: null } };
        });

      default: {
        const typed = /^\/v1\/blocks\/([^/]+)$/.exec(path ?? "")?.[1];
        if (req.method !== "GET" || typed === undefined) return failure(404, "not_found");
        return asPlayer(req, () => {
          if (!codes.allow(clientAddress(req, trustProxy))) return failure(429, "rate_limited");
          const code = parseCode(typed);
          const found = code ? store.findBlock(code) : "unknown_code";
          return typeof found === "string" ? blockFailure(found) : { status: 200, body: found };
        });
      }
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
    const page = pages.get((req.url ?? "/").split("?")[0]!);
    if (page !== undefined && (req.method === "GET" || req.method === "HEAD")) {
      res.writeHead(200, {
        "content-type": "text/html; charset=utf-8",
        "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'",
      });
      res.end(page);
      return;
    }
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
    reply.after?.();
  });
}

function clientAddress(req: IncomingMessage, trustProxy: boolean): string {
  const forwarded = trustProxy ? String(req.headers["x-forwarded-for"] ?? "") : "";
  // The last entry is the one our own proxy added; earlier ones can be forged.
  return forwarded.split(",").at(-1)?.trim() || req.socket.remoteAddress || "unknown";
}

async function readBody(req: IncomingMessage, limit = MAX_BODY_BYTES): Promise<string | null> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req as AsyncIterable<Buffer>) {
    size += chunk.length;
    if (size <= limit) chunks.push(chunk);
  }
  return size <= limit ? Buffer.concat(chunks).toString("utf8") : null;
}

const blockFailure = (error: BlockError) => failure(error === "unknown_code" ? 404 : 409, error);
const blockReply = (result: Block | BlockError, status = 200): Reply =>
  typeof result === "string" ? blockFailure(result) : { status, body: { block: result } };

function parseObject(body: string | null): Record<string, unknown> | null {
  try {
    const value: unknown = JSON.parse(body ?? "");
    return typeof value === "object" && value !== null ? (value as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

function parseGuess(body: string | null): GuessRequest | null {
  const value = parseObject(body);
  if (!value) return null;
  const { date, index, color } = value;
  if (typeof date !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return null;
  if (typeof index !== "number" || !Number.isInteger(index) || index < 0) return null;
  if (color !== "red" && color !== "black") return null;
  return { date, index, color };
}
