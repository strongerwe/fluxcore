## Why

用户明确要求 Java 的 if 和 for 不再省略大括号，方便审阅控制范围。现有 StaffDirectory、MachineSecretEncoder 等有单行返回和抛错。

## What Changes

补齐存量分支和循环的大括号，写入协作规则及后续 Java 交付检查。保留原有逻辑。

## Capabilities

### Modified Capabilities

- project-structure：统一 Java 生产、测试及适配器代码的控制语句格式。

## Impact

仅 Java 源码排版及规范检查。无 API、前端、数据库、基础设施或运行依赖变更。
