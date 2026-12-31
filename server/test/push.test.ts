import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { generateKeyPairSync, verify } from "node:crypto";
import { once } from "node:events";
import { mkdtempSync, rmSync } from "node:fs";
import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { Fcm } from "../src/fcm.ts";
import { isQuietTime, isReminderTime, reminderFor } from "../src/reminders.ts";
import type { Facts } from "../src/reminders.ts";
import type { Notice, SendResult } from "../src/sender.ts";
import { Store } from "../src/store.ts";
import { BLACK, RED, repeat, startServer } from "./helpers.ts";

type Server = Awaited<ReturnType<typeof startServer>>;
const HOUR = 3_600_000;
/** 18:00 in Helsinki, in winter. */
const SIX = new Date("2026-12-30T16:00:00Z");

const mate = (name: string, status: Facts["status"], bestStreak: number) => ({ name, status, bestStreak });
const facts = (changes: Partial<Facts> = {}): Facts => ({
  status: "not_started",
  lastPlayed: "2026-12-29",
  notificationsSince: new Date("2026-12-01T10:00:00Z"),
  mates: [mate("Eetu", "playing", 1)],
  ...changes,
});
const title = (changes: Partial<Facts>, now = SIX) => reminderFor(facts(changes), now)?.title ?? null;

test("each reminder has its agreed wording", () => {
  assert.deepEqual(reminderFor(facts(), SIX), {
    title: "Vartija odottaa",
    text: "Päivän pakka on jakamatta. Uskallatko yrittää pakoa?",
  });
  assert.deepEqual(reminderFor(facts({ mates: [mate("Aino", "out", 7)] }), SIX), {
    title: "Aino johtaa",
    text: "Paras putki tänään on 7. Vartija odottaa sinua.",
  });
  assert.deepEqual(reminderFor(facts({ mates: [mate("Aino", "escaped", 10)] }), SIX), {
    title: "Aino on jo vapaa",
    text: "Karkaatko sinäkin tänään?",
  });
});

test("the first message that applies is used", () => {
  const mates = [mate("Eetu", "playing", 5), mate("Aino", "escaped", 10), mate("Helmi", "escaped", 10)];
  assert.equal(title({ mates }), "Aino on jo vapaa");
  assert.equal(title({ mates: [mate("Eetu", "out", 5), mate("Aino", "out", 5)] }), "Eetu johtaa");
  assert.equal(title({ mates: [mate("Eetu", "out", 2)] }), "Vartija odottaa");
});

test("no reminder unless a cell mate has tried and the player hasn't", () => {
  assert.equal(title({ mates: [] }), null);
  assert.equal(title({ mates: [mate("Eetu", "not_started", 0)] }), null);
  assert.equal(title({ mates: [mate("Eetu", "not_started", 0), mate("Aino", "playing", 0)] }), "Vartija odottaa");
  assert.equal(title({ status: "playing", mates: [mate("Aino", "escaped", 10)] }), null);
});

test("no reminder for finished or idle players, or right after turning them on", () => {
  assert.equal(title({ status: "escaped" }), null);
  assert.equal(title({ status: "out" }), null);
  assert.equal(title({ lastPlayed: "2026-12-24" }), "Vartija odottaa");
  assert.equal(title({ lastPlayed: "2026-12-23" }), null);
  assert.equal(title({ lastPlayed: "2026-12-01", notificationsSince: new Date("2026-12-24T10:00:00Z") }), "Vartija odottaa");
  assert.equal(title({ lastPlayed: null, notificationsSince: new Date("2026-12-23T10:00:00Z") }), null);
  assert.equal(title({ notificationsSince: new Date("2026-12-30T15:59:00Z") }), "Vartija odottaa");
  assert.equal(title({ notificationsSince: SIX }, new Date(SIX.getTime() + HOUR)), null);
});

test("18:00 and the night follow Helsinki in summer and winter", () => {
  const at = (time: string) => isReminderTime(new Date(time));
  assert.deepEqual(["2026-12-30T15:59:59Z", "2026-12-30T16:00:00Z", "2026-12-30T18:59:59Z", "2026-12-30T19:00:00Z"].map(at), [false, true, true, false]);
  assert.deepEqual(["2026-07-01T14:59:59Z", "2026-07-01T15:00:00Z", "2026-07-01T18:00:00Z"].map(at), [false, true, false]);
  const quiet = (time: string) => isQuietTime(new Date(time));
  assert.deepEqual(["2026-12-30T19:59:59Z", "2026-12-30T20:00:00Z", "2026-12-31T05:59:59Z", "2026-12-31T06:00:00Z"].map(quiet), [false, true, true, false]);
});

