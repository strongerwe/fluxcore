export const marketingEnabled = import.meta.env.VITE_MARKETING_LOCAL === "true";
export const uuid = "[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}";
export type Kind = "FLASH" | "COUPON";
export type Page<T> = { items: T[]; nextCursor: string | null };
export type Rule =
  | { productId: string; skuId: string; saleCent: number }
  | { thresholdCent: number; reductionCent: number; useUntil: string };
export const statusText = {
  DRAFT: "草稿",
  PREPARING: "准备中",
  SCHEDULED: "未开始",
  LIVE: "进行中",
  STOPPED: "已停止",
  ENDED: "已结束",
};
export const displayTime = (s: string) =>
  new Date(s).toLocaleString("zh-CN", {
    timeZone: "Asia/Shanghai",
    hour12: false,
  });
export const yuan = (n: number) => "¥" + (n / 100).toFixed(2);
export const offer = (r: Rule) =>
  "saleCent" in r
    ? "秒杀价 " + yuan(r.saleCent)
    : "满 " + yuan(r.thresholdCent) + " 减 " + yuan(r.reductionCent);
export const benefitState: Record<string, string> = {
  HOLDING: "确认库存与优惠中",
  HELD: "已锁定",
  REJECTED: "未能锁定",
  RELEASING: "解除锁定中",
  RELEASED: "已解除锁定，请查看有效期",
  REDEEMING: "权益核销中",
  REDEEMED: "已核销",
};
export type Campaign = {
  campaignId: string;
  kind: Kind;
  title: string;
  rule: Rule;
  status: keyof typeof statusText;
  startAt: string;
  endAt: string;
  available: boolean;
};

export type Benefit = {
  benefitId: string;
  campaignId: string;
  kind: Kind;
  title: string;
  rule: Rule;
  expiresAt: string;
  state: "AVAILABLE" | "LOCKED" | "USED" | "EXPIRED";
  orderNo: string | null;
};
export type Claim = {
  campaignId: string;
  title: string;
  kind: Kind;
  state: "QUEUED" | "GRANTED" | "FAILED";
  benefitId: string | null;
  reason: string | null;
  acceptedAt: string;
};
export const claimText = {
  QUEUED: "排队处理中",
  GRANTED: "已发放",
  FAILED: "发放失败",
};
export const walletText = {
  AVAILABLE: "可用",
  LOCKED: "已锁定",
  USED: "已使用",
  EXPIRED: "已过期",
};
export const publicOffer = (path: string) =>
  marketingEnabled &&
  new RegExp("^/(flash|coupons|campaigns/" + uuid + ")$").test(path);
export const privateOffer = (path: string) =>
  marketingEnabled &&
  new RegExp("^/(account/benefits|campaigns/" + uuid + "/result)$").test(path);
export const accessPath = (path: string, method: string) =>
  marketingEnabled &&
  ((method === "GET" &&
    new RegExp(
      "^marketing/(campaigns(/" +
        uuid +
        "(/claim(-feedback)?)?)?|claims|benefits(/" +
        uuid +
        ")?)$",
    ).test(path)) ||
    (method === "POST" &&
      new RegExp("^marketing/campaigns/" + uuid + "/claim$").test(path)));
export function missing(b: Benefit, total: number) {
  return "thresholdCent" in b.rule
    ? Math.max(0, b.rule.thresholdCent - total)
    : 0;
}

export type FlashFeedback =
  | { outcome: "RECORDED"; claim: Claim }
  | { outcome: "SOLD_OUT" | "ENDED" | "UNCONFIRMED" };

export function pollDelay(
  step: number,
  state: Claim["state"] | FlashFeedback["outcome"],
) {
  if (state !== "UNCONFIRMED" && state !== "QUEUED") return;
  const seconds = [1, 2, 4, 8, 15][step];
  if (seconds) return seconds * 1000 + Math.floor(Math.random() * 251);
}
