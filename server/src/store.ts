import { createHash, randomBytes } from "node:crypto";
import { DatabaseSync } from "node:sqlite";
import { BLOCK_SCHEMA, Blocks } from "./blocks.ts";
import type { Block, BlockError, Names } from "./blocks.ts";
import { helsinkiDate, isoSeconds, nextMidnight } from "./day.ts";
import { reminderFor } from "./reminders.ts";
import type { Message } from "./reminders.ts";
import { applyGuess, GOAL, parseCard, shuffledDeck } from "./rules.ts";
import type { Card, Color, Status } from "./rules.ts";
import type { Platform } from "./sender.ts";

export type GameState = {
  date: string;
  status: Status;
  streak: number;
  goal: number;
  cardsLeft: number;
  nextIndex: number;
  lastCard: Card | null;
  escapes: number;
  serverTime: string;
  nextDeckAt: string;
};

export type GuessRequest = { date: string; index: number; color: Color };
export type ConflictReason = "new_day" | "day_over" | "out_of_sync";
export type GuessOutcome =
  | { kind: "played"; card: Card; correct: boolean; state: GameState; escapedNow: boolean }
  | { kind: "conflict"; error: ConflictReason; state: GameState };

type GameRow = { deck_id: number; position: number; streak: number; status: Status; cards: string };

export type Recipient = { platform: Platform; address: string };
export type Letter = Recipient & { message: Message };

export type StoreOptions = {
  path: string;
  now?: () => Date;
  dealDeck?: () => string[];
  names?: Partial<Names>;
};

const PUSH_COLUMNS = `(
    player_id INTEGER PRIMARY KEY REFERENCES players(id),
    platform TEXT NOT NULL CHECK (platform IN ('android', 'ios')),
    token TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL,
    reminded_on TEXT
  ) STRICT`;

const SCHEMA = `
  CREATE TABLE IF NOT EXISTS players (
    id INTEGER PRIMARY KEY,
    token_hash TEXT NOT NULL UNIQUE,
    escapes INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL
  ) STRICT;
  CREATE TABLE IF NOT EXISTS decks (
    id INTEGER PRIMARY KEY,
    date TEXT NOT NULL,
    cards TEXT NOT NULL
  ) STRICT;
  CREATE TABLE IF NOT EXISTS games (
    player_id INTEGER NOT NULL REFERENCES players(id),
    date TEXT NOT NULL,
    deck_id INTEGER NOT NULL REFERENCES decks(id),
    position INTEGER NOT NULL DEFAULT 0,
    streak INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'playing' CHECK (status IN ('playing', 'escaped', 'out')),
    PRIMARY KEY (player_id, date)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS guesses (
    player_id INTEGER NOT NULL,
    date TEXT NOT NULL,
    card_index INTEGER NOT NULL,
    color TEXT NOT NULL CHECK (color IN ('red', 'black')),
    correct INTEGER NOT NULL,
    streak INTEGER NOT NULL,
    PRIMARY KEY (player_id, date, card_index),
    FOREIGN KEY (player_id, date) REFERENCES games(player_id, date)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS push_addresses ${PUSH_COLUMNS};
`;

const recipient = (row: Record<string, unknown>): Recipient => ({
  platform: row.platform as Platform,
  address: String(row.token),
});

const hashToken = (token: string) => createHash("sha256").update(token).digest("hex");

export class Store {
  readonly #db: DatabaseSync;
  readonly #now: () => Date;
  readonly #dealDeck: () => string[];
  readonly #blocks: Blocks;

  constructor({ path, now = () => new Date(), dealDeck = shuffledDeck, names }: StoreOptions) {
    this.#db = new DatabaseSync(path);
    this.#db.exec("PRAGMA busy_timeout = 5000; PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;");
    this.#db.exec(SCHEMA + BLOCK_SCHEMA);
    this.#allowIphones();
    this.#blocks = new Blocks(this.#db, names);
    this.#now = now;
    this.#dealDeck = dealDeck;
  }

