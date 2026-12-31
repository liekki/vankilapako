import { nextMidnight } from "./day.ts";
import { escapeNews, isQuietTime, isReminderTime } from "./reminders.ts";
import { PLATFORMS } from "./sender.ts";
import type { Notice, Platform, Sender } from "./sender.ts";
import type { Letter, Store } from "./store.ts";

const AT_ONCE = 10;

/** A platform without a sender gets nothing. */
export type Senders = Partial<Record<Platform, Sender>>;

/** Decides who gets a notification and sends it. */
export class Push {
  readonly #store: Store;
  readonly #senders: Senders;
  readonly #now: () => Date;
  readonly #sending = new Set<Promise<void>>();

  constructor(store: Store, senders: Senders, now: () => Date = () => new Date()) {
    this.#store = store;
    this.#senders = senders;
    this.#now = now;
  }

  /** Sends the 18:00 reminders that haven't been sent today. Call it often. */
  async remind(): Promise<void> {
    if (!isReminderTime(this.#now())) return;
    await this.#sendAll("reminder", this.#store.takeReminders(PLATFORMS.filter((platform) => this.#senders[platform])));
  }

  async announceEscape(playerId: number): Promise<void> {
    const news = this.#store.escapeAudience(playerId);
    if (!news) return;
    const message = escapeNews(news.name, news.blockName);
    await this.#sendAll("escape", news.recipients.map((recipient) => ({ ...recipient, message })));
  }

  /** Resolves when everything being sent has been sent or given up on. */
  async finished(): Promise<void> {
    await Promise.allSettled(this.#sending);
  }

  #sendAll(kind: Notice["kind"], letters: Letter[]): Promise<void> {
    const sending = this.#deliver(kind, letters).finally(() => this.#sending.delete(sending));
    this.#sending.add(sending);
    return sending;
  }

  async #deliver(kind: Notice["kind"], letters: Letter[]): Promise<void> {
    const now = this.#now();
    const secondsToLive = Math.max(1, Math.floor((nextMidnight(now).getTime() - now.getTime()) / 1000));
    const quiet = isQuietTime(now);
    const waiting = [...letters];
    const work = async () => {
      for (let letter = waiting.shift(); letter; letter = waiting.shift()) {
        const notice = { kind, ...letter.message, quiet, secondsToLive };
        const result = await this.#senders[letter.platform]?.send(letter.address, notice);
        if (result === "gone") this.#store.dropPushAddress(letter.address);
      }
    };
    await Promise.all(Array.from({ length: AT_ONCE }, work));
  }
}
