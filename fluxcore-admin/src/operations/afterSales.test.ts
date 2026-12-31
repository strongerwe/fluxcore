import { expect, it } from "vitest";
import { visibleCenters, currentNavigation } from "../views/adminNavigation";
import { validOps, numberValid, opsRoot, opsPages } from "./afterSales";
const base = {
  canRead: false,
  canInventory: false,
  canCatalog: false,
  canAfterSales: true,
  canMessages: true,
};
const sale = "AS" + "A".repeat(32);
it("售后审批及营销运维不继承售后核查", () => {
  expect(
    visibleCenters(base)
      .flatMap((c) => c.links)
      .some((l) => validOps(l.to)),
  ).toBe(false);
  const centers = visibleCenters({
    ...base,
    canMessages: false,
    canSaleOps: true,
  });
  expect(
    centers.find((c) => c.label === "运维中心")?.links.map((l) => l.to),
  ).toEqual(opsPages.map((p) => opsRoot + p));
  expect(currentNavigation(centers, opsRoot + "checks/" + sale)?.link.to).toBe(
    opsRoot + "checks",
  );
});
it("拒绝路径拼接、查询串和错误编号类型", () => {
  const path = opsRoot + "checks/" + sale;
  expect(validOps(path)).toBe(true);
  for (const suffix of ["/", "?token=x", "/recoveries", "%2F", "#x"])
    expect(validOps(path + suffix)).toBe(false);
  expect(numberValid("caseNo", sale)).toBe(true);
  expect(numberValid("orderNo", sale)).toBe(false);
  expect(numberValid("orderNo", "FC" + "A".repeat(32))).toBe(true);
});
