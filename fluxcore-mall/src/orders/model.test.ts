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
import { watchTrade, progressText } from "./model";
it("区分到账、扣减和关闭后到账", () => {
  const row = {
    status: "PAID",
    stockState: "RESERVED",
    paymentState: "SUCCEEDED",
    stockReview: false,
  } as const;
  expect(watchTrade(row)).toBe(true);
  expect(progressText(row)).toContain("确认中");
  expect(watchTrade({ ...row, stockState: "CONFIRMED" })).toBe(false);
  expect(
    progressText({ ...row, status: "CLOSED", paymentState: "REVIEW" }),
  ).toContain("待核对");
  expect(
    watchTrade({ ...row, status: "CLOSED", paymentState: "PROCESSING" }),
  ).toBe(true);
});
import { orderLabel } from "./model";
it("履约状态仅在开启后展示，晚到支付保留关闭事实", () => {
  const paid = { orderNo: "FC" + "0".repeat(32), status: "PAID" as const };
  expect(orderLabel(paid, true)).toBe("已支付");
  expect(orderLabel({ ...paid, fulfillmentState: "SHIPPED" }, false)).toBe(
    "已支付",
  );
  expect(orderLabel({ ...paid, fulfillmentState: "SHIPPED" }, true)).toBe(
    "待收货",
  );
  expect(orderLabel({ ...paid, fulfillmentState: "RECEIVED" }, true)).toBe(
    "已完成",
  );
  expect(
    orderLabel({ ...paid, status: "CLOSED", fulfillmentState: "REVIEW" }, true),
  ).toContain("已关闭");
});
it("冻结后不再展示待发货", () => {
  const row = {
    orderNo: "FC" + "0".repeat(32),
    status: "PAID" as const,
    dispatchBlocked: true,
    fulfillmentState: "READY" as const,
  };
  expect(orderLabel(row, true)).toBe("暂停发货");
  expect(orderLabel({ ...row, afterSalesState: "COMPLETED" }, true)).toBe(
    "售后完成",
  );
});
