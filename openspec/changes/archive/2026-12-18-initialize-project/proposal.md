## Why

[Day 1 路线图](../../../ROADMAP.md) 要求建立可独立启动、可重复验证的工程基线。提交 `389aa8b` 已包含 [本地基础设施](../../../compose.yaml) 和 OpenSpec 工作流，但根目录没有 Maven 构建入口、服务启动类或测试。当前能连接中间件，尚不能证明 Java 工程能构建或运行。

## What Changes

- 建立统一的 Maven 构建入口、依赖与插件管理，为网关、认证中心和六个业务域提供独立启动及健康检查能力。
- 定义最小公共契约，覆盖请求追踪、响应与异常、消息信封。以可重复的验证区分构建成功、应用就绪和中间件可连接。
- 复用现有 Compose 和数据卷，排除本地凭据。验收依据为 [设计中的场景清单](design.md#验收场景)。
- 范围外包括业务接口及表结构、真实认证授权、交易流程、完整可靠消息 Starter、搜索投影、重建本机中间件。

## Capabilities

### New Capabilities

- [project-structure](specs/project-structure/spec.md) — 聚合构建、模块边界和依赖方向。
- [dependency-management](specs/dependency-management/spec.md) — Java 版本、依赖收敛和根工程验证。
- [service-bootstrap](specs/service-bootstrap/spec.md) — 独立启动、端口与健康检查。
- [infrastructure](specs/infrastructure/spec.md) — 现有服务接入验证与凭据隔离。
- [common-foundation](specs/common-foundation/spec.md) — 追踪、响应、异常和消息契约。

### Modified Capabilities

无。当前没有已有主规格。

## Impact

预计新增根 POM、子模块、启动配置和测试，更新开发说明与忽略规则。既有容器、数据、端口和业务数据模型保持不变。无存量应用接口需要迁移。涉及版本和模块布局的建议见 [设计](design.md)，待评审后实施。
