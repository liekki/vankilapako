// Writes every file in shared/assets. Run: node shared/tools/build-assets.mjs
//
// A model is a list of parts. Each part has a pivot (in its parent's space, in voxels) and boxes
// around that pivot. Later boxes overwrite earlier ones. +x is right, +y up, +z towards the player.
// "glow" parts ignore lighting. "hidden" parts start invisible.
import { writeFileSync } from "node:fs";

const out = new URL("../assets/", import.meta.url);
const write = (name, value) => writeFileSync(new URL(`${name}.json`, out), JSON.stringify(value) + "\n");
const box = (color, from, size) => ({ color, from, size });
const part = (name, pivot, boxes, extra = {}) => ({ name, pivot, boxes, ...extra });

const palette = Object.entries({
  skin: "#e8a37c", skinDark: "#c97f5e", skinLight: "#f2b793", nail: "#ffdcc4", nose: "#dd7a62", white: "#f4efe1", ink: "#1b1a24",
  navy: "#34508c", navyDark: "#22335f", black: "#23232e", gold: "#f0b93a", goldDark: "#b9822a",
  hair: "#6b3a22", hairDark: "#4a2717", tie: "#a33038", sweat: "#7fd6f5", mouth: "#5c1f2a",
  steel: "#7c8798", steelDark: "#525c6e", rust: "#93624a",
  brickA: "#80685f", brickB: "#755c55", brickC: "#8c7468", mortar: "#4d4346",
  stoneA: "#6a6a75", stoneB: "#5d5d69", plaster: "#667370", plasterDark: "#4c5856",
  wood: "#8c5a34", woodDark: "#6b4226", lampShade: "#2f6b57", bulb: "#fff0b0",
  sky: "#8fd8ff", skyLow: "#c9efff", sun: "#ffe36b", cloud: "#ffffff", grass: "#79c653", grassDark: "#58a344",
  spark: "#ffe08a", ember: "#ff7a2e", halo: "#ffc23d", bolt: "#e6f4ff", boltEdge: "#8fbcff",
}).map(([name, hex]) => ({ name, hex }));

