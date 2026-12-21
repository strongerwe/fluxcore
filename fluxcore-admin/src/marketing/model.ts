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
  quota: number;
  version: string;
};

export const marketingTarget = (path: string) =>
  marketingEnabled &&
  new RegExp("^/marketing/(flash|coupons)(/(new|" + uuid + "))?$").test(path);
export function cents(s: string) {
  if (!/^(0|[1-9][0-9]{0,6})([.][0-9]{1,2})?$/.test(s)) return 0;
  const [units, fraction = ""] = s.split(".");
  return Number(units) * 100 + Number(fraction.padEnd(2, "0"));
}
