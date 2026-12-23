import { createClient, RequestFailure } from "../api/client";
import { productId } from "./routes";
export interface Item {
  id: string;
  name: string;
  categoryName: string;
  brandName: string;
}
export interface Card extends Item {
  minPriceCent: number;
}
export interface Sku {
  id: string;
  specs: Record<string, string>;
  priceCent: number;
}
export interface Detail extends Item {
  skus: Sku[];
}
interface FilterOption {
  id: string;
  name: string;
}
function validOptions(options: unknown): options is FilterOption[] {
  return (
    Array.isArray(options) &&
    options.every(
      (option) =>
        typeof option?.id === "string" &&
        productId(option.id) &&
        typeof option.name === "string" &&
        option.name.trim().length > 0,
    ) &&
    new Set(options.map((option) => option.id)).size === options.length
  );
}
export interface Page {
  categories?: FilterOption[];
  brands?: FilterOption[];
  items: Card[];
  page: number;
  size: number;
  total: number;
  hasMore?: boolean;
}
export function money(n: number) {
  return "¥" + Math.floor(n / 100) + "." + String(n % 100).padStart(2, "0");
}
export function pick(skus: Sku[], prior?: string) {
  return (
    skus.find((s) => s.id === prior) ??
    skus.reduce((a, b) =>
      b.priceCent < a.priceCent ||
      (a.priceCent === b.priceCent && BigInt(b.id) < BigInt(a.id))
        ? b
        : a,
    )
  );
}
const validPrice = (n: number) =>
  Number.isSafeInteger(n) && n > 0 && n <= 999999999;
const validItem = (item: Item) =>
  typeof item?.id === "string" &&
  productId(item.id) &&
  [item.name, item.categoryName, item.brandName].every(
    (s) => typeof s === "string" && !!s.trim(),
  );
export function publicProducts(request = createClient()) {
  async function read<T>(path: string, params?: unknown) {
    const { data, traceId } = await request<{ code: string; data: T }>(
      path,
      "GET",
      params,
    );
    if (data?.code !== "OK" || !data.data)
      throw new RequestFailure("http", traceId);
    return { value: data.data, traceId };
  }
  return {
    async availability(product: string, sku: string) {
      if (!productId(product) || !productId(sku))
        throw new RequestFailure("path");
      const { value, traceId } = await read<{ status: string }>(
        `products/${product}/skus/${sku}/availability`,
      );
      if (Object.keys(value).length !== 1)
        throw new RequestFailure("http", traceId);
      switch (value.status) {
        case "IN_STOCK":
          return "有货";
        case "SOLD_OUT":
          return "售罄";
        case "UNAVAILABLE":
          return "暂不可售";
        default:
          throw new RequestFailure("http", traceId);
      }
    },
    async search(page: number, q: string, filters: Record<string, string>) {
      const { value, traceId } = await read<Omit<Page, "total">>(
        "search/products",
        { page, size: 20, q, ...filters },
      );
      if (
        value.page !== page ||
        value.size !== 20 ||
        typeof value.hasMore !== "boolean" ||
        !validOptions(value.categories) ||
        !validOptions(value.brands) ||
        !Array.isArray(value.items) ||
        !value.items.every((i) => validItem(i) && validPrice(i.minPriceCent))
      )
        throw new RequestFailure("http", traceId);
      return { ...value, total: 0 };
    },
    async list(page: number, keyword: string) {
      const { value, traceId } = await read<Page>("products", {
        page,
        size: 20,
        ...(keyword ? { keyword } : {}),
      });
      if (
        value.page !== page ||
        value.size !== 20 ||
        !Number.isSafeInteger(value.total) ||
        value.total < 0 ||
        !Array.isArray(value.items) ||
        !value.items.every((i) => validItem(i) && validPrice(i.minPriceCent))
      )
        throw new RequestFailure("http", traceId);
      return value;
    },
    async detail(id: string) {
      if (!productId(id)) throw new RequestFailure("path");
      const { value, traceId } = await read<Detail>("products/" + id);
      if (
        !validItem(value) ||
        value.id !== id ||
        !Array.isArray(value.skus) ||
        !value.skus.length ||
        !value.skus.every(
          (s) =>
            typeof s?.id === "string" &&
            productId(s.id) &&
            validPrice(s.priceCent) &&
            !!s.specs &&
            typeof s.specs === "object" &&
            !Array.isArray(s.specs) &&
            Object.values(s.specs).every((v) => typeof v === "string"),
        )
      )
        throw new RequestFailure("http", traceId);
      return value;
    },
  };
}
export function illustration(category: string) {
  switch (category) {
    case "音频":
    case "音频设备":
      return { src: "/sound.svg", bg: "#fae6d7" };
    case "桌面好物":
      return { src: "/desk.svg", bg: "#e4eee9" };
    case "户外出行":
      return { src: "/travel.svg", bg: "#ececde" };
    default:
      return { src: "/favicon.svg", bg: "#f1f2ef" };
  }
}