async function freePort(): Promise<number> {
  const probe = createServer().listen(0, "127.0.0.1");
  await once(probe, "listening");
  const { port } = probe.address() as AddressInfo;
  await new Promise((resolve) => probe.close(resolve));
  return port;
}

class FakeSender {
  sent: { address: string; notice: Notice }[] = [];
  results = new Map<string, SendResult>();
  async send(address: string, notice: Notice): Promise<SendResult> {
    this.sent.push({ address, notice });
    return this.results.get(address) ?? "sent";
  }
  take() {
    const titles = this.sent.map(({ address, notice }) => `${address}: ${notice.title}`).sort();
    this.sent = [];
    return titles;
  }
}

const turnOn = (s: Server, token: string, address: string) =>
  s.call("PUT", "/v1/push", { token, body: { platform: "android", token: address } });

async function pushTest(name: string, run: (s: Server, sender: FakeSender, clock: { now: Date }) => Promise<void>) {
  test(name, async () => {
    const clock = { now: new Date("2026-12-30T10:00:00Z") };
    const sender = new FakeSender();
    const s = await startServer({ sender, now: () => clock.now, deck: [BLACK, ...repeat(RED, 51)] });
    try {
      await run(s, sender, clock);
    } finally {
      await s.stop();
    }
  });
}

/** A block with these members, whose addresses are their names without dots. */
async function block(s: Server, ...names: string[]) {
  const tokens: string[] = [];
  let code = "";
  for (const name of names) {
    const token = await s.newPlayer();
    await turnOn(s, token, name.replaceAll("ä", "a").replaceAll("ö", "o"));
    const { body } = code
      ? await s.call("POST", "/v1/blocks/join", { token, body: { code, name } })
      : await s.call("POST", "/v1/blocks", { token, body: { name } });
    code = body.block.code;
    tokens.push(token);
  }
  return tokens as [string, string, string];
}

async function escape(s: Server, token: string, date?: string) {
  for (let i = 0; i < 11; i++) await s.guess(token, i, "red", date);
  await s.newsSent();
}

pushTest("reminds once a day, from 18:00", async (s, sender, clock) => {
  const [aino, vaino] = await block(s, "Aino", "Väinö", "Helmi");
  const loner = await s.newPlayer();
  await turnOn(s, loner, "loner");
  await s.guess(vaino, 0, "red");
  await s.remind();
  assert.deepEqual(sender.take(), [], "too early");
  clock.now = SIX;
  await s.remind();
  assert.deepEqual(sender.sent[0]!.notice, {
    kind: "reminder",
    title: "Vartija odottaa",
    text: "Päivän pakka on jakamatta. Uskallatko yrittää pakoa?",
    quiet: false,
    secondsToLive: 6 * 3600,
  });
  assert.deepEqual(sender.take(), ["Aino: Vartija odottaa", "Helmi: Vartija odottaa"]);
  await turnOn(s, aino, "Aino-2"); // Registering again doesn't bring another.
  await s.remind();
  assert.deepEqual(sender.take(), []);
  clock.now = new Date(SIX.getTime() + 24 * HOUR);
  await s.remind();
  assert.deepEqual(sender.take(), [], "nobody has tried yet");
  await s.guess(aino, 0, "red", "2026-12-31");
  await s.remind();
  assert.deepEqual(sender.take(), ["Helmi: Vartija odottaa", "Vaino: Vartija odottaa"]);
});

pushTest("tells the block about an escape, once", async (s, sender) => {
  const [aino, vaino] = await block(s, "Aino", "Väinö", "Helmi");
  const outsider = await s.newPlayer();
  await turnOn(s, outsider, "outsider");
  await escape(s, vaino);
  const [first] = sender.sent;
  const { name } = (await s.call("GET", "/v1/block", { token: aino })).body.block;
  assert.deepEqual(first!.notice, {
    kind: "escape",
    title: "Hälytys! Vanki karussa!",
    text: `Väinö karkasi selliosastolta ${name}.`,
    quiet: false,
    secondsToLive: 12 * 3600,
  });
  assert.deepEqual(sender.take(), ["Aino: Hälytys! Vanki karussa!", "Helmi: Hälytys! Vanki karussa!"]);
  await s.guess(vaino, 10, "red");
  await s.newsSent();
  await escape(s, outsider);
  assert.deepEqual(sender.take(), []);
});

pushTest("night news is silent, and reminders name the escaped", async (s, sender, clock) => {
  const [aino, , helmi] = await block(s, "Aino", "Väinö", "Helmi");
  await escape(s, helmi);
  sender.take();
  clock.now = SIX;
  await s.remind();
  assert.deepEqual(sender.take(), ["Aino: Helmi on jo vapaa", "Vaino: Helmi on jo vapaa"]);
  clock.now = new Date("2026-12-30T21:30:00Z");
  await escape(s, aino);
  assert.equal(sender.sent.length, 2, "those who have finished hear it too");
  assert.ok(sender.sent.every(({ notice }) => notice.quiet && notice.secondsToLive === 1800));
});

