import { expect, it } from "vitest";
import { normalizeOrder } from "./model";
it("订单号保留前导零，拒绝截断和非法字符", () => {
  const no = "fc" + "0a".repeat(16);
  expect(normalizeOrder(" " + no + " ")).toBe(no.toUpperCase());
  for (const invalid of [no + "1", no.slice(1), no.replace("0", "-")])
    expect(normalizeOrder(invalid)).toBe("");
});
