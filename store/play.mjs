// Publishes to Google Play. Used by the workflows android-alpha.yml and play-release.yml.
//   node store/play.mjs upload <bundle.aab>          to internal testing
//   node store/play.mjs promote <track> [version]    from internal testing; the newest unless a version code is given
// PLAY_TOKEN is an access token for the Android Publisher API.
// API: https://developers.google.com/android-publisher/api-ref/rest/v3/edits
import { readFile } from "node:fs/promises";
import { pathToFileURL } from "node:url";

const GOOGLE = "https://androidpublisher.googleapis.com";
const APP = "net.muhku.vankilapako";

export function play({ token, base = GOOGLE, log = console.log }) {
  async function call(method, path, body, prefix = "") {
    const binary = Buffer.isBuffer(body);
    const response = await fetch(`${base}${prefix}/androidpublisher/v3/applications/${APP}/edits${path}`, {
      method,
      headers: {
        authorization: `Bearer ${token}`,
        ...(body && { "content-type": binary ? "application/octet-stream" : "application/json" }),
      },
      body: binary ? body : body && JSON.stringify(body),
      signal: AbortSignal.timeout(5 * 60_000),
    });
    const text = await response.text();
    if (response.ok) return text ? JSON.parse(text) : {};
    let message = text;
    try { message = JSON.parse(text).error.message; } catch {}
    throw new Error(`Google Play answered ${response.status}: ${message}`);
  }

  /** Changes are made in an edit, and nothing happens in Google Play until it is committed. */
  async function edit(change) {
    const { id } = await call("POST", "", {});
    try {
      return await change(`/${id}`);
    } catch (error) {
      await call("DELETE", `/${id}`).catch(() => {});
      throw error;
    }
  }

  async function release(edit, track, version) {
    const set = (status) =>
      call("PUT", `${edit}/tracks/${track}`, { track, releases: [{ versionCodes: [String(version)], status }] });
    // Without this setting, a review that is under way would be cancelled and started again.
    const commit = () => call("POST", `${edit}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW`);
    await set("completed");
    try {
      await commit();
      log(`Version ${version} is released to ${track}.`);
    } catch (error) {
      // Until the app has been through its first review, Google only takes drafts.
      if (!/draft app/i.test(error.message)) throw error;
      await set("draft");
      await commit();
      log(`::warning::Version ${version} is a draft in ${track}: roll it out in the Play Console. ` +
        "Google only takes drafts until the app has been published once.");
    }
  }

  return {
    upload: (bundle) => edit(async (edit) => {
      const { versionCode } = await call("POST", `${edit}/bundles?uploadType=media`, bundle, "/upload");
      await release(edit, "internal", versionCode);
    }),
    promote: (track, version) => edit(async (edit) => {
      const { releases = [] } = await call("GET", `${edit}/tracks/internal`);
      const newest = Math.max(0, ...releases.filter((r) => r.status === "completed").flatMap((r) => r.versionCodes ?? []).map(Number));
      if (!version && !newest) throw new Error("There is no released version in internal testing.");
      await release(edit, track, version || newest);
    }),
  };
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [command, target, version] = process.argv.slice(2);
  const token = process.env.PLAY_TOKEN;
  try {
    if (!token) throw new Error("PLAY_TOKEN is not set.");
    if (version && !/^[1-9]\d*$/.test(version)) throw new Error(`Not a version code: ${version}`);
    if (command === "upload" && target) await play({ token }).upload(await readFile(target));
    else if (command === "promote" && target) await play({ token }).promote(target, version);
    else throw new Error("Usage: play.mjs upload <bundle.aab> | promote <track> [version]");
  } catch (error) {
    console.log(`::error::${error.message}`);
    process.exitCode = 1;
  }
}