pushTest("turning off, moved and dead addresses", async (s, sender, clock) => {
  const [aino, vaino, helmi] = await block(s, "Aino", "Väinö", "Helmi");
  const day = async (n: number, date: string) => {
    clock.now = new Date(SIX.getTime() + n * 24 * HOUR);
    await s.guess(helmi, 0, "red", date);
    await s.remind();
    return sender.take();
  };
  assert.deepEqual((await turnOn(s, aino, "phone")).body, { on: true });
  await turnOn(s, vaino, "phone"); // The same phone, now with another player.
  assert.deepEqual(await day(0, "2026-12-30"), ["phone: Vartija odottaa"]);
  sender.results.set("phone", "gone");
  assert.equal((await day(1, "2026-12-31")).length, 1);
  assert.deepEqual(await day(2, "2027-01-01"), []);

  await turnOn(s, aino, "tablet");
  for (let i = 0; i < 2; i++) {
    const off = await s.call("DELETE", "/v1/push", { token: aino });
    assert.deepEqual([off.status, off.body], [200, { on: false }]);
  }
  assert.deepEqual(await day(3, "2027-01-02"), []);
});

pushTest("checks the address", async (s) => {
  const token = await s.newPlayer();
  const put = async (body: unknown, as?: string) => (await s.call("PUT", "/v1/push", { token: as, body })).status;
  assert.equal(await put({ platform: "android", token: "x".repeat(4096) }, token), 200);
  assert.equal(await put({ platform: "android", token: "x".repeat(4097) }, token), 400);
  assert.equal(await put({ platform: "android", token: "" }, token), 400);
  assert.equal(await put({ platform: "ios", token: "0aF9" }, token), 200);
  assert.equal(await put({ platform: "ios", token: "../x" }, token), 400);
  assert.equal(await put({ platform: "ios", token: "" }, token), 400);
  assert.equal(await put({ platform: "windows", token: "0a" }, token), 400);
  assert.equal(await put({ platform: "android", token: "x" }), 401);
});

test("a restart doesn't repeat reminders", async () => {
  const directory = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const sender = new FakeSender();
  const clock = { now: new Date("2026-12-30T10:00:00Z") };
  const options = { path: join(directory, "game.db"), sender, now: () => clock.now };
  try {
    const first = await startServer(options);
    const [, vaino] = await block(first, "Aino", "Väinö");
    await first.guess(vaino, 0, "red");
    clock.now = SIX;
    await first.remind();
    await first.stop();
    const second = await startServer(options);
    await second.remind();
    await second.stop();
    assert.equal(sender.sent.length, 1);
  } finally {
    rmSync(directory, { recursive: true });
  }
});

test("stopping the server waits for news being sent", async () => {
  const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  let sent = 0;
  let signingIn = () => {};
  const started = new Promise<void>((resolve) => (signingIn = resolve));
  const google = createServer((req, res) => {
    req.resume();
    if (req.url !== "/token") {
      if (req.method === "POST") sent++; // Other programs on the computer may look at open ports.
      return void res.end("{}");
    }
    signingIn();
    setTimeout(() => res.end(JSON.stringify({ access_token: "access", expires_in: 3600 })), 500);
  });
  await new Promise<void>((resolve) => google.listen(0, "127.0.0.1", resolve));
  const url = `http://127.0.0.1:${(google.address() as AddressInfo).port}`;
  const serviceAccount = JSON.stringify({
    project_id: "vankilapako",
    client_email: "robot@example.com",
    private_key: privateKey.export({ type: "pkcs8", format: "pem" }),
    token_uri: `${url}/token`,
  });
  const directory = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const path = join(directory, "game.db");
  // The escape is played here up to the last card, and that one by the real server process.
  const store = new Store({ path, dealDeck: () => repeat(RED, 52) });
  const [aino, vaino] = [store.createPlayer(), store.createPlayer()];
  const [ainoId, vainoId] = [store.findPlayer(aino)!, store.findPlayer(vaino)!];
  const block = store.createBlock(ainoId, "Aino");
  assert.ok(typeof block === "object");
  store.joinBlock(vainoId, block.code, "Väinö");
  store.setPushAddress(vainoId, "android", "phone");
  const { date } = store.today(ainoId);
  for (let index = 0; index < 9; index++) store.guess(ainoId, { date, index, color: "red" });
  store.close();

  const port = await freePort();
  const main = spawn(process.execPath, [fileURLToPath(new URL("../src/main.ts", import.meta.url))], {
    env: {
      ...process.env,
      NODE_ENV: "test",
      PORT: String(port),
      DB_PATH: path,
      FCM_URL: url,
      FCM_SERVICE_ACCOUNT_BASE64: Buffer.from(serviceAccount).toString("base64"),
    },
    stdio: ["ignore", "pipe", "inherit"],
  });
  const exited = once(main, "exit");
  try {
    for await (const line of createInterface({ input: main.stdout! })) if (line.includes("listening")) break;
    const res = await fetch(`http://127.0.0.1:${port}/v1/guess`, {
      method: "POST",
      headers: { authorization: `Bearer ${aino}` },
      body: JSON.stringify({ date, index: 9, color: "red" }),
    });
    assert.equal(((await res.json()) as any).state.status, "escaped");
    await started;
    main.kill("SIGTERM");
    assert.deepEqual(await exited, [0, null]);
    assert.equal(sent, 1);
  } finally {
    main.kill("SIGKILL");
    google.closeAllConnections();
    google.close();
    rmSync(directory, { recursive: true });
  }
});

