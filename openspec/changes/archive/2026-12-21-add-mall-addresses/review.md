# 收货地址 v1 实施评审 · 2026-12-20

开发验证通过。2026-12-21 用户明确验收通过。设计与快照校验见 baseline/v1/SHA256SUMS。

- AC-001、002。Gateway 和直连 User 验证匿名及员工 401，两个真实登录的隔离账号跨人删除 404，伪造头无效，归属参数 400。首条自动默认、编辑、切换、删除接替和清空通过。
- AC-003。AddressBookTest 检查事务回滚、会话版本和默认竞争。同版本首次新增实测 200 与 409。浏览器模拟 409 后保留草稿并显示现有记录，明确核对后才能再保存。
- AC-004、005。20 条后再新增 409。Chrome 从首页昵称进入，粘贴带短横线手机号、Esc 取消放弃、保存、刷新、编辑和删除通过。375、768、1440px 检查横向溢出。对应 BUG-001 输入、002 弹窗、003 布局、004 实际入口。
- MySQL 8.4.13 隔离实例添加一万名模拟买家，按 customer_id 排序查询地址命中 ix_address_owner，EXPLAIN 为 ref，估计 1 行。日常库仅增加 V3 和表级授权，登录后 GET 返回 200。
- 联合验证使用 JDK 25，隔离库启用 FLUXCORE_DAY3_TEST=isolated、员工写入与商城测试。执行 `mvn -o -pl fluxcore-cart,fluxcore-user,fluxcore-gateway -am verify` 共 41 项通过，无跳过。Mall 的 pnpm lint、format:check、typecheck、test:unit（36 项）、build 及启用全部联调开关的构建通过。浏览器复验见 scripts/check-mall-members.cjs。
- 双账号隔离实测在 API 层。浏览器未逐一模拟换号时旧请求迟到、真机软键盘遮挡。地址仅限本机合成资料。回退关闭 VITE_ADDRESS_LOCAL，撤 Gateway、User 的 address-local，保留表。
