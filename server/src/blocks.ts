import { randomInt } from "node:crypto";
import type { DatabaseSync } from "node:sqlite";
import { isoSeconds } from "./day.ts";
import { GOAL } from "./rules.ts";
import type { Status } from "./rules.ts";

export const MAX_MEMBERS = 20;

export type MemberStatus = "not_started" | Status;
export type Member = { name: string; you: boolean; status: MemberStatus; bestStreak: number };
export type Block = { name: string; code: string; goal: number; members: Member[] };
export type BlockError = "unknown_code" | "name_taken" | "block_full" | "already_in_block";

export const BLOCK_SCHEMA = `
  CREATE TABLE IF NOT EXISTS blocks (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL UNIQUE,
    code TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL
  ) STRICT;
  CREATE TABLE IF NOT EXISTS block_members (
    player_id INTEGER PRIMARY KEY REFERENCES players(id),
    block_id INTEGER NOT NULL REFERENCES blocks(id),
    name TEXT NOT NULL,
    joined_at TEXT NOT NULL,
    UNIQUE (block_id, name)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS block_decks (
    block_id INTEGER NOT NULL REFERENCES blocks(id),
    date TEXT NOT NULL,
    deck_id INTEGER NOT NULL REFERENCES decks(id),
    PRIMARY KEY (block_id, date)
  ) STRICT;
`;

const LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
/** No vowels, so codes don't spell words, and nothing that is easily misread. */
const CODE_CHARACTERS = "23456789BCDFGHJKMNPQRSTVWXZ";
const CODE_LENGTH = 6;

const pick = (from: string) => from[randomInt(from.length)]!;

/** Building, floor and wing, such as H1B. */
export function randomBlockName(tallBuilding: boolean): string {
  const floor = tallBuilding ? randomInt(10, 100) : randomInt(1, 10);
  return `${pick(LETTERS)}${floor}${pick(LETTERS)}`;
}

export function randomCode(): string {
  return Array.from({ length: CODE_LENGTH }, () => pick(CODE_CHARACTERS)).join("");
}

/** The code as stored, or null if it can't be one. */
export function parseCode(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const code = value.replace(/[\s-]/g, "").toUpperCase();
  return code.length === CODE_LENGTH && [...code].every((c) => CODE_CHARACTERS.includes(c)) ? code : null;
}

/** One word of 2-8 Finnish letters, with a capital first letter, or null. */
export function parseName(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const name = value.normalize("NFC");
  if (!/^[A-Za-zÅÄÖåäö]{2,8}$/.test(name)) return null;
  return name[0]!.toUpperCase() + name.slice(1).toLowerCase();
}

export type Names = { blockName: (tallBuilding: boolean) => string; code: () => string };

/** Cell blocks in the database. Every call must be made inside the store's transaction. */
export class Blocks {
  readonly #db: DatabaseSync;
  readonly #names: Names;

  constructor(db: DatabaseSync, names: Partial<Names> = {}) {
    this.#db = db;
    this.#names = { blockName: randomBlockName, code: randomCode, ...names };
  }

  blockOf(playerId: number): number | null {
    const row = this.#db.prepare("SELECT block_id FROM block_members WHERE player_id = ?").get(playerId);
    return row ? Number(row.block_id) : null;
  }

  /** The block with this code that still has room. */
  find(code: string): { id: number; name: string } | BlockError {
    const row = this.#db.prepare("SELECT id, name FROM blocks WHERE code = ?").get(code);
    if (!row) return "unknown_code";
    const id = Number(row.id);
    return this.#size(id) < MAX_MEMBERS ? { id, name: String(row.name) } : "block_full";
  }

  create(playerId: number, name: string, now: Date): number | BlockError {
    if (this.blockOf(playerId) !== null) return "already_in_block";
    const blockName = this.#unused("name", (attempt) => this.#names.blockName(attempt >= 50));
    const code = this.#unused("code", () => this.#names.code());
    const { lastInsertRowid } = this.#db
      .prepare("INSERT INTO blocks (name, code, created_at) VALUES (?, ?, ?)")
      .run(blockName, code, isoSeconds(now));
    this.#add(playerId, Number(lastInsertRowid), name, now);
    return Number(lastInsertRowid);
  }

  /** Joining the block you are in changes nothing, so a repeated request is safe. */
  join(playerId: number, code: string, name: string, now: Date): { id: number; joined: boolean } | BlockError {
    const current = this.blockOf(playerId);
    if (current !== null) {
      const same = this.#db.prepare("SELECT 1 FROM blocks WHERE id = ? AND code = ?").get(current, code);
      return same ? { id: current, joined: false } : "already_in_block";
    }
    const block = this.find(code);
    if (typeof block === "string") return block;
    if (this.#db.prepare("SELECT 1 FROM block_members WHERE block_id = ? AND name = ?").get(block.id, name)) {
      return "name_taken";
    }
    this.#add(playerId, block.id, name, now);
    return { id: block.id, joined: true };
  }

  leave(playerId: number): void {
    const block = this.blockOf(playerId);
    if (block === null) return;
    this.#db.prepare("DELETE FROM block_members WHERE player_id = ?").run(playerId);
    if (this.#size(block) > 0) return;
    this.#db.prepare("DELETE FROM block_decks WHERE block_id = ?").run(block);
    this.#db.prepare("DELETE FROM blocks WHERE id = ?").run(block);
  }

  deckId(blockId: number, date: string): number | null {
    const row = this.#db.prepare("SELECT deck_id FROM block_decks WHERE block_id = ? AND date = ?").get(blockId, date);
    return row ? Number(row.deck_id) : null;
  }

  setDeck(blockId: number, date: string, deckId: number): void {
    this.#db.prepare("INSERT INTO block_decks (block_id, date, deck_id) VALUES (?, ?, ?)").run(blockId, date, deckId);
  }

  view(playerId: number, date: string): Block | null {
    const blockId = this.blockOf(playerId);
    if (blockId === null) return null;
    const block = this.#db.prepare("SELECT name, code FROM blocks WHERE id = ?").get(blockId)!;
    const members = this.#db
      .prepare(
        `SELECT m.player_id, m.name, g.status, g.position,
           (SELECT MAX(streak) FROM guesses WHERE player_id = m.player_id AND date = g.date) AS best
         FROM block_members m LEFT JOIN games g ON g.player_id = m.player_id AND g.date = ?
         WHERE m.block_id = ?
         ORDER BY m.player_id <> ?, m.joined_at, m.rowid`,
      )
      .all(date, blockId, playerId);
    return {
      name: String(block.name),
      code: String(block.code),
      goal: GOAL,
      members: members.map((m) => ({
        name: String(m.name),
        you: m.player_id === playerId,
        status: m.position ? (m.status as Status) : "not_started",
        bestStreak: Number(m.best ?? 0),
      })),
    };
  }

  #add(playerId: number, blockId: number, name: string, now: Date): void {
    this.#db
      .prepare("INSERT INTO block_members (player_id, block_id, name, joined_at) VALUES (?, ?, ?, ?)")
      .run(playerId, blockId, name, now.toISOString());
  }

  #size(blockId: number): number {
    return Number(this.#db.prepare("SELECT COUNT(*) AS n FROM block_members WHERE block_id = ?").get(blockId)!.n);
  }

  #unused(column: "name" | "code", make: (attempt: number) => string): string {
    const select = this.#db.prepare(`SELECT 1 FROM blocks WHERE ${column} = ?`);
    for (let attempt = 0; attempt < 1000; attempt++) {
      const value = make(attempt);
      if (!select.get(value)) return value;
    }
    throw new Error(`No unused block ${column} found`);
  }
}
