import { ref } from "vue";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { useGrantReview } from "./review";
import type { Detail } from "./model";

const old: Detail = {
  eventId: "event",
  claimId: "claim",
  campaignId: "campaign",
  status: "DEAD",
  attempts: 6,
  dueAt: "",
  lastErrorCode: null,
  outcome: "UNRESOLVED",
  acceptedAt: null,
  conflict: false,
  inboxPresent: false,
  benefitPresent: false,
  sampledAt: "before",
  eligible: true,
  blockReason: null,
  revision: "1",
  history: [],
};
const waiting: Detail = {
  ...old,
  eligible: false,
  status: "SENT",
  attempts: 1,
  sampledAt: "after",
  blockReason: "ALREADY_ACCEPTED",
  revision: "2",
  history: [
    {
      operator: "***1",
      reasonCode: "BROKER_RECOVERED",
      decision: "ACCEPTED",
      decidedAt: "now",
      oldAttempts: 6,
      blockReason: "",
    },
  ],
};
const granted: Detail = {
  ...waiting,
  outcome: "GRANTED",
  inboxPresent: true,
  benefitPresent: true,
};
function setup() {
  const detail = ref<Detail | undefined>({ ...old });
  const read = vi
    .fn<(id: string) => Promise<Detail>>()
    .mockResolvedValue(waiting);
  return {
    detail,
    read,
    ...useGrantReview(detail, read, () => "追踪号 trace"),
  };
}
beforeEach(() => {
  vi.useFakeTimers();
});
afterEach(() => {
  vi.clearAllTimers();
  vi.useRealTimers();
});
it("BUG-014 首读期间隐藏旧快照，新详情和历史一起更新", async () => {
  const { check, detail, review, read } = setup();
  read.mockResolvedValueOnce(granted);
  const done = check();
  expect(review.value?.fresh).toBe(false);
  expect(review.value?.text).toContain("已受理");
  await done;
  expect(detail.value).toEqual(granted);
  expect(review.value?.fresh).toBe(true);
  expect(review.value?.tone).toBe("success");
  expect(vi.getTimerCount()).toBe(0);
});
it("等待请求结束再计时，SENT 未决不算成功，三次截止", async () => {
  const { check, read, review } = setup();
  let finish!: (d: Detail) => void;
  read.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = resolve;
      }),
  );
  const done = check();
  await vi.advanceTimersByTimeAsync(9000);
  expect(read).toHaveBeenCalledTimes(1);
  finish({ ...waiting, status: "PENDING" });
  await done;
  await vi.advanceTimersByTimeAsync(1999);
  expect(read).toHaveBeenCalledTimes(1);
  await vi.advanceTimersByTimeAsync(5000);
  expect(read).toHaveBeenCalledTimes(2);
  await vi.advanceTimersByTimeAsync(20000);
  expect(read).toHaveBeenCalledTimes(3);
  expect(review.value?.text).toContain("待核实");
});
it("手动核对取代等待中的定时器，连点不会并发", async () => {
  const { check, read } = setup();
  await check();
  await Promise.all([check(true), check(true)]);
  await vi.runAllTimersAsync();
  expect(read).toHaveBeenCalledTimes(2);
});
it("读取失败保留受理，手动读取可以恢复", async () => {
  const { check, read, review } = setup();
  read.mockRejectedValueOnce(new Error()).mockResolvedValueOnce(granted);
  await check();
  expect(review.value?.text).toMatch(/已受理.*追踪号 trace/);
  expect(review.value?.fresh).toBe(false);
  expect(vi.getTimerCount()).toBe(0);
  await check(true);
  expect(review.value?.tone).toBe("success");
});
it.each([
  { status: "DEAD" as const },
  { outcome: "CONFLICT", conflict: true },
  { outcome: "EXPIRED" },
])("终态停止核对 %o", async (patch) => {
  const { check, read, review } = setup();
  read.mockResolvedValue({ ...waiting, ...patch });
  await check();
  expect(review.value?.tone).not.toBe("success");
  expect(vi.getTimerCount()).toBe(0);
});
it("切换事件后丢弃迟到结果并清理等待", async () => {
  const { check, detail, read, reset, review } = setup();
  await check();
  reset();
  await vi.runAllTimersAsync();
  expect(read).toHaveBeenCalledTimes(1);
  const late = check();
  reset();
  detail.value = { ...old, eventId: "other" };
  await late;
  expect(detail.value.eventId).toBe("other");
  expect(review.value).toBeUndefined();
  expect(vi.getTimerCount()).toBe(0);
});
it.each([{ eventId: "other" }, { outcome: "GRANTED" }, { eligible: true }])(
  "证据不一致不替换详情 %o",
  async (patch) => {
    const { check, detail, read, review } = setup();
    read.mockResolvedValue({ ...waiting, ...patch });
    await check();
    expect(detail.value).toEqual(old);
    expect(review.value?.fresh).toBe(false);
  },
);
