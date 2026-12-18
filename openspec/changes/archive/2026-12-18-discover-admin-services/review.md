# 本机服务发现 v1 验收记录

2026-12-18，按已批准方案实施。Gateway、User 共享可选注册配置，沿用 BOM 的 nacos-client 3.0.3，排除旧版 Logback 1.2 适配器。未改 Auth、库表和外部路由范围。

| 验收 | 证据 |
| --- | --- |
| AC-001 | JDK 25 离线 Maven verify 共 50 项通过，零跳过。默认模式八个服务独立启动并返回健康 200，固定路由回归通过。 |
| AC-002 | IDEA 重新构建解决 Gateway 入口类缺失后，使用真实 Nacos 查询专用分组，User 18082、Gateway 18080。真实 PKCE 登录后两次并发查询均为 200，跨服务 TraceId 一致，无令牌 401。网关内部路径和商城本人入口均为 404。 |
| AC-003 | 停止本机 User，SDK 查询 User 列表为空，Gateway 仍在。人员请求返回 503 DEPENDENCY_UNAVAILABLE，保留 TraceId 和 no-store。IDEA 重启 User 后相同令牌再次查询返回 200，人员数据一致。单测覆盖错误地址、注册元数据、异常、恢复和无重放。 |

没有停止共享的 Nacos 容器。注册中心异常通过测试模拟。端口白名单依赖本机进程可信，未验证生产注册身份或多机通信。切回 staff-local 并重启两服务即可回退，见[本机环境说明](../../../../doc/local-infrastructure.md)。
