import { it, expect } from "vitest";
import { missing, accessPath, type Benefit } from "./model";
it("门槛按商品小计精确到分", () => {
  const b = { rule: { thresholdCent: 20000, reductionCent: 3000 } } as Benefit;
  expect(missing(b, 19999)).toBe(1);
  expect(missing(b, 20000)).toBe(0);
  expect(missing(b, 45800)).toBe(0);
});
it("禁止管理写与身份查询注入", () => {
  expect(accessPath("marketing/campaigns", "POST")).toBe(false);
  expect(accessPath("marketing/benefits?customerId=2", "GET")).toBe(false);
  expect(accessPath("marketing/claims", "PUT")).toBe(false);
});

import { watchTrade } from "../orders/model";
import { targetPath } from "../auth/protocol";
import { marketingEnabled } from "./model";
it("活动登录回跳仅允许规范路径，不回放领取动作", () => {
  const path = "/campaigns/12345678-1234-1234-1234-123456789abc";
  expect(targetPath(path)).toBe(marketingEnabled ? path : "/");
  expect(targetPath(path + "/result")).toBe(
    marketingEnabled ? path + "/result" : "/",
  );
  for (const suffix of ["/claim", "?id=1", "#foo", "/", "/result/"])
    expect(targetPath(path + suffix)).toBe("/");
});
it("库存扣减完成后仍持续核对核销", () => {
  expect(
    watchTrade({
      status: "PAID",
      paymentState: "SUCCEEDED",
      stockReview: false,
      stockState: "CONFIRMED",
      promotion: {
        kind: "COUPON",
        state: "REDEEMING",
        title: "满减",
        subtotalCent: 200,
        discountCent: 30,
        review: false,
      },
    }),
  ).toBe(true);
});
