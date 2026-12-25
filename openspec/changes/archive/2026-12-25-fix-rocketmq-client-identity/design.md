# BUG-012 · RocketMQ 同机多实例身份隔离 v1

2026-12-25 · 待评审 · [提案](proposal.md) · [增量规格](specs/rocketmq-client-identity/spec.md) · [原始实验](../2026-12-25-fix-flash-quota-recovery/review.md)

## 需求与现状

两个 Marketing JVM 在同一 IP 下使用固定实例名，Broker 上两个连接对应同一客户端 ID。一个发放队列积压两条。仅给隔离副本第二实例加后缀后，五笔发放均完成。仅营销发放已复现，其他入口为同类风险。BUG-011 处理受理前的名额恢复，已受理排队不能退还。

| 生产代码入口 | 覆盖范围 | 原名称来源 |
| --- | --- | --- |
| [ReliableChannel](../../../../fluxcore-reliable-message-starter/src/main/java/io/fluxcore/reliable/ReliableChannel.java) | Inventory 库存、Order 库存/支付/权益、Payment 支付、Marketing 发放/权益，共七条通道 | 组名加 sender 或 receiver |
| [SearchPublisher](../../../../fluxcore-reliable-message-starter/src/main/java/io/fluxcore/reliable/SearchPublisher.java) | Product、Order 搜索事件 | 主题加 publisher |
| [SearchApplication](../../../../fluxcore-search/src/main/java/io/fluxcore/search/SearchApplication.java) | 商品与订单投影消费者 | 主题加 worker |

Gateway、Auth、User、Cart 未发现直接构造此类客户端的业务入口。

## 验收场景

| AC | 操作与前置条件 | 预期结果 | 验证方法 |
| --- | --- | --- | --- |
| 1201 | 同机双 Marketing，至少两个队列，每队列有消息 | 两个独立身份，稳定后队列分配完整且无重叠 | 对照旧版和新版的 consumerConnection、consumerStatus、consumerProgress |
| 1202 | 逐通道构造两组客户端，覆盖同 JVM 和多 JVM | 名称独立，重连稳定，路由和组不变 | 构造测试、实际客户端 ID 和配置快照 |
| 1203 | 2 → 1 → 2，积压期间退出再重启，重复投递及搜索乱序 | 保留位点，最终无积压、无重复权益或版本倒退 | 核对队列位点、Outbox、Inbox、领取人、权益、搜索版本 |
| 1204 | 隔离 ACL 拒绝和单实例回退 | 未授权不能消费，恢复后原组继续 | 核对拒绝日志、位点与合法事件 |

## 方案与取舍

在现有 reliable-message-starter 内新增无状态命名工具。沿用项目 RocketMQ 5.3.2 与 JDK 25，使用原有通道和角色名称加一个完整的随机 UUID 后缀。每个客户端构造时生成一次，在 start 前通过 setInstanceName 设置。重连和每次投递不重新生成。仅实例名称变化，禁止把后缀用于业务组、事件号、幂等键或主题。

仅拼 PID 在不同容器中可能相同，同 JVM 重复创建也会冲突。手工配置编号容易漏配。随机后缀无需部署协调，代价是重启后身份变化。日志只在启动时记录通道、角色、实例名，避免将随机值作为持续监控标签。按组和队列观察积压。验证 SDK 最终客户端 ID，不能仅断言字符串不同。

## 接口、事件与故障处理

保持原事务与 Outbox、消费去重、前置状态判断、有限重试、死信和人工核对规则。搜索继续按版本处理乱序。再均衡期间允许重复投递，按事件号和业务键检查结果。连接失败沿用启动失败和资源关闭路径，不降级 ACL。已有排队优先等待原组追平，不重建组、不清位点、不批量补发。

## 联合评审范围

纯后端。Admin、Mall、Auth 页面、API、权限和网关路由无变化。回归商城本人领取结果、后台发放进度及搜索归属。BUG-004、009 涉及的入口和失败提示保持原样。BUG-007 对应各服务独立打包检查，BUG-011 覆盖队列积压时不重放名额。

## 数据库影响

沿用现有表、索引、事件和幂等约束，无迁移、无新基础设施。

## 发布、验证与回滚

先用隔离 MySQL、Redis、RocketMQ 和搜索测试索引验证。执行 Maven 受影响模块及依赖测试、两项 Java 检查、OpenSpec 严格校验。真实双 JVM 以营销为主，搜索验证双消费与版本，其他通道保留原业务集成回归。记录连接、队列、位点和最终业务数。再均衡后连续两次采样间隔 10 秒，120 秒仍未收敛则停止发布并排查。消费者多于队列时允许空闲。

共享组件随各服务重新打包。每个同机组先缩至一个旧实例，再滚动替换，单实例正常后再扩容。发现 ID 重复、队列长期无人消费、权限扩大或重复业务结果即停止扩容。回退至单个旧版，保留原组、数据、索引与位点，确认积压排空。

## 待确认事项

一次评审三个入口的命名策略、七条交易通道与两条搜索链路的兼容验证，以及单实例回退。确认后建立基线、拆分任务并实施。
