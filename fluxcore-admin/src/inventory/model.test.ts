import { expect, it } from "vitest";
import { inventoryPermission, preview } from "./model";
const b = { skuId: "1", onHand: 10, reserved: 4, available: 6, version: "2" };
it("允许零建账，禁止零调整和侵占预留", () => {
  expect(preview(undefined, "0", false)?.available).toBe(0);
  expect(preview(b, "6", true)?.available).toBe(0);
  for (const q of ["0", "7", "-1", "1.5", "1e1", ""])
    expect(preview(b, q, true)).toBeUndefined();
  expect(preview(b, "999999999", false)).toBeUndefined();
});
it("锁定库存请求路径与方法", () => {
  expect(inventoryPermission("inventory/skus/1/adjustments", "POST")).toBe(
    "write",
  );
  expect(inventoryPermission("inventory/skus/1/movements", "GET")).toBe("read");
  for (const p of [
    "inventory/skus/01",
    "inventory/skus/1/adjustments",
    "inventory/skus/1/",
    "inventory/skus/1/movements/x",
  ])
    expect(inventoryPermission(p, "GET")).toBeUndefined();
});
