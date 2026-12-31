// Draws the app icon for both apps. Run: node shared/tools/build-icon.mjs
import { mkdirSync, writeFileSync } from "node:fs";
import { crc32, deflateSync } from "node:zlib";

const colors = {
  ".": "#3a3034", n: "#34508c", d: "#22335f", g: "#f0b93a", k: "#1b1a24", s: "#e8a37c", o: "#c97f5e",
  w: "#f4efe1", r: "#dd7a62", h: "#6b3a22", m: "#5c1f2a", b: "#8b98aa", e: "#5a6578",
};
const jailor = [
  "................",
  "...nnnnnnnnnn...",
  "..nnnnnggnnnnn..",
  "..nnnnnggnnnnn..",
  "...dddddddddd...",
  "..kkkkkkkkkkkk..",
  "...ssssssssss...",
  "...shhhsshhhs...",
  "..sswksssswkss..",
  "..ssssrrrrssss..",
  "...sssrrrrsss...",
  "..hhhhhhhhhhhh..",
  "..hhshhhhhhshh..",
  "...ssmmmmmmss...",
  "...ssssssssss...",
  ".nnnnnwrrwnnnnn.",
];

/** The bars leave both eyes visible, and continue past the edges of the drawing. */
function pixel(x, y) {
  if (x === 1 || x === 7 || x === 13) return "b";
  if (x === 2 || x === 8 || x === 14) return "e";
  return jailor[y]?.[x] ?? ".";
}

/** `inset` is the empty border, in art pixels, around the 16 x 16 drawing. `alpha` adds a fully opaque channel. */
function png(size, inset = 0, alpha = false) {
  const bytes = alpha ? 4 : 3;
  const scale = size / (16 + inset * 2);
  const rows = [];
  for (let y = 0; y < size; y++) {
    const row = Buffer.alloc(1 + size * bytes, 255);
    for (let x = 0; x < size; x++) {
      const [ax, ay] = [Math.floor(x / scale - inset), Math.floor(y / scale - inset)];
      const hex = colors[pixel(ax, ay)];
      row.writeUIntBE(parseInt(hex.slice(1), 16), 1 + x * bytes, 3);
    }
    row[0] = 0; // No filter
    rows.push(row);
  }
  const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type), data]);
    const out = Buffer.alloc(body.length + 8);
    out.writeUInt32BE(data.length, 0);
    body.copy(out, 4);
    out.writeUInt32BE(crc32(body), body.length + 4);
    return out;
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(size, 0);
  header.writeUInt32BE(size, 4);
  header.set([8, alpha ? 6 : 2, 0, 0, 0], 8);
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    chunk("IHDR", header), chunk("IDAT", deflateSync(Buffer.concat(rows))), chunk("IEND", Buffer.alloc(0)),
  ]);
}

const root = new URL("../../", import.meta.url);
const ios = new URL("ios/App/Assets.xcassets/AppIcon.appiconset/", root);
mkdirSync(ios, { recursive: true });
writeFileSync(new URL("icon.png", ios), png(1024));
writeFileSync(new URL("Contents.json", ios), JSON.stringify({
  images: [{ filename: "icon.png", idiom: "universal", platform: "ios", size: "1024x1024" }],
  info: { author: "xcode", version: 1 },
}, null, 2) + "\n");
// Android crops icons to different shapes, so its drawing sits inside the safe middle area.
const android = new URL("android/app/src/main/res/drawable-nodpi/", root);
mkdirSync(android, { recursive: true });
writeFileSync(new URL("icon_foreground.png", android), png(416, 5));
// Google Play wants 512 pixels and an alpha channel.
writeFileSync(new URL("store/icon.png", root), png(512, 0, true));
