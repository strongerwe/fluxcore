import { shallowRef } from "vue";
export type Source =
  | { source: "CART"; cartVersion: string }
  | { source: "DIRECT"; productId: string; skuId: string; quantity: number };
export const selection = shallowRef<Source & { benefitId?: string }>();
export const pendingKey = (id: string) => "mall.submission." + id;
export const validNo = (no: string) => /^FC[A-F0-9]{32}$/.test(no);
export const states = {
  PAID: "已支付",
  CREATING: "正在确认库存",
  PENDING_PAYMENT: "待支付",
  CLOSING: "关闭中",
  CLOSED: "已关闭",
};
export const reasons = {
  USER_CANCELLED: "已主动取消",
  BENEFIT_REJECTED: "优惠未能锁定",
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
  promotion?: {
    title: string;
    kind: "FLASH" | "COUPON";
    benefitId: string;
    expiresAt: string;
  };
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
export type Detail = {
  promotion?: {
    title: string;
    kind: "FLASH" | "COUPON";
    discountCent: number;
    subtotalCent: number;
    state: string;
    review: boolean;
  };
} & Snapshot &
  Receipt & {
    source: "CART" | "DIRECT";
    createdAt: string;
    updatedAt: string;
    deadlineAt: string | null;
    paymentState: "NONE" | "PROCESSING" | "SUCCEEDED" | "REVIEW" | "CLOSED";
    stockState: "UNKNOWN" | "RESERVED" | "CONFIRMED" | "RELEASED" | "REJECTED";
    paidAt: string | null;
    stockReview: boolean;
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

type Progress = Pick<
  Detail,
  "status" | "paymentState" | "stockState" | "stockReview" | "promotion"
>;
export const pollDelays = [2000, 3000, 5000, 10000, 10000];
export function watchTrade(d: Progress) {
  return (
    pendingStatus(d.status) ||
    d.promotion?.state === "REDEEMING" ||
    d.paymentState === "PROCESSING" ||
    (d.status === "PAID" && d.stockState === "RESERVED")
  );
}
export function progressText(d: Progress) {
  if (d.paymentState === "REVIEW")
    return "检测到模拟到账，待核对。请保留订单号。";
  if (d.status === "PAID")
    return d.stockReview
      ? "模拟支付已到账，库存待核对"
      : d.stockState === "CONFIRMED"
        ? "模拟支付已到账，库存已扣减"
        : "模拟支付已到账，库存确认中";
  if (d.status === "CLOSING") return "正在释放库存，请稍后刷新。";
  if (d.paymentState === "PROCESSING")
    return "正在核对模拟支付结果，请勿重复付款。";
  if (d.status === "PENDING_PAYMENT") return "已预占库存，到期自动关闭。";
  return "";
}
