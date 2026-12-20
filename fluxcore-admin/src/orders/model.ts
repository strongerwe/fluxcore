export const ordersEnabled = import.meta.env.VITE_ORDER_LOCAL === "true";
export function normalizeOrder(value: string) {
  const id = value.trim();
  return /^fc[a-f0-9]{32}$/i.test(id) ? id.toUpperCase() : "";
}
export const states = {
  CREATING: "正在确认库存",
  PENDING_PAYMENT: "待支付",
  CLOSING: "关闭中",
  CLOSED: "已关闭",
};
export type Snapshot = {
  orderNo: string;
  status: keyof typeof states;
  stockState: "UNKNOWN" | "RESERVED" | "RELEASED" | "REJECTED";
  amountCent: number;
  createdAt: string;
  updatedAt: string;
  reservedAt: string | null;
  deadlineAt: string | null;
  closedAt: string | null;
  closeReason: "INSUFFICIENT" | "CREATE_TIMEOUT" | "PAYMENT_TIMEOUT" | null;
  lines: {
    skuId: string;
    name: string;
    specs: Record<string, string>;
    unitPriceCent: number;
    quantity: number;
    lineCent: number;
  }[];
};
