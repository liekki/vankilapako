import assert from "node:assert/strict";
import { createServer } from "node:http";
import { test } from "node:test";
import { play } from "./play.mjs";

/** A stand-in for Google Play. `refuse` returns an error message for a request, or nothing. */
async function fake(t, { internal = [], refuse = () => undefined } = {}) {
  const calls = [];
  const tracks = {};
  const server = createServer(async (req, res) => {
    const chunks = [];
    for await (const chunk of req) chunks.push(chunk);
    const body = Buffer.concat(chunks);
    const path = req.url.replace("/androidpublisher/v3/applications/net.muhku.vankilapako/edits", "");
    const call = `${req.method} ${path}`;
    calls.push(call);
    assert.equal(req.headers.authorization, "Bearer pass");
    const update = path.match(/^\/e1\/tracks\/(\w+)$/);
    if (req.method === "PUT") tracks[update[1]] = JSON.parse(body).releases;
    const message = refuse(call, tracks);
    if (message) return res.writeHead(403).end(JSON.stringify({ error: { message } }));
    if (call === "POST ") return res.end('{"id":"e1"}');
    if (path.startsWith("/upload")) return res.end(JSON.stringify({ versionCode: Number(body.toString()) }));
    if (req.method === "GET") return res.end(JSON.stringify({ track: "internal", releases: internal }));
    res.end(req.method === "DELETE" ? "" : "{}");
  });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  t.after(() => server.close());
  const lines = [];
  const api = play({ token: "pass", base: `http://127.0.0.1:${server.address().port}`, log: (line) => lines.push(line) });
  return { api, calls, tracks, lines };
}

const COMMIT = "POST /e1:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW";

test("a bundle goes to internal testing", async (t) => {
  const { api, calls, tracks } = await fake(t);
  await api.upload(Buffer.from("12"));
  assert.deepEqual(calls, ["POST ", "POST /upload/e1/bundles?uploadType=media", "PUT /e1/tracks/internal", COMMIT]);
  assert.deepEqual(tracks.internal, [{ versionCodes: ["12"], status: "completed" }]);
});

test("the newest released version is promoted", async (t) => {
  const internal = [
    { status: "completed", versionCodes: ["9"] },
    { status: "completed", versionCodes: ["10"] },
    { status: "draft", versionCodes: ["11"] },
  ];
  const { api, tracks } = await fake(t, { internal });
  await api.promote("alpha");
  assert.deepEqual(tracks, { alpha: [{ versionCodes: ["10"], status: "completed" }] });
});

test("a chosen version is promoted", async (t) => {
  const { api, tracks } = await fake(t, { internal: [{ status: "completed", versionCodes: ["10"] }] });
  await api.promote("production", "8");
  assert.deepEqual(tracks.production, [{ versionCodes: ["8"], status: "completed" }]);
});

test("nothing is promoted from an empty track", async (t) => {
  const { api, calls } = await fake(t);
  await assert.rejects(api.promote("alpha"), /no released version/);
  assert.equal(calls.at(-1), "DELETE /e1");
});

test("an app that hasn't been published yet gets a draft", async (t) => {
  const { api, tracks, lines } = await fake(t, {
    refuse: (call, tracks) => call === COMMIT && tracks.internal[0].status !== "draft"
      ? "Only releases with status draft may be created on draft app." : undefined,
  });
  await api.upload(Buffer.from("12"));
  assert.equal(tracks.internal[0].status, "draft");
  assert.match(lines[0], /^::warning::Version 12 is a draft/);
});

test("a refusal, such as a review under way, is reported and the edit dropped", async (t) => {
  const { api, calls } = await fake(t, { refuse: (call) => call === COMMIT ? "Changes are in review." : undefined });
  await assert.rejects(api.upload(Buffer.from("12")), /403: Changes are in review\./);
  assert.equal(calls.filter((call) => call === COMMIT).length, 1);
  assert.equal(calls.at(-1), "DELETE /e1");
});
