import { randomInt } from "node:crypto";

export const GOAL = 10;

export type Color = "red" | "black";
export type Status = "playing" | "escaped" | "out";
export type Suit = "hearts" | "diamonds" | "spades" | "clubs";
export type Card = { rank: string; suit: Suit };
export type Progress = { position: number; streak: number; status: Status };

const RANKS = ["A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"];
const SUITS: Record<string, Suit> = { H: "hearts", D: "diamonds", S: "spades", C: "clubs" };

/** Cards are stored as short codes such as "QH" or "10S". */
export function parseCard(code: string): Card {
  const rank = code.slice(0, -1);
  const suit = SUITS[code.slice(-1)];
  if (!suit || !RANKS.includes(rank)) throw new Error(`Invalid card code: ${code}`);
  return { rank, suit };
}

export function colorOf(card: Card): Color {
  return card.suit === "hearts" || card.suit === "diamonds" ? "red" : "black";
}

export function shuffledDeck(): string[] {
  const deck = Object.keys(SUITS).flatMap((suit) => RANKS.map((rank) => rank + suit));
  for (let i = deck.length - 1; i > 0; i--) {
    const j = randomInt(i + 1);
    [deck[i], deck[j]] = [deck[j]!, deck[i]!];
  }
  return deck;
}

/** Plays one guess against the card at the current position. */
export function applyGuess(
  progress: Progress,
  deck: readonly string[],
  guess: Color,
): { card: Card; correct: boolean; progress: Progress } {
  const code = deck[progress.position];
  if (progress.status !== "playing" || code === undefined) throw new Error("Game is finished");
  const card = parseCard(code);
  const correct = colorOf(card) === guess;
  const position = progress.position + 1;
  const streak = correct ? progress.streak + 1 : 0;
  // Reaching the goal wins even on the very last card.
  const status = streak >= GOAL ? "escaped" : position >= deck.length ? "out" : "playing";
  return { card, correct, progress: { position, streak, status } };
}
