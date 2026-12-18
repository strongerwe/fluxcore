## Why

[撤权回归](../archive/2026-12-18-secure-web-access/review-v2.md)后一次读取 503 只有入口日志。[本次实验](investigation.md)在并发下定位到内省超时，原请求仍无法区分内省、连接等待和查询失败。需要按追踪号定位后续故障。

## What Changes

- 在本机联调模式为人员请求增加分段计时与有限的失败分类。沿用已有日志与 TraceId。
- 保持 1 秒内省超时、完整服务身份校验和每次请求的实时权限判断。不增加缓存、重试或自动降级。不改变接口、数据结构或部署方式。
- 性能优化另行评审。此次只解决无法定位失败环节的问题。

## Capabilities

### Modified Capabilities

- admin-access 增加员工请求的诊断要求，保留原有授权与错误契约。

## Impact

涉及 Gateway、Auth、User 的 staff-local 路径。无新增依赖、基础设施、前端或 SQL 迁移。增加本机日志量。
