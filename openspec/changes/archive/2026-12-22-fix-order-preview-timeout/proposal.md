## Why

BUG-007 来自 Day 4 商城验收。运行时强制重建普通 JAR 后，Order 仍打开的文件从 101822343 字节变为 96435 字节，JVM 延迟加载类失败，直购和购物车预览均在约 5 秒后返回 503。单独重启下游不复现。

## What Changes

- 隔离普通包与可执行包，验证九个应用运行时重建的可读性和订单业务路径，记录预览分段耗时。
- 不调整超时、业务行为、依赖版本和启动命令。无破坏性变更，已损坏的进程需重启。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- service-bootstrap 增加运行中重新打包的验证要求。

## Impact

九个 Spring Boot 模块、订单预览诊断、构建检查和运维文档。共享库产物、接口、事件及存储保持兼容。
