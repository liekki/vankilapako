const HELSINKI = new Intl.DateTimeFormat("sv-SE", {
  timeZone: "Europe/Helsinki",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

const HOUR = 3_600_000;

/** The calendar date in Helsinki, as YYYY-MM-DD. */
export function helsinkiDate(now: Date): string {
  return HELSINKI.format(now).slice(0, 10);
}

/** The hour of the day in Helsinki, 0-23. */
export function helsinkiHour(now: Date): number {
  return Number(HELSINKI.format(now).slice(11, 13));
}

/** The instant the next Helsinki calendar day begins. */
export function nextMidnight(now: Date): Date {
  const utcMidnight = Date.parse(`${helsinkiDate(now)}T00:00:00Z`) + 24 * HOUR;
  // Helsinki is UTC+3 in summer and UTC+2 in winter. Clocks change at 03:00, never at midnight.
  for (const offset of [3, 2]) {
    const candidate = new Date(utcMidnight - offset * HOUR);
    if (HELSINKI.format(candidate).endsWith("00:00")) return candidate;
  }
  throw new Error("Could not find midnight in Helsinki");
}

export function isoSeconds(date: Date): string {
  return date.toISOString().replace(/\.\d{3}Z$/, "Z");
}
