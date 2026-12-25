import type { Claim } from "./model";

// One instance per session. Only the random key travels through history.
export function firstCheck() {
  let ticket:
    { key: string; claim: Claim; received: number; due: number } | undefined;
  let expiry: ReturnType<typeof setTimeout> | undefined;

  function clear() {
    clearTimeout(expiry);
    ticket = undefined;
  }

  function prepare(
    enabled: boolean,
    campaign: string,
    status: number,
    claim: Claim,
  ) {
    clear();
    if (
      !enabled ||
      status !== 202 ||
      claim.kind !== "FLASH" ||
      claim.state !== "QUEUED" ||
      claim.campaignId !== campaign
    )
      return;
    const received = performance.now();
    ticket = {
      key: crypto.randomUUID(),
      claim,
      received,
      due: received + 400 + Math.random() * 250,
    };
    expiry = setTimeout(clear, 2000);
    return ticket.key;
  }

  function consume(key: unknown, campaign: string) {
    const entry = ticket;
    clear();
    if (
      entry &&
      entry.key === key &&
      entry.claim.campaignId === campaign &&
      performance.now() - entry.received < 2000
    )
      return entry;
  }

  return { clear, prepare, consume };
}

export function checkTimer(
  run: (additional: boolean) => void,
  hidden: () => boolean,
) {
  let handle: ReturnType<typeof setTimeout> | undefined;
  let pending: { due: number; additional: boolean } | undefined;
  function cancel() {
    clearTimeout(handle);
    pending = undefined;
  }
  function visibility() {
    clearTimeout(handle);
    if (!pending || hidden()) return;
    const current = pending;
    handle = setTimeout(
      () => {
        if (current !== pending || hidden()) return;
        pending = undefined;
        run(current.additional);
      },
      Math.max(0, current.due - performance.now()),
    );
  }
  function schedule(due: number, additional: boolean) {
    pending = { due, additional };
    visibility();
  }
  return { cancel, schedule, visibility };
}
