## 1. 构建边界和工具链

- [ ] 1.1 [根工程] [AC-001] 在未安装前端依赖的环境用 mvn -v 核对 JDK 25，执行 mvn clean package，记录 Reactor 模块、应用 JAR 与测试结果，确认无 Node 或 pnpm 调用。
- [ ] 1.2 [Mall、Admin] [AC-002] 核对 Node、pnpm 与 Vue、Vite、Vitest 的版本要求，通过最小安装与构建选择版本，在两端记录一致的工具链约束。
- [ ] 1.3 [Mall、Admin] [AC-002] 分别创建 package.json、pnpm-lock.yaml 和 TypeScript 严格模式配置，接入 Vue 3、Pinia、路由、Element Plus、SCSS 和检查脚本。确认不跨应用导入，根目录忽略依赖、产物和本地环境文件。
- [ ] 1.4 [Mall、Admin] [AC-003] 配置各端 vite.config.ts，仅绑定回环地址，启用 strictPort，分别预留本端 API 到 18080 的开发代理。检查端口及代理规则互不混用。

## 2. 入口与请求契约

- [ ] 2.1 [Mall、Admin] [AC-004] 先在各端 src/router/index.test.ts 验证首页、未知路径、返回首页，记录失败，再接入 main.ts、App.vue 和路由并复测。
- [ ] 2.2 [Mall] [AC-004] 实现 HomeView.vue 和 NotFoundView.vue，检查购物入口、键盘焦点、返回链接和 390 像素布局，未接入功能显示说明。
- [ ] 2.3 [Admin] [AC-004] 实现侧栏、工作台与未知路由页面，验证键盘导航和返回本端首页，不展示虚构业务数据。
- [ ] 2.4 [Mall、Admin] [AC-005] 在各端 src/api/client.test.ts 使用模拟适配器，先验证本端路径、跨端、内部路径、绝对 URL 和路径穿越，记录实现前失败。
- [ ] 2.5 [Mall、Admin] [AC-005] 在 src/api/client.ts 实现路径校验，验证合法请求分别使用 /api/mall/ 和 /api/admin/，非法请求触发零次网络调用。
- [ ] 2.6 [Mall、Admin] [AC-005] 模拟 401、403 和超时，验证错误分类及 TraceId，确认写入超时仅请求一次，日志与面向用户的错误不含凭据。

## 3. 验证与回归

- [ ] 3.1 [Mall、Admin] [AC-002] 单独安装各端，在另一端无依赖时依次执行 pnpm install --frozen-lockfile、pnpm lint、pnpm format:check、pnpm typecheck、pnpm test:unit、pnpm build。记录退出码、用例数、锁文件未变及各自 dist 产物。
- [ ] 3.2 [Mall、Admin] [AC-003] 后端关闭时并行启动 pnpm dev，核对 5173 和 5174；再次启动商城应报冲突并退出，两个原页面仍可访问。
- [ ] 3.3 [Mall、Admin] [AC-004] 保存 1440 像素双端与 390 像素商城截图，记录键盘操作、无横向溢出与未知路径恢复结果。
- [ ] 3.4 [根工程] [AC-001、AC-002、AC-003] 更新 README 启动说明，复验 Maven 独立构建，核对停止前端及回滚流程不影响 Java 服务与数据卷。

## 4. 评审

- [ ] 4.1 [全变更] [AC-001 至 AC-005] 对照 v1 快照和实际差异复审，运行 openspec validate --all --strict，在 review.md 逐项记录证据、缺口和回归结果，未通过项保持开放。
