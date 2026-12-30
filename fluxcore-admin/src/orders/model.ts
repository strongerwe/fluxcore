export const ordersEnabled = import.meta.env.VITE_ORDER_LOCAL === "true";
export function normalizeOrder(value: string) {
  const id = value.trim();
  return /^fc[a-f0-9]{32}$/i.test(id) ? id.toUpperCase() : "";
}
export const states = {
  PAID: "已支付",
  CREATING: "正在确认库存",
  PENDING_PAYMENT: "待支付",
  CLOSING: "关闭中",
  CLOSED: "已关闭",
};
export type Snapshot = {
  promotion?: {
    title: string;
    kind: "FLASH" | "COUPON";
    discountCent: number;
    subtotalCent: number;
    state: string;
    review: boolean;
  };

  orderNo: string;
  status: keyof typeof states;
  stockState: "UNKNOWN" | "RESERVED" | "RELEASED" | "REJECTED" | "CONFIRMED";
  paymentState: "NONE" | "PROCESSING" | "SUCCEEDED" | "REVIEW" | "CLOSED";
  stockReview: boolean;
  paidAt: string | null;
  amountCent: number;
  createdAt: string;
  updatedAt: string;
  reservedAt: string | null;
  deadlineAt: string | null;
  closedAt: string | null;
  closeReason:
    | "BENEFIT_REJECTED"
    | "INSUFFICIENT"
    | "CREATE_TIMEOUT"
    | "PAYMENT_TIMEOUT"
    | "USER_CANCELLED"
    | null;
  lines: {
    skuId: string;
    name: string;
    specs: Record<string, string>;
    unitPriceCent: number;
    quantity: number;
    lineCent: number;
  }[];
};
export const paymentsEnabled =
  ordersEnabled && import.meta.env.VITE_PAYMENT_LOCAL === "true";
export type Payment = {
  orderNo: string;
  paymentNo: string;
  transactionNo: string | null;
  state: "PENDING" | "SUCCEEDED" | "CLOSED";
  amountCent: number;
  createdAt: string;
  updatedAt: string;
  paidAt: string | null;
  closeRequested: boolean;
};
export function comparePayment(
  o: Pick<Snapshot, "amountCent" | "status" | "stockState" | "stockReview">,
  p: Pick<Payment, "state" | "amountCent">,
) {
  if (o.amountCent !== p.amountCent) return "金额不一致，待核对";
  if (p.state === "SUCCEEDED" && ["CLOSING", "CLOSED"].includes(o.status))
    return "关单后检测到模拟到账，待核对";
  if (o.stockReview) return "库存状态待核对";
  if (p.state === "SUCCEEDED" && o.status === "PAID")
    return o.stockState === "CONFIRMED"
      ? "模拟到账与库存扣减均已确认"
      : "模拟到账，库存确认中";
  if (p.state === "CLOSED" && o.status === "CLOSED")
    return "支付与订单均已关闭";
  return "状态同步中，请稍后重新核对";
}

export const fulfillmentEnabled =
  paymentsEnabled && import.meta.env.VITE_FULFILLMENT_LOCAL === "true";
export const carriers = { SF: "顺丰", ZTO: "中通", YTO: "圆通", JD: "京东" };
export const stages = {
  READY: "待发货",
  SHIPPED: "待收货",
  RECEIVED: "已完成",
  PROCESSING: "处理中",
  REVIEW: "待核对",
};
export function tracking(value: string) {
  const raw = value.trim();
  return /^[a-zA-Z0-9][a-zA-Z0-9-]{4,38}[a-zA-Z0-9]$/.test(raw)
    ? raw.toUpperCase()
    : "";
}

export function saleTarget(path: string) {
  const [location, query, ...extra] = path.split("?");
  if (
    !location ||
    extra.length ||
    !/^\/trade\/after-sales(\/AS[A-F0-9]{32})?$/.test(location)
  )
    return false;
  if (query === undefined) return true;
  const keys = new Set<string>();
  for (const part of query.split("&")) {
    const key = part.split("=")[0];
    if (
      !key ||
      keys.has(key) ||
      !/^(state=(ALL|PENDING_REVIEW|REJECTED|WITHDRAWN|WAIT_RETURN|WAIT_INSPECTION|REFUNDING|RESTOCKING|COMPLETED|REVIEW)|orderNo=FC[A-F0-9]{32}|caseNo=AS[A-F0-9]{32})$/.test(
        part,
      )
    )
      return false;
    keys.add(key);
  }
  return !(keys.has("orderNo") && keys.has("caseNo"));
}
