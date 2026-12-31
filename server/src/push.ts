import { nextMidnight } from "./day.ts";
import type { Notice, SendResult } from "./fcm.ts";
import { escapeNews, isQuietTime, isReminderTime } from "./reminders.ts";
import type { Message } from "./reminders.ts";
import type { Store } from "./store.ts";

const AT_ONCE = 10;

export type Sender = { send(address: string, notice: Notice): Promise<SendResult> };
type Kind = "reminder" | "escape";

/** Decides who gets a notification and sends it. */
export class Push {
  readonly #store: Store;
  readonly #sender: Sender;
  readonly #now: () => Date;
  readonly #sending = new Set<Promise<void>>();

  constructor(store: Store, sender: Sender, now: () => Date = () => new Date()) {
    this.#store = store;
    this.#sender = sender;
    this.#now = now;
  }

  /** Sends the 18:00 reminders that haven't been sent today. Call it often. */
  async remind(): Promise<void> {
    if (!isReminderTime(this.#now())) return;
    await this.#sendAll("reminder", this.#store.takeReminders());
  }

  async announceEscape(playerId: number): Promise<void> {
    const news = this.#store.escapeAudience(playerId);
    if (!news) return;
    const message = escapeNews(news.name, news.blockName);
    await this.#sendAll("escape", news.addresses.map((address) => ({ address, message })));
  }

  /** Resolves when everything being sent has been sent or given up on. */
  async finished(): Promise<void> {
    await Promise.allSettled(this.#sending);
  }

  #sendAll(kind: Kind, letters: { address: string; message: Message }[]): Promise<void> {
    const sending = this.#deliver(kind, letters).finally(() => this.#sending.delete(sending));
    this.#sending.add(sending);
    return sending;
  }

  async #deliver(kind: Kind, letters: { address: string; message: Message }[]): Promise<void> {
    const now = this.#now();
    const secondsToLive = Math.max(1, Math.floor((nextMidnight(now).getTime() - now.getTime()) / 1000));
    const quiet = String(isQuietTime(now));
    const waiting = [...letters];
    const work = async () => {
      for (let letter = waiting.shift(); letter; letter = waiting.shift()) {
        const data = { kind, ...letter.message, quiet };
        const result = await this.#sender.send(letter.address, { data, secondsToLive });
        if (result === "gone") this.#store.dropPushAddress(letter.address);
      }
    };
    await Promise.all(Array.from({ length: AT_ONCE }, work));
  }
}