// --- Jailor -----------------------------------------------------------------
const jailor = {
  unit: 0.045,
  parts: [
    part("legs", [0, 0, 0], [
      box("navyDark", [-8, 0, -4], [7, 14, 8]), box("navyDark", [1, 0, -4], [7, 14, 8]),
      box("black", [-8, 0, -4], [7, 3, 11]), box("black", [1, 0, -4], [7, 3, 11]),
    ]),
    part("body", [0, 14, 0], [
      box("navy", [-9, 0, -5], [18, 12, 10]), box("navy", [-8, 1, 5], [16, 8, 2]),
      box("navy", [-11, 5, -4], [22, 6, 8]),
      box("black", [-9, 0, -5], [18, 2, 10]), box("black", [-8, 1, 5], [16, 1, 2]),
      box("gold", [-2, 0, 5], [4, 3, 2]), box("black", [-1, 1, 6], [2, 1, 1]),
      box("white", [-3, 9, 4], [6, 3, 1]), box("tie", [-1, 9, 4], [2, 3, 1]),
      box("gold", [-1, 7, 6], [1, 1, 1]), box("gold", [-1, 4, 6], [1, 1, 1]),
      box("gold", [5, 9, 4], [2, 2, 1]), box("goldDark", [5, 8, 6], [2, 1, 1]),
      box("gold", [-11, 11, -3], [4, 1, 6]), box("gold", [7, 11, -3], [4, 1, 6]),
    ]),
    part("restingArm", [11, 10, 0], [
      box("navy", [0, -10, -3], [5, 11, 6]), box("gold", [0, -9, -3], [5, 1, 6]),
      box("skin", [0, -14, -3], [5, 4, 6]), box("skinDark", [2, -14, 2], [1, 2, 1]),
    ], { parent: "body" }),
    // The upper arm of the hand that holds the deck. The forearm is the "arm" model.
    part("reachingArm", [-11, 10, 0], [
      box("navy", [-5, -7, -3], [5, 8, 6]),
    ], { parent: "body" }),
    part("keys", [8, 0, 6], [
      box("gold", [-1, -4, 0], [4, 4, 1]), box("goldDark", [0, -4, 0], [1, 1, 1]),
      box("steel", [-1, -9, 0], [1, 5, 1]), box("steel", [0, -9, 0], [1, 1, 1]), box("steel", [0, -7, 0], [1, 1, 1]),
      box("gold", [2, -8, 0], [1, 4, 1]), box("gold", [3, -8, 0], [1, 1, 1]),
    ], { parent: "body" }),
    part("head", [0, 12, 0], [
      box("skinDark", [-4, 0, -3], [8, 1, 6]), box("skin", [-7, 1, -6], [14, 12, 12]),
      box("hairDark", [-7, 6, -6], [14, 7, 5]), box("hairDark", [-7, 7, -1], [14, 5, 2]),
      box("skin", [-8, 5, -1], [1, 4, 3]), box("skin", [7, 5, -1], [1, 4, 3]),
      box("white", [-5, 8, 5], [4, 2, 1]), box("white", [1, 8, 5], [4, 2, 1]),
      box("skinDark", [-5, 7, 5], [4, 1, 1]), box("skinDark", [1, 7, 5], [4, 1, 1]),
      box("nose", [-2, 6, 6], [4, 2, 2]), box("nose", [-1, 8, 6], [2, 1, 1]),
      box("skinDark", [-3, 1, 5], [6, 1, 1]),
    ], { parent: "body" }),
    part("pupils", [0, 8, 5.2], [box("ink", [-4, 0, 0], [2, 2, 1]), box("ink", [2, 0, 0], [2, 2, 1])], { parent: "head" }),
    part("eyelids", [0, 8.05, 5.3], [box("skinDark", [-5, 0, 0], [4, 2, 1]), box("skinDark", [1, 0, 0], [4, 2, 1])],
      { parent: "head", hidden: true }),
    part("browLeft", [-3, 11, 5.5], [box("hair", [-3, 0, 0], [5, 1, 1])], { parent: "head" }),
    part("browRight", [3, 11, 5.5], [box("hair", [-2, 0, 0], [5, 1, 1])], { parent: "head" }),
    part("moustache", [0, 4, 6], [
      box("hair", [-6, 0, 0], [12, 2, 2]), box("hairDark", [-6, 0, 0], [12, 1, 2]),
      box("hair", [-8, 1, 0], [2, 2, 2]), box("hair", [6, 1, 0], [2, 2, 2]),
    ], { parent: "head" }),
    part("mouthNeutral", [0, 2, 5.2], [box("mouth", [-2, 0, 0], [4, 1, 1])], { parent: "head" }),
    part("mouthSmug", [0, 2, 5.2], [
      box("white", [-4, 0, 0], [8, 2, 1]), box("mouth", [-4, 0, 0], [8, 1, 1]),
    ], { parent: "head", hidden: true }),
    part("mouthWorried", [0, 1.1, 5.3], [box("mouth", [-2, 0, 0], [4, 3, 1]), box("white", [-2, 2, 0], [4, 1, 1])],
      { parent: "head", hidden: true }),
    part("sweat", [0.1, 9.05, 6.15], [
      box("sweat", [-7, 0, 0], [1, 2, 1]), box("sweat", [6, -3, 0], [1, 2, 1]), box("sweat", [5, 2, 0], [1, 1, 1]),
    ], { parent: "head", hidden: true }),
    part("cap", [0, 13, 0], [
      box("navyDark", [-8, 0, -7], [16, 2, 14]), box("black", [-7, 0, 7], [14, 1, 3]),
      box("navy", [-8, 2, -7], [16, 2, 15]), box("navy", [-9, 4, -8], [18, 2, 17]),
      box("gold", [-2, 2, 8], [4, 3, 1]), box("goldDark", [-1, 3, 8], [2, 1, 1]),
    ], { parent: "head" }),
  ],
};

// The forearm reaches along +z from the elbow to the wrist.
const arm = {
  unit: 0.045,
  parts: [part("arm", [0, 0, 0], [
    box("navy", [-3, -3, -2], [6, 6, 20]), box("gold", [-3, -3, 15], [6, 6, 1]),
    box("white", [-2, -2, 18], [4, 4, 1]), box("skin", [-2, -2, 19], [4, 4, 3]),
  ])],
};

