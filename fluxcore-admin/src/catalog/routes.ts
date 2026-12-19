export const catalogEnabled = import.meta.env.VITE_PRODUCT_LOCAL === "true";
export const inventoryEnabled = import.meta.env.VITE_INVENTORY_LOCAL === "true";
export const productId = (id: string) =>
  /^[1-9]\d{0,18}$/.test(id) && BigInt(id) <= 9223372036854775807n;
export function validTarget(path: string, inventory = inventoryEnabled) {
  if (typeof path !== "string" || path.includes("#")) return false;
  const [base, query, ...extra] = path.split("?");
  if (extra.length || !base) return false;
  if (base === "/product/catalog") return query === undefined;
  const match = base.match(/^\/products\/([0-9]+)(?:\/edit)?$/);
  if (
    !(inventory && base === "/inventory") &&
    !["/products", "/products/new"].includes(base) &&
    !(match && productId(match[1]!))
  )
    return false;
  const params = new URLSearchParams(query);
  for (const [key, value] of params) {
    if (params.getAll(key).length !== 1) return false;
    if (
      key === "keyword" &&
      value.trim() &&
      Array.from(value).length <= 64 &&
      !/\p{Cc}/u.test(value)
    )
      continue;
    if (
      key === "page" &&
      /^[1-9]\d{0,9}$/.test(value) &&
      Number(value) <= 2147483647
    )
      continue;
    if (key === "code" && /^[A-Z0-9_-]{2,32}$/.test(value)) continue;
    return false;
  }
  return true;
}
