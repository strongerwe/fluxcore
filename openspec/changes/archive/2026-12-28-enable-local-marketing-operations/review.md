# 本机启用评审 · 2026-12-28

[批准版](design-confirmation.md)与提案、设计、前端及数据库附件、增量规格逐项一致。2026-12-28 用户确认 P1、P2 验收通过，并选择同步全部规格后归档。未改 Java、前端源码、公共默认配置或消息协议。

## AC-1501、1502 · 消费恢复

IDEA FluxCore Marketing JAR 私有启动项新增单个 VM 参数，保留原 profiles、连接、组名、原对账与秒杀配置。未开启 queue-first。按[手册](../../../../doc/local-infrastructure.md#日常-marketing-消费恢复)运行 jcmd 和 mqadmin，切换前两组各一名客户端，分别持有两个队列。切换后两组客户端标识更新。首次启动及只读、操作阶段重启后都确认目标属性为 false。

| 本机时间 | 发放队列 0、1 消费位点 | 订单权益队列 0、1 消费位点 | 有效队列合计 | 积压 / 在途 |
| --- | --- | --- | --- | --- |
| 16:50:31 | 3、1 | 2、2 | 4 | 0 / 0 |
| 16:51:01 | 3、1 | 2、2 | 4 | 0 / 0 |
| 16:51:31 | 3、1 | 2、2 | 4 | 0 / 0 |
| 16:52:31 | 3、1 | 2、2 | 4 | 0 / 0 |
| 16:55:31 | 3、1 | 2、2 | 4 | 0 / 0 |

两次后续切换复查均一致。没有新增流量，不能据此评价新消息处理耗时或故障恢复上限。故障及回退沿用[隔离演练](../2026-12-28-bound-grant-consumer-recovery/review.md)，未在日常注入故障。

## AC-1503 至 1506 · 数据和服务

- 预检首次查询误用 role，按实际 role_code 重查。员工 1 为在职 local_admin、ADMIN。MySQL 8.4.13 应用无额外角色或库级授权。mysqldump 单事务备份存于本机忽略目录 .fluxcore/ops15，verified 记录文件路径。无网络同镜像临时实例试恢复，8 张表行数逐表一致。隔离及日常执行原 V3，SHOW CREATE TABLE 一致。未执行 V2。EXPLAIN 见 ix_history、ix_due 反向扫描，空表回执查询显示无匹配常量行。
- 应用仅追加处置表 SELECT，验证后追加 INSERT。先启 Marketing，再由 User 授权。私有配置位于 .fluxcore/{marketing,user}-private.properties，Gateway 在本机 .fluxcore/day11/boot.py 通过 IDEA 启动时传入 FLUXCORE_MARKETING_MESSAGES_ENABLED=true。单独手动启动 Gateway 也须保留该环境变量。Admin 使用 .env.development.local，仅作用于开发模式。
- 更正设计现状统计口径。日常 4 条 GrantBenefit、2 条 BenefitHeld、2 条 BenefitRedeemed 共 8 条均 SENT。4 条领取为 GRANTED，前后权益 4、Inbox 8。授权后决定表仍为 0，未实际恢复任何日常事件。

## AC-1507、1508 · 浏览器及回归

- Node 24.22.3、pnpm 11.25.0。Admin 的 pnpm run lint、format:check、typecheck、test:unit、build 均通过，12 个测试文件 72 项。生产构建仅验证兼容性。
- 独立 Chrome 登录 5174，经 18081 回跳。关闭时原四中心可见且无运维入口。只读阶段仅 read，操作阶段 read 和 requeue 同时存在。两阶段均从工作台卡片、顶部切换、展开与折叠侧栏、390px 抽屉进入，刷新后仍可访问。默认 DEAD 为空，切 SENT 查详情并返回保留筛选，手机无横向溢出。已发送记录不显示恢复按钮。两轮各 9 次成功发件 GET，营销写请求 0，退出成功。
- 6174 执行 scripts/check-grant-review.cjs，最初选到已恢复的 020，等待按钮超时。换用 018 后 failure、leave、reject、revoke、readonly、logout 全部通过，浏览器拦截模拟提交。真实并发、锁、过期版本、跨员工拒绝、弹窗与回执复用见[原评审](../2026-12-28-design-marketing-message-intervention/review.md)及[丢响应回归](../2026-12-28-refresh-grant-message-after-decision/review.md)。本次未重新提交隔离写入，未使用第二个日常员工登录。

## 回滚边界

按[手册](../../../../doc/local-infrastructure.md#营销权益发件人工恢复)先关 Marketing 恢复，再撤 User 操作授权，排空后收回新增 INSERT。需要时关闭只读链路后收回新增 SELECT。保留审计与已受理发件。消费参数可单独撤销并以原组重启。私有配置只对照本机备份撤销本次新增项，避免覆盖后续调整。