test("talks to Google the way it expects", async () => {
  const { publicKey, privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  let signIns = 0;
  const messages: { authorization?: string; url?: string; body: any }[] = [];
  const answers: [number, unknown][] = [];
  const google = createServer(async (req, res) => {
    let body = "";
    for await (const chunk of req) body += chunk;
    if (req.url === "/token") {
      signIns++;
      const jwt = new URLSearchParams(body).get("assertion")!;
      const [header, claims, signature] = jwt.split(".") as [string, string, string];
      assert.ok(verify("RSA-SHA256", Buffer.from(`${header}.${claims}`), publicKey, Buffer.from(signature, "base64url")));
      const read = JSON.parse(Buffer.from(claims, "base64url").toString());
      assert.equal(read.iss, "robot@example.com");
      assert.equal(read.scope, "https://www.googleapis.com/auth/firebase.messaging");
      return void res.end(JSON.stringify({ access_token: `access-${signIns}`, expires_in: 3600 }));
    }
    messages.push({ authorization: req.headers.authorization, url: req.url, body: JSON.parse(body) });
    const [status, answer] = answers.shift() ?? [200, { name: "sent" }];
    res.writeHead(status).end(JSON.stringify(answer));
  });
  await new Promise<void>((resolve) => google.listen(0, "127.0.0.1", resolve));
  const url = `http://127.0.0.1:${(google.address() as AddressInfo).port}`;
  const serviceAccount = JSON.stringify({
    project_id: "vankilapako",
    client_email: "robot@example.com",
    private_key: privateKey.export({ type: "pkcs8", format: "pem" }),
    token_uri: `${url}/token`,
  });
  const fcm = new Fcm({ serviceAccount, url, retryAfterMs: 1 });
  const notice: Notice = { kind: "escape", title: "Hei", text: "Moi", quiet: true, secondsToLive: 60 };
  try {
    assert.deepEqual(await Promise.all([fcm.send("a", notice), fcm.send("b", notice)]), ["sent", "sent"]);
    assert.equal(signIns, 1);
    assert.equal(messages[0]!.url, "/v1/projects/vankilapako/messages:send");
    assert.equal(messages[0]!.authorization, "Bearer access-1");
    assert.deepEqual(messages[0]!.body, {
      message: { token: "a", data: { kind: "escape", title: "Hei", text: "Moi", quiet: "true" }, android: { priority: "HIGH", ttl: "60s" } },
    });
    answers.push([404, { error: { status: "NOT_FOUND", details: [{ errorCode: "UNREGISTERED" }] } }]);
    assert.equal(await fcm.send("a", notice), "gone");
    answers.push([503, {}]);
    assert.equal(await fcm.send("a", notice), "sent");
    answers.push([503, {}], [500, {}]);
    assert.equal(await fcm.send("a", notice), "failed");
    answers.push([401, {}]);
    assert.equal(await fcm.send("a", notice), "sent");
    assert.equal(messages.at(-1)!.authorization, "Bearer access-2");
    const before = messages.length;
    answers.push([400, { error: { status: "INVALID_ARGUMENT" } }]);
    assert.equal(await fcm.send("a", notice), "failed");
    assert.equal(messages.length, before + 1, "a refusal isn't tried again");
  } finally {
    google.closeAllConnections();
    google.close();
  }
  assert.equal(await fcm.send("a", notice), "failed", "Google being down is no crash");
  assert.throws(() => new Fcm({ serviceAccount: "secret{" }), (error: Error) => !error.message.includes("secret{"));
});
