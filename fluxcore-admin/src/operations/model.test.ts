import { expect, it } from "vitest";
import { currentNavigation, visibleCenters } from "../views/adminNavigation";
import { messageAccess, operationsPath } from "./model";
const event = "11111111-0000-4000-8000-000000000001";
it("运维权限独立于营销活动入口", () => {
  const base = { canRead: false, canCatalog: false, canInventory: false };
  expect(
    visibleCenters({ ...base, canMarketing: true }).map((x) => x.label),
  ).toEqual(["营销中心"]);
  const groups = visibleCenters({ ...base, canMessages: true });
  expect(groups.map((x) => x.label)).toEqual(["运维中心"]);
  expect(currentNavigation(groups, operationsPath)?.link.label).toBe(
    "异常消息",
  );
});
it("仅允许指定方法与路径组合，写权不能绕开读权", () => {
  const path = "grant-messages/" + event;
  expect(messageAccess(path, "GET", true, false)).toBe(true);
  expect(messageAccess("grant-receipts/" + event, "GET", true, false)).toBe(
    true,
  );
  for (const [read, write] of [
    [true, false],
    [false, true],
    [false, false],
    [true, true],
  ] as const) {
    expect(messageAccess(path + "/requeue", "POST", read, write)).toBe(
      read && write,
    );
    expect(messageAccess(path + "/requeue", "GET", read, write)).toBe(false);
    expect(messageAccess(path, "POST", read, write)).toBe(false);
    expect(messageAccess(path + "/../requeue", "POST", read, write)).toBe(
      false,
    );
  }
});
