import { expect, it } from "vitest";
import { createMemoryHistory } from "vue-router";
import { makeRouter } from "../router";
import {
  normalizeCode,
  codePattern,
  amount,
  cents,
  command,
  draft,
  blank,
  permissionFor,
  type Product,
} from "./model";
import { validTarget } from "./routes";
const old: Product = {
  id: "9007199254740993",
  code: "S1",
  name: "音箱",
  categoryId: "1",
  brandId: "2",
  version: 3,
  status: "ONLINE",
  skus: [
    {
      id: "222",
      code: "S1-A",
      specs: { 颜色: "红" },
      enabled: true,
      priceCent: 19900,
    },
  ],
};
it("按十进制转换分价及边界", () => {
  for (const value of [1, 29, 19900, 22900, 999999999])
    expect(cents(amount(value))).toBe(value);
  for (const value of ["0", "-1", "1.234", "1e2", "99999999", "", "1."])
    expect(cents(value)).toBeUndefined();
});
it("整款编辑保留原 ID、规格及版本，禁止停用所有在售规格", () => {
  const form = draft(old);
  expect(command(form, old)).toEqual({
    name: "音箱",
    categoryId: "1",
    brandId: "2",
    version: 3,
    skus: old.skus,
  });
  form.rows[0]!.enabled = false;
  expect(() => command(form, old)).toThrow("下架");
  form.rows.push({ ...blank(), values: [" 红 "], price: "229", code: "S1-B" });
  expect(() => command(form, old)).toThrow("重复");
  form.rows[1]!.values = ["绿"];
  expect(command(form, old).skus[1]).not.toHaveProperty("id");
});
it("禁止越权路径与未登记动作", () => {
  expect(permissionFor("products/1/status", "PUT")).toBe("publish");
  expect(permissionFor("products/1", "GET")).toBe("read");
  expect(permissionFor("brands", "POST")).toBe("write");
  for (const path of [
    "staff",
    "products/1/role",
    "categories/2/status",
    "products/1/../2",
    "products/0",
    "products/1?token=1",
  ])
    expect(permissionFor(path, "PUT")).toBeUndefined();
  for (const url of [
    "//host",
    "/products/0",
    "/products/9223372036854775808",
    "/products?redirect=evil",
    "/products?page=1&page=2",
  ])
    expect(validTarget(url)).toBe(false);
});
it("商品路由要求员工模式和商品开关同时启用", async () => {
  for (const [staff, enabled] of [
    [true, false],
    [false, true],
    [true, true],
  ] as const) {
    const router = makeRouter(createMemoryHistory(), staff, enabled);
    for (const path of [
      "/product/catalog",
      "/products",
      "/products/new",
      "/products/10",
      "/products/10/edit?code=S1",
    ]) {
      await router.push(path);
      expect(!!router.currentRoute.value.meta.catalog).toBe(staff && enabled);
    }
  }
});

it("编码允许混输和粘贴，保持接口格式且不截断超长编码", () => {
  expect(normalizeCode("  DAAAzcp_aASSXXXXAASD1 ")).toBe(
    "DAAAZCP_AASSXXXXAASD1",
  );
  expect(normalizeCode(" a-b_9 ")).toBe("A-B_9");
  const valid = new RegExp("^" + codePattern + "$");
  expect(valid.test(normalizeCode("a".repeat(32)))).toBe(true);
  for (const raw of [" ", "a", "a b", "aß", "a+".repeat(2), "a".repeat(33)])
    expect(valid.test(normalizeCode(raw))).toBe(false);
});
it("库存导航仅在员工、商品和库存均启用时注册，登录回跳只接受合法检索", async () => {
  for (const [staff, products, inventory] of [
    [true, true, true],
    [false, true, true],
    [true, false, true],
    [true, true, false],
  ]) {
    const router = makeRouter(
      createMemoryHistory(),
      staff,
      products,
      inventory,
    );
    await router.push("/inventory?code=AB-9_X&page=2");
    expect(!!router.currentRoute.value.meta.catalog).toBe(
      staff && products && inventory,
    );
  }
  expect(validTarget("/inventory", false)).toBe(false);
  expect(validTarget("/inventory?keyword=音箱", true)).toBe(true);
  for (const url of [
    "/inventory/1",
    "/inventory?next=x",
    "/inventory?code=A&code=B",
  ])
    expect(validTarget(url, true)).toBe(false);
});
