import { createHash, randomBytes } from "node:crypto";
import { DatabaseSync } from "node:sqlite";
import { helsinkiDate, isoSeconds, nextMidnight } from "./day.ts";
import { applyGuess, GOAL, parseCard, shuffledDeck } from "./rules.ts";
import type { Card, Color, Status } from "./rules.ts";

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
  | { kind: "played"; card: Card; correct: boolean; state: GameState }
  | { kind: "conflict"; error: ConflictReason; state: GameState };

type GameRow = { deck_id: number; position: number; streak: number; status: Status; cards: string };

export type StoreOptions = {
  path: string;
  now?: () => Date;
  dealDeck?: () => string[];
};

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
`;

const hashToken = (token: string) => createHash("sha256").update(token).digest("hex");

export class Store {
  readonly #db: DatabaseSync;
  readonly #now: () => Date;
  readonly #dealDeck: () => string[];

  constructor({ path, now = () => new Date(), dealDeck = shuffledDeck }: StoreOptions) {
    this.#db = new DatabaseSync(path);
    this.#db.exec("PRAGMA busy_timeout = 5000; PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;");
    this.#db.exec(SCHEMA);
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
      };
    });
  }

  checkHealth(): void {
    this.#db.prepare("SELECT id FROM players LIMIT 1").get();
  }

  close(): void {
    this.#db.close();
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

    const deck = this.#db
      .prepare("INSERT INTO decks (date, cards) VALUES (?, ?)")
      .run(date, this.#dealDeck().join(" "));
    this.#db
      .prepare("INSERT INTO games (player_id, date, deck_id) VALUES (?, ?, ?)")
      .run(playerId, date, deck.lastInsertRowid);
    return select.get(playerId, date) as GameRow;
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
