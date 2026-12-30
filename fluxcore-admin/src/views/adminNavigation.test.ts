import { expect, it } from "vitest";
import { currentNavigation, visibleCenters } from "./adminNavigation";

const all = { canRead: true, canCatalog: true, canInventory: true };
it("按权限隐藏空中心并保留首个有效入口", () => {
  expect(
    visibleCenters({
      canRead: undefined,
      canCatalog: false,
      canInventory: false,
    }),
  ).toEqual([]);
  expect(
    visibleCenters({ ...all, canCatalog: false, canInventory: false }).map(
      (c) => c.label,
    ),
  ).toEqual(["管理中心"]);
  expect(
    visibleCenters({ ...all, canRead: false, canInventory: false }).map((c) =>
      c.links.map((l) => l.to),
    ),
  ).toEqual([["/products", "/product/catalog"]]);
});
it("四个入口与商品子页归属唯一，工作台不选中业务", () => {
  const groups = visibleCenters(all);
  expect(groups.map((c) => c.links.map((l) => l.label))).toEqual([
    ["人员管理"],
    ["商品管理", "类目与品牌", "库存管理"],
  ]);
  for (const center of groups)
    for (const link of center.links)
      expect(currentNavigation(groups, link.to)).toEqual({ center, link });
  for (const path of ["/products/new", "/products/2", "/products/2/edit"])
    expect(currentNavigation(groups, path)?.link.to).toBe("/products");
  for (const path of ["/", "/products-other"])
    expect(currentNavigation(groups, path)).toBeUndefined();
  expect(
    currentNavigation(
      visibleCenters({ ...all, canInventory: false }),
      "/inventory",
    ),
  ).toBeUndefined();
});
it("仅订单权限也能从独立交易中心到达查询页", () => {
  const groups = visibleCenters({
    canRead: false,
    canCatalog: false,
    canInventory: false,
    canOrders: true,
  });
  expect(groups.map((g) => g.label)).toEqual(["交易中心"]);
  expect(currentNavigation(groups, "/trade/orders")?.link.label).toBe(
    "订单查询",
  );
});
it("只有履约读权时交易中心直达发货管理", () => {
  const groups = visibleCenters({
    canRead: false,
    canCatalog: false,
    canInventory: false,
    canFulfill: true,
  });
  expect(groups.map((c) => c.links.map((l) => l.to))).toEqual([
    ["/trade/fulfillments"],
  ]);
  expect(currentNavigation(groups, "/trade/fulfillments")?.link.label).toBe(
    "发货管理",
  );
});
it("售后独立授权，详情保持交易中心选中", () => {
  const access = { canRead: false, canCatalog: false, canInventory: false };
  const groups = visibleCenters({ ...access, canAfterSales: true });
  expect(groups[0]?.links[0]?.to).toBe("/trade/after-sales");
  expect(
    currentNavigation(groups, "/trade/after-sales/AS" + "1".repeat(32))?.link
      .label,
  ).toBe("售后管理");
  expect(
    visibleCenters({ ...access, canFulfill: true })[0]?.links.map((l) => l.to),
  ).not.toContain("/trade/after-sales");
});
