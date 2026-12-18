# 双前端初始化设计 · 待评审

## 范围与选型

依据[架构设计](../../../ARCHITECTURE.md)和[增量规格](specs/web-applications/spec.md)，只建立两个可演示、可单独验证的 Web 入口。采用 Vue 3、TypeScript 严格模式、Vite、Vue Router、Pinia、Axios、Element Plus、SCSS，配套 ESLint、Prettier、Vitest。当前终端报告 Node v20.19.5、pnpm 11.25.0。尚未验证两者与候选依赖的兼容性，实施前以安装、类型检查及构建结果确定版本并记录。先独立锁定依赖，出现明确复用需求后再考虑共享包。

## 文件与交互

两端分别以 `fluxcore-mall/`、`fluxcore-admin/` 为根目录，以下路径相对各自根目录。

| 文件 | 职责 |
| --- | --- |
| `package.json`、`pnpm-lock.yaml`、`vite.config.ts` | 统一脚本名，分别锁定依赖，开发服务器绑定回环地址并开启 strictPort |
| `src/main.ts`、`src/App.vue`、`src/router/index.ts` | 挂载应用、状态和路由，根路径进入本端首页，未知路径提供返回链接 |
| `src/views/HomeView.vue`、`src/views/NotFoundView.vue` | Mall 以商品浏览为主，Admin 以侧栏与工作台为主。未接入功能清楚标注，禁止伪造交易数据 |
| `src/api/client.ts`、`src/api/client.test.ts` | 封装请求路径、错误与 TraceId，模拟适配器验证跨端拒绝、错误分类和请求次数 |
| `src/router/index.test.ts` | 验证首页、未知路径与返回导航 |

商城使用 5173 和 `/api/mall/`，后台使用 5174 和 `/api/admin/`。仅允许本端相对业务路径，拒绝外部绝对 URL、路径穿越和内部接口。开发代理预留网关 18080，首页不依赖网络。401 表示需要登录，403 提示无权限，超时允许用户主动重试安全的读请求。日志不得记录令牌。真实授权、回调和服务端数据隔离由后续变更验收。无数据库、消息和存量数据迁移。

## 验收与回滚

| 场景 | 验证与判据 |
| --- | --- |
| [AC-001](specs/project-structure/spec.md) | 在未安装前端依赖时运行 `mvn clean package`，核对现有 Java 构建产物与 Reactor |
| AC-002 | 在每个应用目录依次执行 `pnpm install --frozen-lockfile`、`pnpm lint`、`pnpm format:check`、`pnpm typecheck`、`pnpm test:unit` 和 `pnpm build`，全部退出 0 |
| AC-003 | 两端各执行 `pnpm dev`，检查首页，另开商城实例确认退出且未改端口 |
| AC-004 | 在 1440 像素桌面和 390 像素商城视口检查布局、焦点、返回路径并保存截图 |
| AC-005 | 先用 Vitest 构造请求隔离和异常用例，确认失败后实现。检查适配器只接收允许的请求，写入超时只发送一次 |

保留检查命令、结果及截图。任一场景失败保持开放。回滚时停止前端进程，撤回对应前端工程及相关 README 和忽略规则的改动，再复验 Maven。保留既有 Java 服务与数据卷。

## 评审重点

确认两端各自维护锁文件、首版只做布局与请求契约、真实登录独立实施。确认前不创建实施清单或生成应用。
