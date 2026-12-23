import { expect, it } from "vitest";
import { AxiosHeaders } from "axios";
import { createClient } from "../api/client";
import { pick, money, publicProducts } from "./products";
import { validTarget } from "./routes";
it("真实规格按价格和长 ID 选中，刷新尽量保留选择", () => {
  const rows = ["9007199254740993", "9007199254740992", "3"].map((id, i) => ({
    id,
    priceCent: i === 2 ? 22900 : 19900,
    specs: { 规格: String(i) },
  }));
  expect(pick(rows)).toBe(rows[1]);
  expect(pick(rows, "3")).toBe(rows[2]);
  expect(pick(rows, "4")).toBe(rows[1]);
  expect(money(1)).toBe("¥0.01");
});
it("公开查询无 Bearer，只允许商品 ID，拒绝空规格", async () => {
  const paths: string[] = [];
  const api = publicProducts(
    createClient(async (config) => {
      expect(config.headers.Authorization).toBeUndefined();
      paths.push(config.url!);
      return {
        config,
        status: 200,
        statusText: "OK",
        headers: new AxiosHeaders(),
        data: {
          code: "OK",
          data: config.params
            ? { page: 1, size: 20, total: 0, items: [] }
            : {
                id: "8",
                name: "商品",
                categoryName: "类目",
                brandName: "品牌",
                skus: [],
              },
        },
      };
    }),
  );
  expect((await api.list(1, "音箱")).total).toBe(0);
  await expect(api.detail("8")).rejects.toMatchObject({ kind: "http" });
  await expect(api.detail("../me")).rejects.toMatchObject({ kind: "path" });
  expect(paths).toEqual(["/api/mall/products", "/api/mall/products/8"]);
});
it("限制商城回跳范围", () => {
  expect(validTarget("/products/1?keyword=音箱&page=2")).toBe(true);
  for (const url of [
    "//other",
    "/products/../me",
    "/products?code=XX",
    "/products?page=2&page=1",
    "/products/1/edit",
  ])
    expect(validTarget(url)).toBe(false);
});
it("公开库存只接受三态白名单，不接受内部数量或非法路径", async () => {
  let value: object = { status: "IN_STOCK" };
  const api = publicProducts(
    createClient(async (config) => {
      expect(config.headers.Authorization).toBeUndefined();
      expect(config.url).toBe("/api/mall/products/1/skus/2/availability");
      return {
        config,
        status: 200,
        statusText: "OK",
        headers: new AxiosHeaders(),
        data: { code: "OK", data: value },
      };
    }),
  );
  expect(await api.availability("1", "2")).toBe("有货");
  value = { status: "SOLD_OUT" };
  expect(await api.availability("1", "2")).toBe("售罄");
  value = { status: "UNAVAILABLE" };
  expect(await api.availability("1", "2")).toBe("暂不可售");
  value = { status: "IN_STOCK", quantity: 1 };
  await expect(api.availability("1", "2")).rejects.toThrow();
  await expect(api.availability("1", "../2")).rejects.toThrow();
});
it("全文检索只带公开筛选参数，拒绝缺失分页标志", async () => {
  let good = true;
  const api = publicProducts(
    createClient(async (config) => {
      expect(config.url).toBe("/api/mall/search/products");
      expect(config.headers.Authorization).toBeUndefined();
      expect(config.params).toEqual({
        q: "手环",
        page: 2,
        size: 20,
        sort: "priceAsc",
      });
      return {
        config,
        status: 200,
        statusText: "OK",
        headers: new AxiosHeaders(),
        data: {
          code: "OK",
          data: {
            page: 2,
            size: 20,
            items: [],
            brands: [],
            categories: [],
            hasMore: good ? false : null,
          },
        },
      };
    }),
  );
  expect((await api.search(2, "手环", { sort: "priceAsc" })).hasMore).toBe(
    false,
  );
  good = false;
  await expect(
    api.search(2, "手环", { sort: "priceAsc" }),
  ).rejects.toMatchObject({ kind: "http" });
});

it("空结果仍能按名称切换筛选，拒绝无名称与重复选项", async () => {
  const brands = [{ id: "32", name: "小米" }];
  const categories = [{ id: "5", name: "智能穿戴" }];
  const api = publicProducts(
    createClient(async (config) => {
      expect(config.params).toMatchObject({ brandId: "32", categoryId: "5" });
      return {
        config,
        status: 200,
        statusText: "OK",
        headers: new AxiosHeaders(),
        data: {
          code: "OK",
          data: {
            page: 1,
            size: 20,
            items: [],
            hasMore: false,
            brands,
            categories,
          },
        },
      };
    }),
  );
  const search = () => api.search(1, "", { brandId: "32", categoryId: "5" });
  await expect(search()).resolves.toMatchObject({ brands, categories });
  brands.push({ id: "32", name: "重复" });
  await expect(search()).rejects.toMatchObject({ kind: "http" });
  brands.pop();
  categories[0]!.name = " ";
  await expect(search()).rejects.toMatchObject({ kind: "http" });
});
