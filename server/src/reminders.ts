import { helsinkiDate, helsinkiHour } from "./day.ts";
import type { MemberStatus } from "./blocks.ts";

export type Message = { title: string; text: string };

/** What decides a player's 18:00 reminder. */
export type Facts = {
  status: MemberStatus;
  bestStreak: number;
  /** The date of the last guess ever, or null. */
  lastPlayed: string | null;
  notificationsSince: Date;
  /** The others in the block, in the order they joined. */
  mates: { name: string; status: MemberStatus; bestStreak: number }[];
};

const FIRST_HOUR = 18;
/** Later than this, a reminder missed because the server was down is skipped. */
const END_HOUR = 21;
const DAYS_WITHOUT_PLAYING = 7;
/** Nobody is told that someone leads with 1. */
const LEAD = 3;

export function isReminderTime(now: Date): boolean {
  const hour = helsinkiHour(now);
  return hour >= FIRST_HOUR && hour < END_HOUR;
}

export function isQuietTime(now: Date): boolean {
  const hour = helsinkiHour(now);
  return hour >= 22 || hour < 8;
}

const days = (from: string, to: string) => Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000);

/** The reminder a player should get now, or null for none. */
export function reminderFor(facts: Facts, now: Date): Message | null {
  if (facts.status === "escaped" || facts.status === "out") return null;
  const today = helsinkiDate(now);
  const since = helsinkiDate(facts.notificationsSince);
  // Someone who turned notifications on this evening has just had the game open.
  if (since === today && helsinkiHour(facts.notificationsSince) >= FIRST_HOUR) return null;
  const active = facts.lastPlayed !== null && facts.lastPlayed > since ? facts.lastPlayed : since;
  if (days(active, today) >= DAYS_WITHOUT_PLAYING) return null;

  const escaped = facts.mates.find((mate) => mate.status === "escaped");
  if (escaped) return { title: `${escaped.name} on jo vapaa`, text: "Karkaatko sinäkin tänään?" };
  const best = Math.max(0, ...facts.mates.map((mate) => mate.bestStreak));
  if (best >= LEAD && best > facts.bestStreak) {
    const leader = facts.mates.find((mate) => mate.bestStreak === best)!;
    return { title: `${leader.name} johtaa`, text: `Paras putki tänään on ${best}. Vartija odottaa sinua.` };
  }
  return facts.status === "playing"
    ? { title: "Vartija odottaa yhä", text: "Pakkasi on kesken. Vieläkö uskallat jatkaa?" }
    : { title: "Vartija odottaa", text: "Päivän pakka on jakamatta. Uskallatko yrittää pakoa?" };
}

export function escapeNews(name: string, blockName: string): Message {
  return { title: "Hälytys! Vanki karussa!", text: `${name} karkasi selliosastolta ${blockName}.` };
}