// An open hand, palm up. The deck lies on it, with its back at z = 0 and its top towards +y (the wrist).
// The fingers point along -y, towards the player. Only the fingertips and thumb rise above z = 0, by one
// voxel and outside the deck, so that nothing is in the way of a card being pulled off.
function finger(x, length) {
  const base = -6;
  const tip = base - length;
  return [
    box("skin", [x, tip + 3, -5], [4, length - 3, 5]), // up to the last joint
    box("skinDark", [x, tip + 7, -1], [4, 1, 1]), // creases
    box("skinDark", [x, base - 1, -1], [4, 1, 1]),
    box("skin", [x, tip + 1, -5], [4, 3, 6]), box("skin", [x + 1, tip, -4], [2, 1, 5]), // the tip curls up
    box("skinLight", [x + 1, tip + 2, 0], [2, 2, 1]),
    box("nail", [x + 1, tip, -2], [2, 1, 3]),
  ];
}
const hand = {
  unit: 0.015,
  parts: [part("hand", [0, 0, 0], [
    box("skin", [-9, -7, -6], [19, 17, 6]), box("skin", [-8, 10, -6], [16, 2, 6]), box("skin", [-6, 12, -6], [12, 5, 6]),
    box("skin", [-10, -5, -5], [1, 13, 4]), box("skin", [10, -5, -5], [1, 13, 4]),
    box("skinLight", [-9, -2, -1], [3, 9, 1]), box("skinLight", [8, 0, -1], [2, 7, 1]), // the pads of the palm
    ...finger(-9, 10), ...finger(-4, 12), ...finger(1, 11), ...finger(6, 8),
    // The thumb, out to the side.
    box("skin", [-13, 0, -5], [4, 7, 5]), box("skin", [-16, -3, -5], [5, 7, 5]), box("skin", [-18, -6, -5], [5, 6, 6]),
    box("skin", [-18, -7, -4], [4, 1, 5]), box("skinDark", [-14, -1, -1], [1, 3, 1]),
    box("skinLight", [-17, -5, 0], [3, 3, 1]), box("nail", [-18, -7, -2], [3, 1, 3]),
  ])],
};

// --- Cell -------------------------------------------------------------------
const bar = (x, y, height) => box("steel", [x, y, 0], [2, height, 2]);
const doorBars = [-11, -6, 4, 9];
// The hinge is on the left edge, so x is shifted by half the door's width.
const door = {
  unit: 0.05,
  parts: [part("door", [0, 0, 0], [
    ...doorBars.flatMap((x) => [bar(x, 0, 14), bar(x, 41, 7)]), bar(-12, 14, 28), bar(10, 14, 28),
    box("steelDark", [-16, 0, 0], [2, 50, 2]), box("steelDark", [14, 0, 0], [2, 50, 2]),
    box("steelDark", [-16, 0, 0], [32, 2, 2]), box("steelDark", [-16, 48, 0], [32, 2, 2]),
    box("steelDark", [-9, 13, 0], [18, 2, 2]), box("steelDark", [-9, 40, 0], [18, 2, 2]),
    box("steelDark", [-9, 13, 0], [2, 29, 2]), box("steelDark", [7, 13, 0], [2, 29, 2]),
    box("steelDark", [-8, 13, 2], [16, 1, 9]), box("rust", [-8, 13, 10], [16, 1, 1]),
    box("gold", [11, 22, -1], [4, 5, 4]), box("ink", [12, 23, 2], [2, 3, 1]),
  ].map((b) => ({ ...b, from: [b.from[0] + 16, b.from[1], b.from[2]] })))],
};
const bars = {
  unit: 0.05,
  parts: [part("bars", [0, 0, 0], [
    ...[-36, -31, -26, -21, 19, 24, 29, 34].map((x) => bar(x, 0, 56)),
    box("steelDark", [-18, 0, 0], [2, 56, 2]), box("steelDark", [16, 0, 0], [2, 56, 2]),
    ...[-36, 16].flatMap((x) => [0, 14, 28, 48].map((y) => box("steelDark", [x, y, 0], [20, 2, 2]))),
    box("steelDark", [-18, 50, 0], [36, 2, 2]),
    ...[-14, -9, -4, 1, 6, 11].map((x) => bar(x, 52, 4)),
  ])],
};

