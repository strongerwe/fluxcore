import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { firstCheck, checkTimer } from "./firstCheck";
import type { Claim } from "./model";

const claim: Claim = {
  campaignId: "a",
  kind: "FLASH",
  title: "test",
  state: "QUEUED",
  benefitId: null,
  reason: null,
  acceptedAt: "",
};
beforeEach(() => {
  vi.useFakeTimers();
  vi.spyOn(Math, "random").mockReturnValue(0.5);
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.useRealTimers();
});
it("delays only a new queued flash submission and consumes its navigation once", () => {
  const t = firstCheck();
  expect(t.prepare(false, "a", 202, claim)).toBeUndefined();
  expect(t.prepare(true, "a", 200, claim)).toBeUndefined();
  expect(
    t.prepare(true, "a", 202, { ...claim, kind: "COUPON" }),
  ).toBeUndefined();
  expect(
    t.prepare(true, "a", 202, { ...claim, state: "GRANTED" }),
  ).toBeUndefined();
  expect(t.prepare(true, "b", 202, claim)).toBeUndefined();
  const k = t.prepare(true, "a", 202, claim);
  vi.advanceTimersByTime(100);
  expect(t.consume(k, "a")!.due - performance.now()).toBe(425);
  expect(t.consume(k, "a")).toBeUndefined();
});
it("rejects stale, cross-campaign, forged and signed-out tickets", () => {
  const t = firstCheck(),
    prepare = () => t.prepare(true, "a", 202, claim);
  expect(t.consume(prepare(), "b")).toBeUndefined();
  prepare();
  expect(t.consume("unknown", "a")).toBeUndefined();
  const key = prepare();
  vi.advanceTimersByTime(2000);
  expect(t.consume(key, "a")).toBeUndefined();
  const next = prepare();
  t.clear();
  expect(t.consume(next, "a")).toBeUndefined();
});
it("resumes once without charging an extra check, cancels for manual checks", () => {
  let hidden = false;
  const run = vi.fn(),
    t = checkTimer(run, () => hidden);
  t.schedule(performance.now() + 500, false);
  vi.advanceTimersByTime(499);
  expect(run).not.toHaveBeenCalled();
  hidden = true;
  t.visibility();
  vi.advanceTimersByTime(5000);
  expect(run).not.toHaveBeenCalled();
  hidden = false;
  t.visibility();
  t.visibility();
  vi.runAllTimers();
  expect(run).toHaveBeenCalledExactlyOnceWith(false);
  t.schedule(performance.now() + 100, true);
  t.cancel();
  vi.runAllTimers();
  expect(run).toHaveBeenCalledTimes(1);
  t.schedule(performance.now() + 100, true);
  vi.advanceTimersByTime(100);
  expect(run).toHaveBeenLastCalledWith(true);
});
