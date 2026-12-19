import { productId } from "../catalog/routes";
export const inventoryEnabled = import.meta.env.VITE_INVENTORY_LOCAL === "true";
export interface Balance {
  skuId: string;
  onHand: number;
  reserved: number;
  available: number;
  version: string;
}
export interface Movement {
  movementId: string;
  kind: "INIT" | "ADJUST" | "RESERVE" | "RELEASE" | "CONFIRM";
  beforeOnHand: number;
  beforeReserved: number;
  after: Balance;
  actor: string;
  reason: string;
  createdAt: string;
  traceId: string;
}
export function inventoryPermission(path: string, method: string) {
  const [base, section, id, op, ...more] = path.split("/");
  if (base !== "inventory" || !id || more.length) return;
  if (
    section === "receipts" &&
    method === "GET" &&
    op === undefined &&
    /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(id)
  )
    return "read";
  if (section !== "skus" || !productId(id)) return;
  if (method === "GET" && (op === undefined || op === "movements"))
    return "read";
  if (method === "POST" && (op === "initializations" || op === "adjustments"))
    return "write";
}
export function preview(
  balance: Balance | undefined,
  raw: string,
  subtract: boolean,
) {
  if (!/^\d{1,9}$/.test(raw)) return;
  const n = Number(raw);
  if (balance && !n) return;
  const delta = balance && subtract ? -n : n;
  const onHand = (balance?.onHand ?? 0) + delta,
    available = onHand - (balance?.reserved ?? 0);
  if (available < 0 || onHand > 999999999) return;
  return { onHand, available, delta };
}
