import { createPrivateKey, sign } from "node:crypto";
import type { KeyObject } from "node:crypto";

const SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const TIMEOUT_MS = 10_000;

export type SendResult = "sent" | "gone" | "failed";
export type Notice = {
  /** Shown by the app, which gets these as they are. */
  data: Record<string, string>;
  secondsToLive: number;
};

export type FcmOptions = {
  /** The service account's JSON, from the Firebase console. */
  serviceAccount: string;
  url?: string;
  retryAfterMs?: number;
};

const base64url = (value: unknown) => Buffer.from(JSON.stringify(value)).toString("base64url");

/** Sends messages to Android phones through Firebase Cloud Messaging. */
export class Fcm {
  readonly #email: string;
  readonly #key: KeyObject;
  readonly #tokenUrl: string;
  readonly #sendUrl: string;
  readonly #retryAfterMs: number;
  #access: { token: string; expires: number } | null = null;
  #signingIn: Promise<string> | null = null;

  constructor({ serviceAccount, url = "https://fcm.googleapis.com", retryAfterMs = 5_000 }: FcmOptions) {
    let account: Record<string, unknown>;
    try {
      account = JSON.parse(serviceAccount);
    } catch {
      throw new Error("The FCM service account is not valid JSON"); // Without the value, which is secret.
    }
    const text = (field: string): string => {
      const value = account[field];
      if (typeof value !== "string" || !value) throw new Error(`The FCM service account has no ${field}`);
      return value;
    };
    this.#email = text("client_email");
    this.#key = createPrivateKey(text("private_key"));
    this.#tokenUrl = text("token_uri");
    this.#sendUrl = `${url}/v1/projects/${encodeURIComponent(text("project_id"))}/messages:send`;
    this.#retryAfterMs = retryAfterMs;
  }

  /** Never throws. A temporary failure is tried once more. */
  async send(address: string, notice: Notice): Promise<SendResult> {
    for (let attempt = 0; ; attempt++) {
      const outcome = await this.#attempt(address, notice);
      if (outcome !== "retry") return outcome;
      if (attempt === 1) return "failed";
      await new Promise((resolve) => setTimeout(resolve, this.#retryAfterMs));
    }
  }

  async #attempt(address: string, { data, secondsToLive }: Notice): Promise<SendResult | "retry"> {
    try {
      const token = await this.#accessToken();
      const res = await fetch(this.#sendUrl, {
        method: "POST",
        headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
        body: JSON.stringify({
          message: { token: address, data, android: { priority: "HIGH", ttl: `${secondsToLive}s` } },
        }),
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
      const answer = await res.text();
      if (res.ok) return "sent";
      if (res.status === 404 && answer.includes("UNREGISTERED")) return "gone";
      if (res.status === 401) this.#access = null;
      const temporary = res.status === 401 || res.status === 429 || res.status >= 500;
      if (!temporary) console.error(`FCM refused a message: ${res.status} ${errorStatus(answer)}`);
      return temporary ? "retry" : "failed";
    } catch (error) {
      console.error("FCM could not be reached:", error instanceof Error ? error.message : "unknown error");
      return "retry";
    }
  }

  #accessToken(): Promise<string> {
    if (this.#access && this.#access.expires > Date.now()) return Promise.resolve(this.#access.token);
    // Messages sent together share one sign-in.
    this.#signingIn ??= this.#signIn().finally(() => (this.#signingIn = null));
    return this.#signingIn;
  }

  async #signIn(): Promise<string> {
    const now = Math.floor(Date.now() / 1000);
    const claims = { iss: this.#email, scope: SCOPE, aud: this.#tokenUrl, iat: now, exp: now + 3600 };
    const unsigned = `${base64url({ alg: "RS256", typ: "JWT" })}.${base64url(claims)}`;
    const signature = sign("RSA-SHA256", Buffer.from(unsigned), this.#key).toString("base64url");
    const res = await fetch(this.#tokenUrl, {
      method: "POST",
      body: new URLSearchParams({
        grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
        assertion: `${unsigned}.${signature}`,
      }),
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
    if (!res.ok) throw new Error(`sign-in was refused with ${res.status}`);
    const answer = (await res.json()) as { access_token: string; expires_in: number };
    this.#access = { token: answer.access_token, expires: Date.now() + (answer.expires_in - 60) * 1000 };
    return answer.access_token;
  }
}

function errorStatus(answer: string): string {
  try {
    return String(JSON.parse(answer).error.status);
  } catch {
    return "";
  }
}