const EXIT = { left: -11, right: 11, top: 44 };
function bricks() {
  const boxes = [];
  const add = (left, right, y) => {
    if (right <= left) return;
    const color = ["brickA", "brickB", "brickA", "brickC"][Math.abs(left * 7 + y * 5) % 4];
    boxes.push(box(color, [left, y, 0], [right - left, 4, 1]));
  };
  for (let row = 0; row * 5 < 56; row++) {
    const y = row * 5;
    for (let x = row % 2 ? -42 : -36; x < 36; x += 12) {
      const left = Math.max(x, -36);
      const right = Math.min(x + 11, 36);
      if (y >= EXIT.top) add(left, right, y);
      else {
        add(left, Math.min(right, EXIT.left - 2), y);
        add(Math.max(left, EXIT.right + 2), right, y);
      }
    }
  }
  return boxes;
}
const backWall = {
  unit: 0.05,
  parts: [part("wall", [0, 0, 0], [
    box("mortar", [-36, 0, 0], [EXIT.left + 36, 56, 1]), box("mortar", [EXIT.right, 0, 0], [36 - EXIT.right, 56, 1]),
    box("mortar", [EXIT.left, EXIT.top, 0], [EXIT.right - EXIT.left, 12, 1]),
    ...bricks(),
    box("steelDark", [EXIT.left - 2, 0, 0], [2, EXIT.top + 2, 2]), box("steelDark", [EXIT.right, 0, 0], [2, EXIT.top + 2, 2]),
    box("steelDark", [EXIT.left - 2, EXIT.top, 0], [26, 2, 2]),
  ])],
};
const exitDoor = {
  unit: 0.05,
  parts: [part("exitDoor", [0, 0, 0], [
    box("wood", [0, 0, 0], [22, 44, 1]),
    ...[5, 11, 17].map((x) => box("woodDark", [x, 0, 0], [1, 44, 1])),
    box("steelDark", [0, 6, 0], [22, 3, 2]), box("steelDark", [0, 34, 0], [22, 3, 2]),
    box("gold", [18, 20, 1], [2, 3, 1]),
  ])],
};

function tiles() {
  const boxes = [box("stoneA", [-18, -1, -18], [36, 1, 54])];
  for (let x = -18; x < 18; x += 3) {
    for (let z = -18; z < 36; z += 3) if ((x + z) % 2) boxes.push(box("stoneB", [x, -1, z], [3, 1, 3]));
  }
  return boxes;
}
const room = {
  unit: 0.1,
  parts: [
    part("floor", [0, 0, 0], tiles()),
    part("walls", [0, 0, 0], [
      box("plaster", [-19, 0, -18], [1, 28, 54]), box("plaster", [18, 0, -18], [1, 28, 54]),
      box("plasterDark", [-19, 0, -18], [1, 9, 54]), box("plasterDark", [18, 0, -18], [1, 9, 54]),
      box("stoneB", [-19, 28, -18], [38, 1, 54]),
    ]),
  ],
};

const lamp = {
  unit: 0.03,
  parts: [
    part("lamp", [0, 0, 0], [
      box("ink", [0, -9, 0], [1, 9, 1]), box("lampShade", [-2, -11, -2], [5, 2, 5]),
      box("lampShade", [-4, -13, -4], [9, 2, 9]), box("lampShade", [-6, -15, -6], [13, 2, 13]),
    ]),
    part("bulb", [0, 0, 0], [box("bulb", [-1, -17, -1], [3, 2, 3])], { glow: true }),
  ],
};

const outside = {
  unit: 0.1,
  parts: [part("outside", [0, 0, 0], [
    box("sky", [-40, 0, 0], [80, 50, 1]), box("skyLow", [-40, 0, 0], [80, 16, 1]),
    box("sun", [1, 20, 1], [5, 5, 1]), box("sun", [2, 19, 1], [3, 7, 1]), box("sun", [0, 21, 1], [7, 3, 1]),
    box("cloud", [-9, 17, 1], [7, 2, 1]), box("cloud", [-7, 19, 1], [4, 1, 1]),
    box("grassDark", [-40, 0, 1], [80, 8, 1]), box("grassDark", [-12, 8, 1], [12, 2, 1]), box("grassDark", [-9, 10, 1], [6, 1, 1]),
    box("grass", [-40, -1, 2], [80, 1, 24]), box("grass", [-40, 0, 2], [80, 4, 1]), box("grass", [2, 4, 2], [14, 2, 1]),
  ], { glow: true })],
};

