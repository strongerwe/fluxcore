import { RequestFailure } from "./client";

export type Role = "ADMIN" | "READ_ONLY";
export interface Person {
  id: string;
  login: string;
  displayName: string;
  role: Role;
  enabled: boolean;
  rowVersion: number;
  createdAt: string;
  updatedAt: string;
}
export interface StaffPage {
  items: Person[];
  total: number;
  page: number;
  size: number;
}
export type Operation = "create" | "profile" | "role" | "status";
export type Edit =
  { kind: "create" } | { kind: Exclude<Operation, "create">; person: Person };
export const roles = { ADMIN: "管理员", READ_ONLY: "只读人员" };
export function allowed(permissions: string[], kind: Operation) {
  return permissions.includes("staff:" + (kind === "profile" ? "edit" : kind));
}
export function normalize(value: string) {
  const login = value.trim();
  if (!/^[A-Za-z0-9_-]{3,64}$/.test(login))
    throw new Error("登录名需为 3–64 位字母、数字、下划线或连字符");
  return login.toLowerCase();
}
export function command(
  edit: Edit,
  values: {
    login: string;
    displayName: string;
    role: Role;
    initialPassword: string;
  },
) {
  const displayName = values.displayName.trim();
  if (
    (edit.kind === "profile" || edit.kind === "create") &&
    (!displayName || Array.from(displayName).length > 64)
  )
    throw new Error("显示名需为 1–64 个字符");
  if (edit.kind === "create") {
    const login = normalize(values.login);
    const { initialPassword, role } = values;
    const length = Array.from(initialPassword).length;
    if (!initialPassword.trim() || length < 15 || length > 128)
      throw new Error("初始密码需为 15–128 个字符");
    return {
      path: "staff",
      method: "POST" as const,
      body: { login, displayName, initialPassword, role },
    };
  }
  const { id, rowVersion, enabled } = edit.person;
  const change =
    edit.kind === "profile"
      ? { displayName }
      : edit.kind === "role"
        ? { role: values.role }
        : { enabled: !enabled };
  return {
    path: "staff/" + id + "/" + edit.kind,
    method: "PUT" as const,
    body: { rowVersion, ...change },
  };
}
export function hint(error: unknown, write = false) {
  if (!(error instanceof RequestFailure)) return "请求失败，请重新查询";
  const messages: Record<string, string> = {
    LOGIN_EXISTS: "登录名已存在，请更换登录名",
    SELF_LOCKOUT: "不能停用自己或撤销自己的管理员权限",
    STALE_VERSION: "人员信息已变更，请刷新列表后重新确认",
    STAFF_NOT_FOUND: "找不到该员工，请刷新列表",
    INVALID_ARGUMENT: "请检查输入内容，避免使用常见弱密码",
  };
  const failures: Record<string, string> = {
    forbidden: "没有操作权限，已重新查询当前权限",
    unavailable: "服务暂不可用，请稍后重新查询",
    limited: "请求过于频繁，请稍后重新查询",
    timeout: "请求超时",
    network: "网络连接失败",
  };
  const uncertain = write && (!error.status || error.status >= 500);
  return (
    (messages[error.code ?? ""] ?? failures[error.kind] ?? "请求失败") +
    (uncertain ? "。操作结果未确认，请先查询再决定是否重试" : "") +
    (error.traceId ? " · 追踪号 " + error.traceId : "")
  );
}
