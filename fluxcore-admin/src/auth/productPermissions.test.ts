import { expect, it } from "vitest";
import { allowed } from "../api/staff";
import { identity } from "./session";

const staffRead = ["self:read", "staff:read"];
const staffAdmin = [
  ...staffRead,
  "staff:create",
  "staff:edit",
  "staff:role",
  "staff:status",
];
const productAdmin = ["product:read", "product:write", "product:publish"];

it.each([
  ["READ_ONLY", staffRead, []],
  ["ADMIN", staffAdmin, []],
  ["READ_ONLY", staffRead, ["product:read"]],
  ["ADMIN", staffAdmin, productAdmin],
] as const)("本人资料保留 %s 的实际权限 %j %j", (role, staff, product) => {
  const permissions = [...staff, ...product];
  const profile = identity(
    { id: "2", login: "staff", displayName: "测试", role, permissions },
    "staff:2",
  );
  expect(profile.permissions).toEqual([...staff, ...product]);
  for (const operation of ["create", "profile", "role", "status"] as const) {
    expect(allowed(profile.permissions, operation)).toBe(role === "ADMIN");
    expect(allowed(productAdmin, operation)).toBe(false);
  }
});

it("商品权限不能替代本人查询权限", () => {
  const data = {
    id: "2",
    login: "staff",
    displayName: "测试",
    role: "ADMIN" as const,
    permissions: productAdmin,
  };
  expect(() => identity(data, "staff:2")).toThrow();
});