// --- Excitement ---------------------------------------------------------------
const particle = (name, color) => ({ unit: 0.014, parts: [part(name, [0, 0, 0], [box(color, [0, 0, 0], [1, 1, 1])], { glow: true })] });
// Slightly smaller than a card, so it only shows when it swells on a heartbeat.
const halo = { unit: 0.01, parts: [part("halo", [0, 0, 0], [box("halo", [-11, -15, 0], [22, 30, 1])], { glow: true })] };
/** A bolt from y = 60 down to 0. Each step is [height, sideways move]; branches start partway down. */
function bolt(name, steps, branches) {
  const boxes = [];
  const draw = (x, y, path, width) => {
    for (const [height, move] of path) {
      boxes.push(box("boltEdge", [x - 1, y - height, 0], [width + 2, height, 1]), box("bolt", [x, y - height, 0], [width, height, 2]));
      y -= height;
      const left = Math.min(x, x + move);
      boxes.push(box("bolt", [left, y, 0], [Math.abs(move) + width, 2, 2]));
      x += move;
    }
  };
  for (const [x, y, path] of branches) draw(x, y, path, 1);
  draw(0, 60, steps, 2);
  return { unit: 0.045, parts: [part(name, [0, 0, 0], boxes, { glow: true })] };
}
const bolts = {
  bolt1: bolt("bolt1", [[10, 3], [8, -5], [12, 4], [9, -3], [11, 4], [10, 0]], [[3, 41, [[6, 3], [6, 2], [5, 0]]]]),
  bolt2: bolt("bolt2", [[8, -4], [11, 5], [9, 3], [10, -6], [12, 3], [10, 0]], [[-4, 50, [[6, -3], [7, -2], [4, 0]]], [2, 24, [[5, 3], [6, 0]]]]),
  bolt3: bolt("bolt3", [[12, 4], [9, 3], [8, -6], [11, -2], [9, 5], [11, 0]], [[7, 38, [[5, 2], [8, 3], [5, 0]]]]),
};

const models = { ...bolts, spark: particle("spark", "spark"), ember: particle("ember", "ember"), halo, jailor, arm, hand, door, bars, backWall, exitDoor, room, lamp, outside };

// --- Cards ------------------------------------------------------------------
const art = (text) => text.trim().split("\n").map((row) => row.trim());
const ranks = Object.fromEntries(Object.entries({
  A: ".###. #...# #...# ##### #...# #...# #...#",
  2: ".###. #...# ....# ..##. .#... #.... #####",
  3: "####. ....# ....# .###. ....# ....# ####.",
  4: "#..#. #..#. #..#. ##### ...#. ...#. ...#.",
  5: "##### #.... ####. ....# ....# #...# .###.",
  6: ".###. #.... #.... ####. #...# #...# .###.",
  7: "##### ....# ...#. ...#. ..#.. ..#.. ..#..",
  8: ".###. #...# #...# .###. #...# #...# .###.",
  9: ".###. #...# #...# .#### ....# ....# .###.",
  10: "#..###. #..#.#. #..#.#. #..#.#. #..#.#. #..#.#. #..###.",
  J: "..### ...#. ...#. ...#. ...#. #..#. .##..",
  Q: ".###. #...# #...# #...# #.#.# #..#. .##.#",
  K: "#...# #..#. #.#.. ##... #.#.. #..#. #...#",
}).map(([rank, rows]) => [rank, rows.split(" ").map((r) => (rank === "10" ? r.slice(0, 6) : r))]));

