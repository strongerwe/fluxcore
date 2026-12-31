export const opsRoot = "/operations/after-sales/";
export const opsEnabled = import.meta.env.VITE_AFTER_SALES_OPS_LOCAL === "true";
export const opsPages = ["exceptions", "checks", "recoveries"] as const;
export function validOps(path: string) {
  return /^\/operations\/after-sales\/(exceptions|checks(\/AS[A-F0-9]{32})?|recoveries)$/.test(
    path,
  );
}
export function numberValid(key: string, value: string) {
  return key === "caseNo"
    ? /^AS[A-F0-9]{32}$/.test(value)
    : /^FC[A-F0-9]{32}$/.test(value);
}
export const labels: Record<string, string> = {
  REFUND: "退款",
  RESTOCK: "库存回补",
  DEAD: "发送耗尽",
  SENT: "已发送",
  PENDING: "待发送",
  REVIEW: "待核对",
  OVERDUE: "停留超时",
  UNKNOWN: "未知",
  ABSENT: "未查到",
  STALE: "采集期间状态已变化",
  CONFLICT: "证据冲突",
  MATCH: "流水匹配",
  DONE: "已消费",
  CONSISTENT: "业务证据一致",
  PROCESSING: "处理中",
  ACCEPTED: "已受理",
  RefundPayment: "退款命令",
  PaymentRefunded: "退款结果",
  RestockOrder: "回补命令",
  OrderRestocked: "回补结果",
  REFUNDING: "退款中",
  RESTOCKING: "回补中",
  COMPLETED: "售后完成",
  BROKER_RESTORED: "消息服务已恢复",
  ROUTE_REPAIRED: "路由已修复",
  PENDING_REVIEW: "待审核",
  WITHDRAWN: "已撤回",
  REJECTED: "已拒绝",
  WAIT_RETURN: "待寄回",
  WAIT_INSPECTION: "待验收",
  NOT_STARTED: "尚未进入",
};
