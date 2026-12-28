import { uuid } from "../marketing/model";
export const operationsEnabled = import.meta.env.VITE_GRANT_MESSAGES === "true";
export const operationsPath = "/operations/grant-messages";
export const storageKey = "grant.pending.";
export const validEvent = new RegExp("^" + uuid + "$");
export const statuses = {
  DEAD: "发送耗尽",
  PENDING: "等待发送",
  SENT: "已发送",
};
export const outcomes: Record<string, string> = {
  GRANTED: "已发放",
  EXPIRED: "券已过期",
  UNRESOLVED: "排队未决",
  CONFLICT: "证据冲突",
};
export const reasons: Record<string, string> = {
  ...outcomes,
  REQUEUE_DISABLED: "人工恢复未开放",
  ALREADY_ACCEPTED: "此事件已人工恢复过",
  NOT_EXHAUSTED: "尚未耗尽或仍有发送租约",
  INVALID_EVIDENCE: "活动或原消息不满足恢复条件",
  TOO_RECENT: "排队未满 120 秒",
  STATE_CHANGED: "证据已更新，请重新检查",
  BROKER_RECOVERED: "消息服务已恢复",
  TRANSPORT_FIXED: "发送故障已排除",
  KEY_REUSED: "请求号已被使用",
};
export type Summary = {
  eventId: string;
  claimId: string;
  campaignId: string | null;
  status: keyof typeof statuses;
  attempts: number;
  dueAt: string;
  lastErrorCode: string | null;
  outcome: string;
  acceptedAt: string | null;
};
export type Receipt = {
  eventId: string;
  requestId: string;
  decision: "ACCEPTED" | "REJECTED";
  blockReason: string;
  traceId: string;
};
export type Detail = Summary & {
  conflict: boolean;
  inboxPresent: boolean;
  benefitPresent: boolean;
  sampledAt: string;
  eligible: boolean;
  blockReason: string | null;
  revision: string;
  history: {
    operator: string;
    reasonCode: string;
    decision: string;
    decidedAt: string;
    oldAttempts: number;
    blockReason: string;
  }[];
};
export function clearPending() {
  for (const key of Object.keys(sessionStorage))
    if (key.startsWith(storageKey)) sessionStorage.removeItem(key);
}
export function messageAccess(
  path: string,
  method: string,
  read: boolean,
  write: boolean,
) {
  if (!read) return false;
  if (method === "POST")
    return (
      write && new RegExp("^grant-messages/" + uuid + "/requeue$").test(path)
    );
  return (
    method === "GET" &&
    (path === "grant-messages" ||
      new RegExp("^grant-(messages|receipts)/" + uuid + "$").test(path))
  );
}