const suitsSmall = {
  hearts: art(`
    .#.#.
    #####
    #####
    .###.
    ..#..`),
  diamonds: art(`
    ..#..
    .###.
    #####
    .###.
    ..#..`),
  spades: art(`
    ..#..
    .###.
    #####
    #.#.#
    .###.`),
  clubs: art(`
    .###.
    .###.
    #####
    #.#.#
    .###.`),
};
const suitsLarge = {
  hearts: art(`
    ..###...###..
    .#####.#####.
    #############
    #############
    #############
    #############
    .###########.
    ..#########..
    ...#######...
    ....#####....
    .....###.....
    ......#......`),
  diamonds: art(`
    ......#......
    .....###.....
    ....#####....
    ...#######...
    ..#########..
    .###########.
    .###########.
    ..#########..
    ...#######...
    ....#####....
    .....###.....
    ......#......`),
  spades: art(`
    ......#......
    .....###.....
    ....#####....
    ...#######...
    ..#########..
    .###########.
    #############
    #############
    #####.#.#####
    .###..#..###.
    .....###.....
    ....#####....`),
  clubs: art(`
    ....#####....
    ...#######...
    ...#######...
    ...#######...
    .#########...
    ####.###.####
    #############
    #############
    #####.#.#####
    .###..#..###.
    .....###.....
    ....#####....`).map((row, i) => (i === 4 ? ".###########." : row)),
};
const back = Array.from({ length: 34 }, (_, y) =>
  Array.from({ length: 24 }, (_, x) => {
    if (x === 0 || y === 0 || x === 23 || y === 33) return "w";
    if (x === 1 || y === 1 || x === 22 || y === 32) return "d";
    if ((x - 3) % 4 === 0 && x > 2 && x < 21) return "s"; // prison bars
    return (x + y) % 6 === 0 ? "d" : "b";
  }).join(""));
const cards = {
  width: 24, height: 34,
  colors: { paper: "#f7f0dc", edge: "#d8cba8", red: "#d32f3c", black: "#23232e" },
  backColors: { w: "#f7f0dc", d: "#20305c", b: "#34508c", s: "#a9b6cc" },
  ranks, suitsSmall, suitsLarge, back,
};

// --- Scene layout, in metres and degrees --------------------------------------
const scene = {
  fieldOfView: 50, // vertical
  cameras: {
    intro: { position: [0.3, 1.55, 3.5], target: [0, 1.32, 0] },
    play: { position: [0, 1.5, 2.05], target: [0, 1.2, 0.7] },
    escaped: { position: [0, 1.4, 0.9], target: [0, 1.35, -3] },
    out: { position: [0, 1.5, 2.6], target: [0, 1.35, 0] },
  },
  placements: {
    jailor: [0, 0, -0.35], door: [-0.8, 0, 0.5], bars: [0, 0, 0.5], backWall: [0, 0, -1.79],
    exitDoor: [-0.55, 0, -1.77], room: [0, 0, 0], lamp: [0.55, 2.8, 0.15], outside: [0, 0, -5],
  },
  elbow: [-0.6, 0.86, -0.33],
  // tilt: how far the open hand leans back; revealTilt: the same for a card turned over in front of it
  // wrist: where the arm meets the hand, from the hand's position
  hand: { position: [0, 1.1, 0.72], tilt: -56, revealTilt: -20, wrist: [0, 0.2, -0.045] },
  discard: [0, 0.715, 0.8],
  card: { width: 0.22, height: 0.3117, thickness: 0.0018 },
  excitement: [],
};
scene.cameras.close = { position: [0, 1.43, 1.66], target: [0, 1.245, 0.7] };

// How the scene builds up, by streak. Apps leave out movement and flashes when motion is reduced.
// creep: how far the camera has moved from "play" to "close"
// sparks: pieces thrown by a correct card
// sway: lamp movement and flicker; dim: how much of the lamp's light is lost
// embers: how many float around the deck
// tremble: how far the hand shakes, in metres
// glow: strength of the heartbeat behind the deck; pulse: beats per second
// lightning: seconds between strikes (0 = none); near: strikes and stray sparks around the deck
// suspense: extra seconds before the card flips
const level = (creep, sparks, sway, dim, embers, tremble, glow, pulse, lightning, near, suspense) =>
  ({ creep, sparks, sway, dim, embers, tremble, glow, pulse, lightning, near, suspense });
scene.excitement = [
  level(0.00, 0, 0.0, 0.00, 0, 0.0000, 0.0, 1.0, 0.0, false, 0.0),
  level(0.10, 0, 0.0, 0.00, 0, 0.0000, 0.0, 1.0, 0.0, false, 0.0),
  level(0.20, 10, 0.0, 0.05, 0, 0.0000, 0.0, 1.0, 0.0, false, 0.0),
  level(0.30, 14, 0.3, 0.20, 0, 0.0000, 0.0, 1.0, 0.0, false, 0.0),
  level(0.40, 18, 0.4, 0.32, 12, 0.0000, 0.0, 1.0, 0.0, false, 0.1),
  level(0.50, 24, 0.5, 0.42, 16, 0.0010, 0.0, 1.0, 0.0, false, 0.2),
  level(0.62, 30, 0.6, 0.52, 22, 0.0015, 0.5, 1.0, 0.0, false, 0.3),
  level(0.74, 36, 0.7, 0.62, 28, 0.0028, 0.7, 1.3, 0.0, false, 0.4),
  level(0.86, 44, 0.85, 0.72, 34, 0.0035, 0.85, 1.6, 2.4, false, 0.6),
  level(1.00, 54, 1.0, 0.80, 40, 0.0048, 1.0, 2.0, 1.3, true, 1.3),
  level(1.00, 60, 1.0, 0.80, 40, 0.0000, 1.0, 2.0, 0.0, false, 0.0),
];

