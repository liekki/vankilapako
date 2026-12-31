import type { Message } from "./reminders.ts";

export const PLATFORMS = ["android", "ios"] as const;
export type Platform = (typeof PLATFORMS)[number];

export type Notice = Message & {
  kind: "reminder" | "escape";
  /** Shown without sound or vibration. */
  quiet: boolean;
  secondsToLive: number;
};

/** "gone" means that the address will never work again. */
export type SendResult = "sent" | "gone" | "failed";
/** Reaches one platform's phones. Never throws. */
export type Sender = { send(address: string, notice: Notice): Promise<SendResult> };

/** A temporary failure is tried once more. */
export async function tryTwice(attempt: () => Promise<SendResult | "retry">, waitMs: number): Promise<SendResult> {
  const first = await attempt();
  if (first !== "retry") return first;
  await new Promise((resolve) => setTimeout(resolve, waitMs));
  const second = await attempt();
  return second === "retry" ? "failed" : second;
}
