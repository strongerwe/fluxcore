import { RequestFailure } from "../api/client";
import { productId } from "./routes";

export type LabelType = "categories" | "brands";
export interface Label {
  id: string;
  name: string;
  code: string;
  version: number;
  enabled: boolean;
}
export interface Page<T> {
  page: number;
  size: number;
  total: number;
  items: T[];
}
export interface Summary {
  id: string;
  name: string;
  code: string;
  version: number;
  categoryId: string;
  brandId: string;
  status: "DRAFT" | "ONLINE" | "OFFLINE";
}
export interface Sku {
  id: string;
  code: string;
  priceCent: number;
  enabled: boolean;
  specs: Record<string, string>;
}
export interface Product extends Summary {
  skus: Sku[];
}
export const states = { DRAFT: "草稿", ONLINE: "已上架", OFFLINE: "已下架" };
export const codePattern = "[A-Z0-9_\\-]{2,32}";
export function normalizeCode(raw: string) {
  return raw.trim().replace(/[a-z]/g, (c) => c.toUpperCase());
}
export function permissionFor(path: string, method: string) {
  const [resource, id, op, ...extra] = path.split("/");
  if (!["products", "brands", "categories"].includes(resource!) || extra.length)
    return;
  if (id === undefined)
    return method === "GET" ? "read" : method === "POST" ? "write" : undefined;
  if (!productId(id)) return;
  if (op !== undefined)
    return resource === "products" && op === "status" && method === "PUT"
      ? "publish"
      : undefined;
  return method === "PUT"
    ? "write"
    : resource === "products" && method === "GET"
      ? "read"
      : undefined;
}
export function amount(cents: number) {
  return Math.floor(cents / 100) + "." + String(cents % 100).padStart(2, "0");
}
export function cents(raw: string) {
  if (!/^\d{1,7}(\.\d{1,2})?$/.test(raw)) return;
  const [whole, fraction = ""] = raw.split(".");
  const value = Number(whole + fraction.padEnd(2, "0"));
  if (value >= 1 && value <= 999999999) return value;
}
export function normalized(s: string) {
  return s.trim().normalize("NFC");
}
export function validName(s: string, max: number) {
  return (
    !!normalized(s) &&
    !/[\p{Cc}\p{Cs}]/u.test(s) &&
    Array.from(normalized(s)).length <= max
  );
}
export function message(e: unknown) {
  if (!(e instanceof RequestFailure)) return "请求失败，请稍后核对";
  const text =
    e.status === 404
      ? "资料不存在或已不可用"
      : e.status === 400
        ? "请核对字段、规格及金额"
        : e.kind === "conflict"
          ? "编码、版本、引用或状态冲突，请核对最新记录"
          : e.kind === "forbidden"
            ? "当前账号无权操作"
            : e.kind === "timeout"
              ? "请求超时"
              : "服务暂不可用";
  return text + (e.traceId ? " · 追踪号 " + e.traceId : "");
}
export function uncertain(e: unknown) {
  return !(e instanceof RequestFailure) || !e.status || e.status >= 500;
}
export function draft(p?: Product) {
  return {
    name: p?.name ?? "",
    code: p?.code ?? "",
    categoryId: p?.categoryId ?? "",
    brandId: p?.brandId ?? "",
    dimensions: Object.keys(p?.skus[0]?.specs ?? {}),
    rows: p?.skus.map((s) => ({
      id: s.id,
      code: s.code,
      price: amount(s.priceCent),
      enabled: s.enabled,
      values: Object.keys(p.skus[0]!.specs).map((k) => s.specs[k]!),
    })) ?? [blank()],
  };
}
export function blank() {
  return { id: "", code: "", price: "", enabled: true, values: [] as string[] };
}
export type Draft = ReturnType<typeof draft>;
export class FieldError extends Error {
  constructor(
    readonly field: string,
    msg: string,
  ) {
    super(msg);
  }
}
export function command(d: Draft, old?: Product) {
  if (!validName(d.name, 120))
    throw new FieldError("name", "商品名称需为 1–120 个字符");
  if (!old && !new RegExp("^" + codePattern + "$").test(d.code))
    throw new FieldError("code", "请检查商品编码");
  if (!productId(d.categoryId) || !productId(d.brandId))
    throw new FieldError(
      !productId(d.categoryId) ? "categoryId" : "brandId",
      "请选择类目和品牌",
    );
  const keys = d.dimensions.map(normalized);
  if (
    keys.length > 3 ||
    keys.some((k) => !validName(k, 16)) ||
    new Set(keys).size !== keys.length
  )
    throw new FieldError("dimension", "规格名称应唯一且不超过 16 字");
  if (!d.rows.length || d.rows.length > 100)
    throw new FieldError("rows", "需保留 1–100 个规格");
  const codes = new Set<string>(),
    combinations = new Set<string>();
  const skus = d.rows.map((row, i) => {
    const fail = (field: string, msg: string) =>
      new FieldError(field + i, "第 " + (i + 1) + " 行 · " + msg);
    if (
      !new RegExp("^" + codePattern + "$").test(row.code) ||
      codes.has(row.code)
    )
      throw fail("sku", "请检查 SKU 编码是否有效且唯一");
    codes.add(row.code);
    const values = keys.map((_, j) => normalized(row.values[j] ?? ""));
    const key = JSON.stringify(values);
    if (values.some((v) => !validName(v, 32)) || combinations.has(key))
      throw fail("spec", "每个值应为 1–32 字，组合不能重复");
    combinations.add(key);
    const priceCent = cents(row.price);
    if (priceCent === undefined)
      throw fail("price", "标价范围为 0.01 至 9999999.99 元，最多两位小数");
    return {
      ...(row.id ? { id: row.id } : {}),
      code: row.code,
      enabled: row.enabled,
      priceCent,
      specs: Object.fromEntries(keys.map((k, j) => [k, values[j]!])),
    };
  });
  if (old?.status === "ONLINE" && !skus.some((s) => s.enabled))
    throw new FieldError("enabled0", "停用最后一个规格前请先下架商品");
  return {
    name: normalized(d.name),
    categoryId: d.categoryId,
    brandId: d.brandId,
    skus,
    ...(old ? { version: old.version } : { code: d.code }),
  };
}