write("palette", palette);
write("models", models);
write("cards", cards);
write("scene", scene);

// --- Expected mesh sizes, so both apps can check their mesh builders -----------
const names = new Set(palette.map((c) => c.name));
const expected = {};
for (const [model, { parts }] of Object.entries(models)) {
  for (const { name, boxes } of parts) {
    const voxels = new Set();
    for (const { color, from, size } of boxes) {
      if (!names.has(color)) throw new Error(`Unknown colour ${color} in ${model}`);
      for (let x = 0; x < size[0]; x++) for (let y = 0; y < size[1]; y++) for (let z = 0; z < size[2]; z++) {
        voxels.add(`${from[0] + x},${from[1] + y},${from[2] + z}`);
      }
    }
    let faces = 0;
    for (const key of voxels) {
      const [x, y, z] = key.split(",").map(Number);
      for (const [dx, dy, dz] of [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]]) {
        if (!voxels.has(`${x + dx},${y + dy},${z + dz}`)) faces++;
      }
    }
    expected[`${model}.${name}`] = faces;
  }
}
write("expected-faces", expected);
for (const [name, rows] of [...Object.entries(ranks), ...Object.entries(suitsLarge), ...Object.entries(suitsSmall)]) {
  if (new Set(rows.map((r) => r.length)).size !== 1) throw new Error(`Uneven rows in ${name}`);
}

// --- Flicker check --------------------------------------------------------------
// Two parts with overlapping faces in the same plane flicker, because neither is in front.
// The arm and hand are left out: they are placed at an angle by the apps.
const planes = new Map();
for (const [model, { unit, parts }] of Object.entries(models)) {
  if (!scene.placements[model]) continue;
  const origins = {};
  for (const { name, parent, pivot, boxes } of parts) {
    const base = parent ? origins[parent] : scene.placements[model];
    const origin = (origins[name] = pivot.map((v, axis) => base[axis] + v * unit));
    const voxels = new Set();
    for (const { from, size } of boxes) {
      for (let x = 0; x < size[0]; x++) for (let y = 0; y < size[1]; y++) for (let z = 0; z < size[2]; z++) {
        voxels.add([from[0] + x, from[1] + y, from[2] + z].join());
      }
    }
    for (const key of voxels) {
      const voxel = key.split(",").map(Number);
      for (const axis of [0, 1, 2]) for (const side of [0, 1]) {
        const next = voxel.map((v, i) => (i === axis ? v + (side ? 1 : -1) : v));
        if (voxels.has(next.join())) continue;
        const [u, v] = [0, 1, 2].filter((i) => i !== axis).map((i) => origin[i] + voxel[i] * unit);
        const plane = `${axis}${side}${Math.round((origin[axis] + (voxel[axis] + side) * unit) * 2000)}`;
        if (!planes.has(plane)) planes.set(plane, []);
        planes.get(plane).push({ part: `${model}.${name}`, u, v, unit });
      }
    }
  }
}
const flickering = new Set();
for (const faces of planes.values()) {
  if (new Set(faces.map((f) => f.part)).size < 2) continue;
  for (const a of faces) for (const b of faces) {
    const overlaps = (i) => Math.min(a[i] + a.unit, b[i] + b.unit) - Math.max(a[i], b[i]) > 0.001;
    // The jailor only ever shows one mouth at a time.
    if (a.part.includes(".mouth") && b.part.includes(".mouth")) continue;
    if (a.part < b.part && overlaps("u") && overlaps("v")) flickering.add(`${a.part} and ${b.part}`);
  }
}
if (flickering.size) throw new Error(`These parts would flicker: ${[...flickering].join("; ")}`);

console.log(expected, "total", Object.values(expected).reduce((a, b) => a + b));
