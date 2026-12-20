import { expect, it } from "vitest";
import { normalizePhone, validQuantity } from "./state";
import { privateTarget } from "./routes";
it("会员回跳必须精确匹配且只放行已启用功能", () => {
  for (const path of ["/account/addresses", "/cart"]) {
    expect(privateTarget(path, true, true)).toBe(true);
    expect(privateTarget(path, false, false)).toBe(false);
    for (const other of [
      path + "/",
      path + "?ownerId=1",
      path + "#a",
      "/" + path,
    ])
      expect(privateTarget(other, true, true)).toBe(false);
  }
});
it("粘贴手机号保留数字，数量拒绝隐式截断", () => {
  expect(normalizePhone(" 138-0000 0000 ")).toBe("13800000000");
  for (const n of ["1", "20", "99"]) expect(validQuantity(n)).toBe(true);
  for (const n of ["", "0", "-1", "01", "100", "1.5", "1e1"])
    expect(validQuantity(n)).toBe(false);
});
