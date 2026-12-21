import { expect, it } from "vitest";
import { normalizeOrder } from "./model";
it("订单号保留前导零，拒绝截断和非法字符", () => {
  const no = "fc" + "0a".repeat(16);
  expect(normalizeOrder(" " + no + " ")).toBe(no.toUpperCase());
  for (const invalid of [no + "1", no.slice(1), no.replace("0", "-")])
    expect(normalizeOrder(invalid)).toBe("");
});
import { comparePayment } from "./model";
it("核对模拟到账与库存证据", () => {
  const p = { state: "SUCCEEDED", amountCent: 45800 } as const;
  const o = {
    status: "PAID",
    stockState: "RESERVED",
    stockReview: false,
    amountCent: 45800,
  } as const;
  expect(comparePayment(o, p)).toContain("确认中");
  expect(comparePayment({ ...o, status: "CLOSED" }, p)).toContain("待核对");
  expect(comparePayment({ ...o, amountCent: 0 }, p)).toContain("金额不一致");
  expect(comparePayment({ ...o, stockState: "CONFIRMED" }, p)).toContain(
    "均已确认",
  );
});
