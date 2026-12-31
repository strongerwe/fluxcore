# 售后运维 v1 只读实施记录

2026-12-31 · 开发分支 0.0.1-SNAPSHOT · 基线 506f93f2 · [确认范围](design-confirmation.md) · [Admin 接口](../../../doc/api/after-sales-operations-admin.openapi.yaml)

## 本次交付

按设计末节执行只读方案。现有 RocketMQ 配置未证明专用身份可以只读四组死信且不改变位点。没有使用 Broker 管理员或试投消息。四段死信一律 UNKNOWN，decision.allowed 固定为 false，未提供 POST 或恢复按钮。即使资金和库存一致也不能据此断言没有死信。

工作台 → 运维中心 → 售后异常消息、业务一致性核查、人工处置记录。列表仅反映 Order 的异常候选，详情按案核对退款命令、退款结果、回补命令、回补结果。MySQL JSON 存储可能重排键，发端按实际投递的 JSON 重新计算用于对照的摘要，不修改原发件。收发两侧按同一事件比对，不能拿结果摘要比命令摘要。已撤回或被拒绝的案件不会借用同订单新案的流水。

## 验证记录

|范围|执行方式和证据|
|---|---|
|后端|根目录 `mvn -o -fae -pl fluxcore-order,fluxcore-gateway,fluxcore-payment,fluxcore-inventory,fluxcore-user -am test` 构建成功，80 项中 53 通过、27 条件跳过。OperationsCheckTest 7 项通过，覆盖四段闭合、单 SKU 数量差异、错金额、摘要冲突、缺失域、旧案、错误身份、撤权、路径及只读方法。|
|数据库|执行 `bash scripts/check-after-sales-ops.sh`，创建独立 MySQL 8.4 容器，使用空库迁移 Order V1–7、Payment V1–2、Inventory V1–4。三个条件测试单独启用，3/3 通过。分库账号仅 SELECT。验证超时案件 1 条、同单 21 案分页 20+1、跨筛选游标拒绝、下游拒绝凭据与空流水。查询后审计 0 条、原发件 1 条且尝试仍为 0。脚本结束停止隔离容器，保留数据。|
|执行计划|21 条合成样本上按订单倒序使用 PRIMARY 反向扫描，状态和时间过滤使用 ix_state。未证明 ix_ops_age 在真实数据量上的收益，未做性能压测。|
|Admin|Node 24.22.3、pnpm 11.25.0，fluxcore-admin 中 lint、format:check、typecheck、test:unit（78/78）、build 通过。根目录 `NODE_PATH=$PWD/.fluxcore/m5/node_modules node scripts/check-after-sales-ops-ui.mjs` 使用本机已有 Playwright 与 Chrome。1440 和 375 均通过，包含工作台、顶部或抽屉、侧栏、按单输入回车、四段布局、迟到响应、返回焦点、无权限隐藏。使用真实 Vue 组件及路由，模拟会话与接口，未使用日常令牌。|
|规范|根目录 `java scripts/CheckJavaBraces.java`、`mvn -o -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt`、`java scripts/CheckJavaOverrides.java` 通过，196 个文件零遗漏。OpenAPI YAML 解析得到五条路径，未做完整契约校验。|

## 隔离环境开关与回退

在已有售后依赖和配置上，仅隔离 Order 库应用 V7。Gateway、User、Order、Payment、Inventory 追加 after-sales-ops-local。User 配置 fluxcore.after-sales.ops.readers 员工编号列表，默认空。Order 和 Payment 共享 fluxcore.after-sales.ops.payment-key，Order 和 Inventory 共享 fluxcore.after-sales.ops.inventory-key。分别注入独立随机的 64 位小写十六进制值，不入库、不入前端。Order 固定访问隔离回环 18086 和 18084，禁止复用日常实例。Admin 已启用员工模式时额外设 VITE_AFTER_SALES_OPS_LOCAL=true。撤回先关闭前端开关并撤销读名单，再移除上述 profile 和专用凭据，保留 V7 表、审计和原始消息。

## 未验证及保留项

未做真实登录经 Gateway 到三域的全链路联调、真实超时与版本竞争注入、重登和人工验收。未完成四组 DLQ 最小权限及范围证明。写受理、幂等回执、重复投递、锁竞争、提交断连、弹窗及写后复查均保留，不能据只读测试关闭。未切换日常服务、未授权日常员工、未修改日常库。
