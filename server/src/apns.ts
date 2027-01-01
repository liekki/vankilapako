import { createPrivateKey, sign } from "node:crypto";
import type { KeyObject } from "node:crypto";
import { connect } from "node:http2";
import type { ClientHttp2Session } from "node:http2";
import { tryTwice } from "./sender.ts";
import type { Notice, Sender, SendResult } from "./sender.ts";

const BUNDLE_ID = "net.muhku.vankilapako.ios";
const TIMEOUT_MS = 10_000;
/** An idle connection may be cut without either end noticing, so it is closed before that. */
const IDLE_MS = 60_000;
/** Apple refuses a sign-in older than an hour, and new ones made more often than every 20 minutes. */
const SIGN_IN_MS = 50 * 60_000;

export type ApnsOptions = {
  /** The .p8 file's text, from the Apple Developer site. */
  key: string;
  keyId: string;
  teamId: string;
  url?: string;
  retryAfterMs?: number;
  timeoutMs?: number;
  clock?: () => number;
};

const base64url = (value: unknown) => Buffer.from(JSON.stringify(value)).toString("base64url");

/** Sends messages to iPhones through Apple Push Notification service. */
export class Apns implements Sender {
  readonly #key: KeyObject;
  readonly #keyId: string;
  readonly #teamId: string;
  readonly #url: string;
  readonly #retryAfterMs: number;
  readonly #timeoutMs: number;
  readonly #clock: () => number;
  #session: ClientHttp2Session | null = null;
  #signIn: { token: string; made: number } | null = null;

  constructor({
    key, keyId, teamId, url = "https://api.push.apple.com", retryAfterMs = 5_000, timeoutMs = TIMEOUT_MS, clock = Date.now,
  }: ApnsOptions) {
    try {
      this.#key = createPrivateKey(key);
    } catch {
      throw new Error("it is not a private key"); // Without the value, which is secret.
    }
    if (this.#key.asymmetricKeyDetails?.namedCurve !== "prime256v1") throw new Error("it is not a P-256 key");
    this.#keyId = keyId;
    this.#teamId = teamId;
    this.#url = url;
    this.#retryAfterMs = retryAfterMs;
    this.#timeoutMs = timeoutMs;
    this.#clock = clock;
  }

  send(address: string, notice: Notice): Promise<SendResult> {
    return tryTwice(() => this.#attempt(address, notice), this.#retryAfterMs);
  }

  async #attempt(address: string, notice: Notice): Promise<SendResult | "retry"> {
    try {
      const { status, reason } = await this.#post(address, notice);
      if (status === 200) return "sent";
      if (status === 410) return "gone";
      const expired = reason === "ExpiredProviderToken";
      if (expired) this.#signIn = null;
      if (expired || status === 429 || status >= 500) return "retry";
      // Also BadDeviceToken, which may mean that this server uses the wrong one of Apple's services.
      console.error(`Apple refused a message: ${status} ${reason}`);
      return "failed";
    } catch (error) {
      console.error("Apple could not be reached:", error instanceof Error ? error.message : "unknown error");
      return "retry";
    }
  }

  #post(address: string, { kind, title, text, quiet, secondsToLive }: Notice): Promise<{ status: number; reason: string }> {
    const body = JSON.stringify({ aps: { alert: { title, body: text }, ...(!quiet && { sound: "default" }) } });
    const session = this.#connection();
    return new Promise((resolve, reject) => {
      const request = session.request({
        ":method": "POST",
        ":path": `/3/device/${address}`,
        authorization: `bearer ${this.#token()}`,
        "content-type": "application/json",
        "apns-topic": BUNDLE_ID,
        "apns-push-type": "alert",
        "apns-priority": "10",
        "apns-expiration": String(Math.floor(this.#clock() / 1000) + secondsToLive),
        // A new reminder replaces an old one, but every escape is news of its own.
        ...(kind === "reminder" && { "apns-collapse-id": kind }),
      });
      const timer = setTimeout(() => {
        this.#retire(session); // It may be broken, so the next attempt opens a new one.
        request.destroy(new Error("no answer in time"));
      }, this.#timeoutMs);
      let status = 0;
      let answer = "";
      request.setEncoding("utf8");
      request.on("response", (headers) => (status = headers[":status"] ?? 0));
      request.on("data", (chunk: string) => (answer += chunk));
      request.on("error", reject);
      request.on("close", () => {
        clearTimeout(timer);
        if (status) resolve({ status, reason: reasonIn(answer) });
        else reject(new Error("the connection closed")); // Does nothing after an error.
      });
      request.end(body);
    });
  }

  /** The open connection, or a new one. */
  #connection(): ClientHttp2Session {
    if (this.#session && !this.#session.closed && !this.#session.destroyed) return this.#session;
    const session = connect(this.#url);
    session.unref(); // It mustn't keep the server from stopping.
    session.on("error", () => this.#retire(session)); // Each waiting request reports it.
    session.on("goaway", () => this.#retire(session));
    session.setTimeout(IDLE_MS, () => this.#retire(session));
    this.#session = session;
    return session;
  }

  /** Lets the connection finish what it has, and takes no more. */
  #retire(session: ClientHttp2Session): void {
    if (this.#session === session) this.#session = null;
    if (!session.destroyed) session.close();
  }

  #token(): string {
    const now = this.#clock();
    if (this.#signIn && now - this.#signIn.made < SIGN_IN_MS) return this.#signIn.token;
    const claims = { iss: this.#teamId, iat: Math.floor(now / 1000) };
    const unsigned = `${base64url({ alg: "ES256", kid: this.#keyId })}.${base64url(claims)}`;
    const signature = sign("SHA256", Buffer.from(unsigned), { key: this.#key, dsaEncoding: "ieee-p1363" });
    const token = `${unsigned}.${signature.toString("base64url")}`;
    this.#signIn = { token, made: now };
    return token;
  }
}

function reasonIn(answer: string): string {
  try {
    return String(JSON.parse(answer).reason);
  } catch {
    return "";
  }
}
