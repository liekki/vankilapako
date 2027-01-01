import assert from "node:assert/strict";
import { generateKeyPairSync, verify } from "node:crypto";
import { mkdtempSync, rmSync } from "node:fs";
import { createServer } from "node:http2";
import type { IncomingHttpHeaders, ServerHttp2Session } from "node:http2";
import type { AddressInfo } from "node:net";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { Apns } from "../src/apns.ts";
import type { Notice } from "../src/sender.ts";
import { Store } from "../src/store.ts";
import { RED, repeat, startServer } from "./helpers.ts";

const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const key = privateKey.export({ type: "pkcs8", format: "pem" }) as string;
const NOW = Date.parse("2026-12-30T16:00:00Z");
const notice: Notice = { kind: "reminder", title: "Hei", text: "Moi", quiet: false, secondsToLive: 60 };

type Answer = [status: number, reason?: string] | "hang" | "cut";

/** A stand-in for Apple's service. It gives the listed answers in order, and then only good ones. */
async function apple() {
  const received: { headers: IncomingHttpHeaders; body: any }[] = [];
  const answers: Answer[] = [];
  const sessions: ServerHttp2Session[] = [];
  const server = createServer();
  server.on("session", (session) => sessions.push(session.on("error", () => {})));
  server.on("stream", async (stream, headers) => {
    stream.on("error", () => {});
    let body = "";
    for await (const chunk of stream) body += chunk;
    received.push({ headers, body: JSON.parse(body) });
    const answer = answers.shift() ?? [200];
    if (answer === "hang") return;
    if (answer === "cut") return stream.session?.destroy();
    stream.respond({ ":status": answer[0] });
    stream.end(answer[1] && JSON.stringify({ reason: answer[1] }));
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  return {
    received, answers, sessions,
    url: `http://127.0.0.1:${(server.address() as AddressInfo).port}`,
    stop() {
      for (const session of sessions) session.destroy();
      server.close();
    },
  };
}

function readToken(authorization: string | undefined) {
  const [header, claims, signature] = authorization!.replace("bearer ", "").split(".") as [string, string, string];
  const signed = { key: publicKey, dsaEncoding: "ieee-p1363" } as const;
  assert.ok(verify("SHA256", Buffer.from(`${header}.${claims}`), signed, Buffer.from(signature, "base64url")));
  return [header, claims].map((part) => JSON.parse(Buffer.from(part, "base64url").toString()));
}

test("talks to Apple the way it expects", async () => {
  const fake = await apple();
  let now = NOW;
  const apns = new Apns({ key, keyId: "KEY", teamId: "TEAM", url: fake.url, retryAfterMs: 1, clock: () => now });
  const last = () => fake.received.at(-1)!;
  try {
    assert.deepEqual(await Promise.all([apns.send("aa", notice), apns.send("bb", notice)]), ["sent", "sent"]);
    assert.equal(fake.sessions.length, 1, "messages share a connection");
    const { headers, body } = fake.received[0]!;
    assert.deepEqual(body, { aps: { alert: { title: "Hei", body: "Moi" }, sound: "default" } });
    assert.equal(headers[":method"], "POST");
    assert.equal(headers[":path"], "/3/device/aa");
    assert.equal(headers["apns-topic"], "net.muhku.vankilapako.ios");
    assert.equal(headers["apns-push-type"], "alert");
    assert.equal(headers["apns-priority"], "10");
    assert.equal(headers["apns-expiration"], String(NOW / 1000 + 60));
    assert.equal(headers["apns-collapse-id"], "reminder");
    assert.deepEqual(readToken(headers.authorization), [
      { alg: "ES256", kid: "KEY" },
      { iss: "TEAM", iat: NOW / 1000 },
    ]);

    await apns.send("aa", { ...notice, kind: "escape", quiet: true });
    assert.deepEqual(last().body, { aps: { alert: { title: "Hei", body: "Moi" } } });
    assert.equal(last().headers["apns-collapse-id"], undefined);

    now += 49 * 60_000;
    await apns.send("aa", notice);
    assert.equal(last().headers.authorization, headers.authorization);
    now += 60_000;
    await apns.send("aa", notice);
    assert.equal(readToken(last().headers.authorization)[1].iat, now / 1000);
  } finally {
    fake.stop();
  }
});

test("handles each kind of answer from Apple", async () => {
  const fake = await apple();
  const apns = new Apns({ key, keyId: "KEY", teamId: "TEAM", url: fake.url, retryAfterMs: 1, timeoutMs: 100 });
  const outcome = async (...answers: Answer[]) => {
    const before = fake.received.length;
    fake.answers.push(...answers);
    return [await apns.send("aa", notice), fake.received.length - before];
  };
  try {
    assert.deepEqual(await outcome([410, "Unregistered"]), ["gone", 1]);
    assert.deepEqual(await outcome([400, "BadDeviceToken"]), ["failed", 1]);
    assert.deepEqual(await outcome([403, "InvalidProviderToken"]), ["failed", 1]);
    assert.deepEqual(await outcome([403, "ExpiredProviderToken"]), ["sent", 2]);
    assert.deepEqual(await outcome([429, "TooManyRequests"]), ["sent", 2]);
    assert.deepEqual(await outcome([503, "Shutdown"], [500]), ["failed", 2]);
    assert.deepEqual(await outcome("cut"), ["sent", 2]);
    assert.deepEqual(await outcome("hang"), ["sent", 2]);
  } finally {
    fake.stop();
  }
  assert.equal(await apns.send("aa", notice), "failed", "Apple being down is no crash");
});

test("a bad key is reported without showing it", () => {
  const make = (value: string) => () => new Apns({ key: value, keyId: "KEY", teamId: "TEAM" });
  assert.throws(make("secret"), (error: Error) => !error.message.includes("secret"));
  const rsa = generateKeyPairSync("rsa", { modulusLength: 2048 }).privateKey.export({ type: "pkcs8", format: "pem" });
  assert.throws(make(rsa as string), /P-256/);
});

test("each phone is reached through its own platform's service", async () => {
  const sent: string[] = [];
  const sender = (name: string) => ({
    send: async (address: string, { kind }: Notice) => {
      sent.push(`${name} ${address} ${kind}`);
      return "sent" as const;
    },
  });
  const clock = { now: new Date("2026-12-30T10:00:00Z") };
  const directory = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const options = { path: join(directory, "game.db"), now: () => clock.now, deck: repeat(RED, 52), sender: sender("google") };
  try {
    const first = await startServer(options); // Apple's key is missing.
    const tokens: string[] = [];
    let code = "";
    for (const [name, platform, address] of [["Aino", "android", "a"], ["Eetu", "ios", "e"], ["Helmi", "ios", "f"]]) {
      const token = await first.newPlayer();
      await first.call("PUT", "/v1/push", { token, body: { platform, token: address } });
      const path = code ? "/v1/blocks/join" : "/v1/blocks";
      code = (await first.call("POST", path, { token, body: { name, code } })).body.block.code;
      tokens.push(token);
    }
    for (let i = 0; i < 10; i++) await first.guess(tokens[2]!, i, "red");
    await first.newsSent();
    clock.now = new Date(NOW);
    await first.remind();
    assert.deepEqual(sent.splice(0), ["google a escape", "google a reminder"]);
    await first.stop();

    const second = await startServer({ ...options, apple: sender("apple") });
    await second.remind();
    assert.deepEqual(sent.splice(0), ["apple e reminder"], "not lost while the key was missing");
    for (let i = 0; i < 10; i++) await second.guess(tokens[0]!, i, "red");
    await second.newsSent();
    assert.deepEqual(sent.sort(), ["apple e escape", "apple f escape"]);
    await second.stop();
  } finally {
    rmSync(directory, { recursive: true });
  }
});

test("a database from before iPhones is upgraded with its addresses", () => {
  const directory = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const path = join(directory, "game.db");
  const rows = () => {
    const db = new DatabaseSync(path);
    const all = db.prepare("SELECT * FROM push_addresses ORDER BY player_id").all().map((row) => Object.values(row));
    db.close();
    return all;
  };
  try {
    const old = new DatabaseSync(path);
    old.exec(`
      CREATE TABLE players (
        id INTEGER PRIMARY KEY, token_hash TEXT NOT NULL UNIQUE, escapes INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL
      ) STRICT;
      INSERT INTO players VALUES (1, 'x', 0, 'then'), (2, 'y', 3, 'then'), (3, 'z', 0, 'then');
      CREATE TABLE push_addresses (
        player_id INTEGER PRIMARY KEY REFERENCES players(id),
        platform TEXT NOT NULL CHECK (platform IN ('android')),
        token TEXT NOT NULL UNIQUE,
        created_at TEXT NOT NULL,
        reminded_on TEXT
      ) STRICT;
      INSERT INTO push_addresses VALUES (1, 'android', 'one', 'then', '2026-12-30'), (2, 'android', 'two', 'then', NULL);
    `);
    old.close();
    const kept = [[1, "android", "one", "then", "2026-12-30"], [2, "android", "two", "then", null]];
    new Store({ path }).close();
    assert.deepEqual(rows(), kept);
    const store = new Store({ path, now: () => new Date(NOW) }); // Again, now that it's upgraded.
    store.setPushAddress(3, "ios", "0a");
    store.setPushAddress(1, "ios", "0b");
    store.close();
    assert.deepEqual(rows(), [
      [1, "ios", "0b", "then", "2026-12-30"], kept[1], [3, "ios", "0a", "2026-12-30T16:00:00Z", null],
    ]);
  } finally {
    rmSync(directory, { recursive: true });
  }
});
