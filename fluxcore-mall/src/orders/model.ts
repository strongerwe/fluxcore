import { shallowRef } from "vue";
export type Source =
  | { source: "CART"; cartVersion: string }
  | { source: "DIRECT"; productId: string; skuId: string; quantity: number };
export const selection = shallowRef<Source>();
export const pendingKey = (id: string) => "mall.submission." + id;
export const validNo = (no: string) => /^FC[A-F0-9]{32}$/.test(no);
export const states = {
  CREATING: "正在确认库存",
  PENDING_PAYMENT: "待支付",
  CLOSING: "关闭中",
  CLOSED: "已关闭",
};
export const reasons = {
  INSUFFICIENT: "库存不足，未扣款",
  CREATE_TIMEOUT: "确认库存超时",
  PAYMENT_TIMEOUT: "待支付超时",
};
export type Address = {
  recipient: string;
  phone: string;
  province: string;
  city: string;
  district: string;
  detail: string;
};
export type Saved = Address & { id: string; isDefault: boolean };
export type Snapshot = {
  shipping: Address;
  amountCent: number;
  lines: {
    skuId: string;
    name: string;
    specs: Record<string, string>;
    quantity: number;
    unitPriceCent: number;
    lineCent: number;
  }[];
};
export type Preview = Snapshot & {
  previewId: string;
  expiresAt: string;
  freightCent: number;
  discountCent: number;
  subtotalCent: number;
};
export type Receipt = { orderNo: string; status: keyof typeof states };
export type Summary = Receipt & {
  firstItemName: string;
  totalQuantity: number;
  amountCent: number;
  createdAt: string;
};
export type Detail = Snapshot &
  Receipt & {
    source: "CART" | "DIRECT";
    createdAt: string;
    updatedAt: string;
    deadlineAt: string | null;
    closeReason: keyof typeof reasons | null;
  };
export const time = (s: string) =>
  new Date(s).toLocaleString("zh-CN", { hour12: false });
export function countdown(deadline: string, now: number) {
  const seconds = Math.max(0, Math.ceil((Date.parse(deadline) - now) / 1000));
  return [Math.floor(seconds / 60), seconds % 60]
    .map((n) => String(n).padStart(2, "0"))
    .join(":");
}
export const mask = (phone: string) =>
  phone.slice(0, 3) + "****" + phone.slice(-4);
export const pendingStatus = (s: string) => s === "CREATING" || s === "CLOSING";
