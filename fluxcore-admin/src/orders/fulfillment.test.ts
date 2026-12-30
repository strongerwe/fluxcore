import { it, expect } from "vitest";
import { tracking } from "./model";
it("单号只规范化 ASCII 字母并保留内部短横线", () => {
  expect(tracking(" sf-123 ")).toBe("SF-123");
  for (const bad of [
    "sf-12",
    "-12345",
    "12345-",
    "sf 123",
    "ß12345",
    "a".repeat(41),
  ])
    expect(tracking(bad)).toBe("");
});
