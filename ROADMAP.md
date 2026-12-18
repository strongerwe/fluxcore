# 七周计划（约 120 小时）
按可验证的里程碑推进。时间预算为规划假设。
| 周 | 小时 | 重点 | 验收 |
|---|---:|---|---|
| 1 | 18 | 骨架、Compose、认证授权、基础交易模型 | 构建通过、健康检查、授权码/PKCE及资源授权演示 |
| 2 | 22 | Outbox、Saga、RocketMQ、订单库存支付闭环 | 重复消息、宕机恢复、补偿与对账测试 |
| 3 | 18 | 秒杀、优惠券、Redis、MQ积压 | 不超卖、不重复领取、压测基线 |
| 4 | 18 | 限流熔断隔离、ES 商品及订单投影 | 治理前后对比、乱序及索引重建验证 |
| 5 | 16 | JVM/虚拟线程、SQL、可观测性、故障演练 | 延迟分位数、吞吐、资源与恢复报告 |
| 6 | 16 | Spring AI、MCP、Harness | 只读诊断、证据链、权限及评估用例 |
| 7 | 12 | 源码复盘、ADR、项目演示 | 可演示项目、故障案例及复盘清单 |

## Day 1（2–3 小时）
- [x] 建立 GitHub 仓库 `strongerwe/fluxcore`。
- [x] 在根目录初始化 OpenSpec 并配置 Codex。
- [x] 创建 `initialize-project`，明确需求、设计、任务和验收标准。
- [x] 校验版本矩阵，记录官方依据和最小构建结果。
- [x] 完成提案与版本评审，确认后开始编码。
- [x] 创建 Maven 父工程与服务骨架、健康接口。
- [x] Compose 配置 MySQL、Redis、Nacos、RocketMQ、ES；分批启动。
- [x] 基础响应、异常、日志、消息信封；不做完整 Starter。
- [x] 构建、健康检查、记录失败项；验收后归档 OpenSpec 变更并按授权提交。

## 学习实验
每个实验记录假设、环境、故障注入、指标、方案、源码入口、结果、局限。重点：RocketMQ CommitLog/ConsumeQueue/回查/重试；Redis Lua、锁续期与失效；Sentinel 限流与熔断；ES Lucene/倒排/Refresh/Merge；HTTP 代理、连接池及虚拟线程；Spring Security 过滤器链。
Seata AT/TCC、RocketMQ 事务消息、WebClient 对比、灰度、Kubernetes、向量检索按余量安排；不得为覆盖技术而牺牲主链路。
