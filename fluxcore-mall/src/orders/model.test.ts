import { expect, it } from "vitest";
import { countdown, pendingStatus, mask, validNo } from "./model";
import { privateTarget } from "../member/routes";
it("精确放行订单路径，关闭时拒绝回跳", () => {
  const no = "FC" + "12".repeat(16);
  expect(validNo(no)).toBe(true);
  for (const path of ["/checkout", "/orders", "/orders/" + no]) {
    expect(privateTarget(path, true, true, true)).toBe(true);
    expect(privateTarget(path, true, true, false)).toBe(false);
    for (const x of ["?ownerId=3", "#x", "/", "foo"])
      expect(privateTarget(path + x, true, true, true)).toBe(false);
  }
});
it("到期只显示零，轮询仅用于非稳态", () => {
  expect(countdown(new Date(61000).toISOString(), 0)).toBe("01:01");
  expect(countdown(new Date(0).toISOString(), 1000)).toBe("00:00");
  expect(
    ["CREATING", "PENDING_PAYMENT", "CLOSING", "CLOSED"].filter(pendingStatus),
  ).toEqual(["CREATING", "CLOSING"]);
  expect(mask("13800001234")).toBe("138****1234");
});