  createPlayer(): string {
    const token = randomBytes(32).toString("base64url");
    this.#db
      .prepare("INSERT INTO players (token_hash, created_at) VALUES (?, ?)")
      .run(hashToken(token), isoSeconds(this.#now()));
    return token;
  }

  findPlayer(token: string): number | null {
    const row = this.#db.prepare("SELECT id FROM players WHERE token_hash = ?").get(hashToken(token));
    return row ? Number(row.id) : null;
  }

  /** Erases everything about the player. */
  deletePlayer(playerId: number): void {
    this.#transaction(() => this.#erase(playerId));
  }

  /** Erases the player with this name in the block with this code. False when there is none. */
  deleteMember(code: string, name: string): boolean {
    return this.#transaction(() => {
      const row = this.#db
        .prepare(
          `SELECT m.player_id FROM block_members m JOIN blocks b ON b.id = m.block_id
           WHERE b.code = ? AND m.name = ?`,
        )
        .get(code, name);
      if (row) this.#erase(Number(row.player_id));
      return row !== undefined;
    });
  }

  today(playerId: number): GameState {
    return this.#transaction(() => {
      const now = this.#now();
      return this.#state(playerId, this.#game(playerId, helsinkiDate(now)), now);
    });
  }

  guess(playerId: number, request: GuessRequest): GuessOutcome {
    return this.#transaction((): GuessOutcome => {
      const now = this.#now();
      const date = helsinkiDate(now);
      const game = this.#game(playerId, date);
      const conflict = (error: ConflictReason): GuessOutcome => ({
        kind: "conflict",
        error,
        state: this.#state(playerId, game, now),
      });

      if (request.date !== date) return conflict("new_day");

      const deck = game.cards.split(" ");
      if (request.index < game.position) {
        // A repeat of an earlier guess: return what happened then and change nothing.
        const past = this.#db
          .prepare("SELECT correct FROM guesses WHERE player_id = ? AND date = ? AND card_index = ?")
          .get(playerId, date, request.index);
        return {
          kind: "played",
          card: parseCard(deck[request.index]!),
          correct: past?.correct === 1,
          state: this.#state(playerId, game, now),
          escapedNow: false,
        };
      }
      if (game.status !== "playing") return conflict("day_over");
      if (request.index !== game.position) return conflict("out_of_sync");

      const { card, correct, progress } = applyGuess(game, deck, request.color);
      this.#db
        .prepare("UPDATE games SET position = ?, streak = ?, status = ? WHERE player_id = ? AND date = ?")
        .run(progress.position, progress.streak, progress.status, playerId, date);
      this.#db
        .prepare(
          "INSERT INTO guesses (player_id, date, card_index, color, correct, streak) VALUES (?, ?, ?, ?, ?, ?)",
        )
        .run(playerId, date, request.index, request.color, correct ? 1 : 0, progress.streak);
      if (progress.status === "escaped") {
        this.#db.prepare("UPDATE players SET escapes = escapes + 1 WHERE id = ?").run(playerId);
      }
      return {
        kind: "played",
        card,
        correct,
        state: this.#state(playerId, { ...game, ...progress }, now),
        escapedNow: progress.status === "escaped",
      };
    });
  }

  block(playerId: number): Block | null {
    return this.#transaction(() => this.#blocks.view(playerId, helsinkiDate(this.#now())));
  }

  findBlock(code: string): { name: string } | BlockError {
    return this.#transaction(() => {
      const block = this.#blocks.find(code);
      return typeof block === "string" ? block : { name: block.name };
    });
  }

  createBlock(playerId: number, name: string): Block | BlockError {
    return this.#transaction(() => {
      const now = this.#now();
      const date = helsinkiDate(now);
      const id = this.#blocks.create(playerId, name, now);
      if (typeof id === "string") return id;
      // A creator who has already guessed shares the deck they are playing.
      const started = this.#db
        .prepare("SELECT deck_id FROM games WHERE player_id = ? AND date = ? AND position > 0")
        .get(playerId, date);
      if (started) this.#blocks.setDeck(id, date, Number(started.deck_id));
      return this.#enterBlock(playerId, id, date);
    });
  }

  joinBlock(playerId: number, code: string, name: string): Block | BlockError {
    return this.#transaction(() => {
      const now = this.#now();
      const date = helsinkiDate(now);
      const result = this.#blocks.join(playerId, code, name, now);
      if (typeof result === "string") return result;
      return result.joined ? this.#enterBlock(playerId, result.id, date) : this.#blocks.view(playerId, date)!;
    });
  }

  leaveBlock(playerId: number): void {
    this.#transaction(() => this.#blocks.leave(playerId));
  }

  /** Turns notifications on. A token another player had, as before a reset, moves to this one. */
  setPushAddress(playerId: number, platform: Platform, token: string): void {
    this.#transaction(() => {
      this.#db.prepare("DELETE FROM push_addresses WHERE token = ? AND player_id <> ?").run(token, playerId);
      this.#db
        .prepare(
          `INSERT INTO push_addresses (player_id, platform, token, created_at) VALUES (?, ?, ?, ?)
           ON CONFLICT (player_id) DO UPDATE SET platform = excluded.platform, token = excluded.token`,
        )
        .run(playerId, platform, token, isoSeconds(this.#now()));
    });
  }

  clearPushAddress(playerId: number): void {
    this.#db.prepare("DELETE FROM push_addresses WHERE player_id = ?").run(playerId);
  }

  dropPushAddress(token: string): void {
    this.#db.prepare("DELETE FROM push_addresses WHERE token = ?").run(token);
  }

  /**
   * The reminders to send now to phones of these platforms. They are marked as sent at once: a crash can lose one but never repeat it.
   */
  takeReminders(platforms: Platform[]): Letter[] {
    return this.#transaction(() => {
      const now = this.#now();
      const date = helsinkiDate(now);
      const waiting = this.#db
        .prepare(
          `SELECT a.player_id, a.platform, a.token, a.created_at, g.status, g.position,
             (SELECT MAX(date) FROM guesses WHERE player_id = a.player_id) AS last_played
           FROM push_addresses a LEFT JOIN games g ON g.player_id = a.player_id AND g.date = ?
           WHERE a.reminded_on IS NOT ? AND a.platform IN (SELECT value FROM json_each(?))`,
        )
        .all(date, date, JSON.stringify(platforms));
      const mark = this.#db.prepare("UPDATE push_addresses SET reminded_on = ? WHERE player_id = ?");
      return waiting.flatMap((row) => {
        const playerId = Number(row.player_id);
        const message = reminderFor(
          {
            status: row.position ? (row.status as Status) : "not_started",
            lastPlayed: row.last_played === null ? null : String(row.last_played),
            notificationsSince: new Date(String(row.created_at)),
            mates: this.#blocks.view(playerId, date)?.members.filter((member) => !member.you) ?? [],
          },
          now,
        );
        if (!message) return [];
        mark.run(date, playerId);
        return [{ ...recipient(row), message }];
      });
    });
  }

  /** Who should hear that this player escaped, or null outside a block. */
  escapeAudience(playerId: number): { name: string; blockName: string; recipients: Recipient[] } | null {
    const member = this.#db
      .prepare(
        `SELECT m.name, m.block_id, b.name AS block_name
         FROM block_members m JOIN blocks b ON b.id = m.block_id WHERE m.player_id = ?`,
      )
      .get(playerId);
    if (!member) return null;
    const others = this.#db
      .prepare(
        `SELECT a.platform, a.token FROM push_addresses a JOIN block_members m ON m.player_id = a.player_id
         WHERE m.block_id = ? AND a.player_id <> ?`,
      )
      .all(member.block_id!, playerId);
    return {
      name: String(member.name),
      blockName: String(member.block_name),
      recipients: others.map(recipient),
    };
  }

  checkHealth(): void {
    this.#db.prepare("SELECT id FROM players LIMIT 1").get();
  }

  close(): void {
    this.#db.close();
  }

  /** Decks stay, as cell mates may share them and they say nothing about who played. */
  #erase(playerId: number): void {
    this.#blocks.leave(playerId);
    for (const table of ["push_addresses", "guesses", "games"]) {
      this.#db.prepare(`DELETE FROM ${table} WHERE player_id = ?`).run(playerId);
    }
    this.#db.prepare("DELETE FROM players WHERE id = ?").run(playerId);
  }

  /** Rebuilds a table from before iPhones, because SQLite can't change its rule for platforms. */
  #allowIphones(): void {
    this.#transaction(() => {
      const table = this.#db.prepare("SELECT sql FROM sqlite_schema WHERE name = 'push_addresses'").get();
      if (String(table!.sql).includes("'ios'")) return;
      this.#db.exec(`
        CREATE TABLE new_push_addresses ${PUSH_COLUMNS};
        INSERT INTO new_push_addresses (player_id, platform, token, created_at, reminded_on)
          SELECT player_id, platform, token, created_at, reminded_on FROM push_addresses;
        DROP TABLE push_addresses;
        ALTER TABLE new_push_addresses RENAME TO push_addresses;
      `);
    });
  }

  /** The player's game for the date, dealt on first use. */
  #game(playerId: number, date: string): GameRow {
    const select = this.#db.prepare(
      `SELECT deck_id, position, streak, status, cards
       FROM games JOIN decks ON decks.id = games.deck_id
       WHERE player_id = ? AND games.date = ?`,
    );
    const existing = select.get(playerId, date);
    if (existing) return existing as GameRow;

    const blockId = this.#blocks.blockOf(playerId);
    this.#db
      .prepare("INSERT INTO games (player_id, date, deck_id) VALUES (?, ?, ?)")
      .run(playerId, date, blockId === null ? this.#newDeck(date) : this.#blockDeck(blockId, date));
    return select.get(playerId, date) as GameRow;
  }

  #newDeck(date: string): number {
    const { lastInsertRowid } = this.#db
      .prepare("INSERT INTO decks (date, cards) VALUES (?, ?)")
      .run(date, this.#dealDeck().join(" "));
    return Number(lastInsertRowid);
  }

  /** The block's deck for the date, dealt on first use. */
  #blockDeck(blockId: number, date: string): number {
    const existing = this.#blocks.deckId(blockId, date);
    if (existing !== null) return existing;
    const deckId = this.#newDeck(date);
    this.#blocks.setDeck(blockId, date, deckId);
    return deckId;
  }

  /** Gives a new member the block's deck, unless they have already guessed today. */
  #enterBlock(playerId: number, blockId: number, date: string): Block {
    const untouched = this.#db
      .prepare("SELECT 1 FROM games WHERE player_id = ? AND date = ? AND position = 0")
      .get(playerId, date);
    if (untouched) {
      this.#db
        .prepare("UPDATE games SET deck_id = ? WHERE player_id = ? AND date = ?")
        .run(this.#blockDeck(blockId, date), playerId, date);
    }
    return this.#blocks.view(playerId, date)!;
  }

  #state(playerId: number, game: GameRow, now: Date): GameState {
    const deck = game.cards.split(" ");
    const player = this.#db.prepare("SELECT escapes FROM players WHERE id = ?").get(playerId);
    return {
      date: helsinkiDate(now),
      status: game.status,
      streak: game.streak,
      goal: GOAL,
      cardsLeft: deck.length - game.position,
      nextIndex: game.position,
      lastCard: game.position > 0 ? parseCard(deck[game.position - 1]!) : null,
      escapes: Number(player!.escapes),
      serverTime: isoSeconds(now),
      nextDeckAt: isoSeconds(nextMidnight(now)),
    };
  }

  #transaction<T>(work: () => T): T {
    this.#db.exec("BEGIN IMMEDIATE");
    try {
      const result = work();
      this.#db.exec("COMMIT");
      return result;
    } catch (error) {
      this.#db.exec("ROLLBACK");
      throw error;
    }
  }
}
