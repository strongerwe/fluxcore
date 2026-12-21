import { expect, it } from "vitest";
import { cents } from "./model";
import { currentNavigation, visibleCenters } from "../views/adminNavigation";
it("仅展示已授权的营销入口，详情高亮原菜单", () => {
  const access = { canRead: false, canCatalog: false, canInventory: false };
  expect(visibleCenters(access)).toEqual([]);
  const centers = visibleCenters({ ...access, canMarketing: true });
  expect(centers.map((c) => c.label)).toEqual(["营销中心"]);
  expect(currentNavigation(centers, "/marketing/flash/new")?.link.label).toBe(
    "秒杀活动",
  );
  expect(currentNavigation(centers, "/marketing/coupons/abc")?.link.label).toBe(
    "优惠券",
  );
});
it("按十进制校验分值", () => {
  expect(cents("159.01")).toBe(15901);
  expect(cents("0.2")).toBe(20);
  expect(cents("9.999")).toBe(0);
});
