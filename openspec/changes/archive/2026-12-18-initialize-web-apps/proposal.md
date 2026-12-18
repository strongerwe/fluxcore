## Why

用户确认增加用户商城和运营后台。Day 1 的 [README](../../../README.md) 记录了八个 Java 应用，现有 project-structure 规格仅考虑 Maven 构建。需要给消费者和运营人员提供可独立验证的入口，并明确两种工具链的边界。

## What Changes

- 新建同仓独立 Web 工程，支持并行开发、单独构建、基础导航和失败反馈。
- 仅调整 Java 聚合范围表述，保留既有 JAR 与模块依赖规则。无破坏性变更。
- 不实现登录、真实 API、业务页面、购物车服务或部署设施。后续里程碑见[路线图](../../../ROADMAP.md)。

## Capabilities

### New Capabilities

- `web-applications`：两端启动、独立构建、导航和接口隔离。

### Modified Capabilities

- `project-structure`：Maven 仅聚合 Java 模块。

## Impact

新增 fluxcore-mall、fluxcore-admin 两个目录和前端工具链，补充根目录忽略规则与启动指南。无接口、事件、表结构和中间件变更。
