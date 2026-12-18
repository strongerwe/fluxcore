import { describe, expect, it } from "vitest";
import { allowed, command, hint, normalize, type Person } from "./staff";
import { RequestFailure } from "./client";
const person: Person = {
  id: "9007199254740993",
  login: "alice",
  displayName: "员工",
  enabled: true,
  role: "READ_ONLY",
  rowVersion: 8,
  createdAt: "",
  updatedAt: "",
};
const fields = {
  login: " Alice ",
  displayName: " 李明 ",
  role: "ADMIN" as const,
  initialPassword: "  initial phrase  ",
};
describe("人员操作", () => {
  it("规范化登录名并保留完整密码", () => {
    expect(command({ kind: "create" }, fields)).toEqual({
      method: "POST",
      path: "staff",
      body: { ...fields, displayName: "李明", login: "alice" },
    });
    expect(() => normalize("用户")).toThrow();
    expect(() =>
      command({ kind: "create" }, { ...fields, initialPassword: "short" }),
    ).toThrow();
  });
  it("按字符数校验显示名", () => {
    expect(() =>
      command(
        { kind: "profile", person },
        { ...fields, displayName: "🌿".repeat(64) },
      ),
    ).not.toThrow();
    expect(() =>
      command(
        { kind: "profile", person },
        { ...fields, displayName: "🌿".repeat(65) },
      ),
    ).toThrow();
  });
  it("更新只发送对应字段和版本，保留大整数 ID", () => {
    for (const kind of ["profile", "role", "status"] as const) {
      const change = {
        profile: { displayName: "李明" },
        role: { role: "ADMIN" },
        status: { enabled: false },
      }[kind];
      expect(command({ kind, person }, fields)).toEqual({
        method: "PUT",
        path: "staff/9007199254740993/" + kind,
        body: { ...change, rowVersion: 8 },
      });
    }
  });
  it("按权限点显示操作", () => {
    for (const op of ["create", "profile", "role", "status"] as const)
      expect(allowed(["staff:read"], op)).toBe(false);
    expect(allowed(["staff:edit"], "profile")).toBe(true);
    expect(allowed(["staff:edit"], "role")).toBe(false);
  });
  it("标明版本冲突与写入结果未知，保留追踪号", () => {
    expect(
      hint(
        new RequestFailure("conflict", "trace-1", 409, "STALE_VERSION"),
        true,
      ),
    ).toContain("刷新列表后重新确认 · 追踪号 trace-1");
    expect(hint(new RequestFailure("timeout"), true)).toContain("先查询");
    expect(hint(new RequestFailure("timeout"))).not.toContain("操作结果未确认");
  });
});
