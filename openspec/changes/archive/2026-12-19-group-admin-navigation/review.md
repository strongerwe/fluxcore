# Admin 中心导航 v2 评审 · 2026-12-19

## 对照与结果

在 0.0.1-SNAPSHOT 核对 v2 的 4 项 SHA-256。StaffView、_navigation.scss 与 adminNavigation.ts 复用会话开关及路由。工作台、顶部、侧栏和抽屉共用过滤结果。保持静态演示模式、业务授权、路由、数据及接口不变。无营销占位。

| 场景 | 检查与证据 |
| --- | --- |
| AC-001 / BUG-004 | 真实登录后返回工作台，四个快捷入口逐项打开并核对标题、路径及面包屑。顶部切换后管理中心仅人员，商品中心默认商品管理，折叠后可进入类目与品牌及库存。手机抽屉逐项直达。 |
| AC-002 | 单测覆盖禁库存与空分组，浏览器过滤本人权限模拟仅人员、无业务、库存只读及失权。库存只读无表单。未更改服务端授权，未用独立只读账号写入。 |
| AC-003 | 从 /products/new?code=AB 登录回跳、刷新、检查中心和菜单。商品详情与编辑归属由单测覆盖。 |
| AC-004 | Chrome 375、960、961、1440px 检查无横向溢出。折叠后 Enter 导航，抽屉 Esc 恢复焦点，成功后关闭。 |
| AC-005 / BUG-002 | 商品草稿跨中心取消后仍在商品中心并保留内容。库存抽屉取消放弃后数量不变。模拟失权后库存导航消失且原页拒绝。 |

## 复验

- Admin 使用现有锁文件和依赖，Node v24.22.3、pnpm 11.25.0。pnpm lint、pnpm format:check、pnpm typecheck、pnpm test:unit（8 文件 53 项）及 VITE_STAFF_LOCAL=true VITE_PRODUCT_LOCAL=true VITE_INVENTORY_LOCAL=true pnpm build 全通过。未更改依赖或重装。
- 根目录使用本机 Playwright 和 Chrome，执行 NODE_PATH=$PWD/.fluxcore/m5/node_modules node scripts/check-admin-navigation.cjs 及同环境 node scripts/check-inventory-ui.cjs 2 均通过。Mall 商品 2 单规格，验证查询失败与重试，未覆盖多规格切换。未提交业务写入。
- 初测 ESLint 提示浏览器全局引用，改用 globalThis。浏览器发现监听早于路由初始化导致登录空白，已调整顺序并重跑。权限模拟首次缺少 self:read，保留身份必需权限后复验通过。
- openspec validate --all --strict --no-interactive 通过 11 项。git diff --check 通过。

## 剩余风险和回滚

移动端使用桌面 Chrome 视口模拟，尚未真机验证。后续新增入口需扩展四处入口回归。若出现导航阻断，回退本次 Admin 及脚本变更并重新构建，数据库无需处理。等待用户验收，暂不归档。
