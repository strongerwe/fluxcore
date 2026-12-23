export const catalogEnabled = import.meta.env.VITE_PRODUCT_LOCAL === "true";
export const productId = (id: string) =>
  /^[1-9]\d{0,18}$/.test(id) && BigInt(id) <= 9223372036854775807n;
export function validTarget(path: string) {
  if (typeof path !== "string" || path.includes("#")) return false;
  const [base, query, ...extra] = path.split("?");
  if (extra.length || !base) return false;
  const match = base.match(/^\/products\/([0-9]+)$/);
  if (base !== "/products" && !(match && productId(match[1]!))) return false;
  const params = new URLSearchParams(query);
  for (const [key, value] of params) {
    if (params.getAll(key).length !== 1) return false;
    if (import.meta.env.VITE_SEARCH_LOCAL === "true") {
      if ((key === "categoryId" || key === "brandId") && productId(value))
        continue;
      if (
        key === "sort" &&
        ["priceAsc", "priceDesc", "relevance"].includes(value)
      )
        continue;
    }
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
    return false;
  }
  return true;
}
