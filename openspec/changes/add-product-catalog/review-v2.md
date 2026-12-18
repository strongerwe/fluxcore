# 商品中心 v1 · 后台验收反馈复审

沿用[首次评审](review.md)，R-01 与 R-02 维持关闭。此次仅修改 Admin 输入和站内确认，v1 快照、商城、认证页、API 和数据库不变。回退时恢复本次改动前的 Admin 构建即可，已有编码仍可使用。

- R-03 / BUG-001 已验收，已关闭（2026-12-18，6.1）。CodeInput 对类目、品牌、商品和 SKU 编码去首尾空格，将英文小写转为大写。精确搜索复用同一个输入框。仍要求 2–32 位字母、数字、下划线或短横线，超长粘贴整段校验，避免截断后误用其他编码。已保存编码仍不可改。
- R-04 / BUG-002 已验收，已关闭（2026-12-18，6.2）。DiscardDialog 用于类目和品牌抽屉、商品编辑页站内离开保护。默认聚焦继续编辑，Esc 和右上角关闭均保留输入，明确放弃才退出。浏览器刷新及关闭标签页保留原生 beforeunload。见[桌面](evidence/feedback/discard1280.png)和[手机](evidence/feedback/discard375.png)。

## 复测

Node 24.22.3、pnpm 11.25.0。新增编码测试先失败，补齐转换函数并修正 ESLint 的 Event 类型引用。Admin 下依次运行 pnpm install --offline --frozen-lockfile、pnpm lint、pnpm format:check、pnpm typecheck、pnpm test:unit 和 VITE_PRODUCT_LOCAL=true VITE_STAFF_LOCAL=true pnpm build 均通过，单测 48/48。

本机 Playwright 使用隔离身份和模拟接口，在 Chrome 1280×840、375×840 下验证。新建类目粘贴混合大小写加首尾空格，取消后按 Esc 或继续编辑仍保留输入，提交体为大写。输入小写 audio 精确查询发出 code=AUDIO。品牌按 Esc 后可放弃，商品返回列表时可继续编辑或放弃。测试定位器改为精确按钮和可见标题后两种宽度均通过。另复跑原商品界面脚本，覆盖只读、保存草稿、冲突、撤权、错误恢复和商城浏览。本轮没有写入日常数据库，真实服务联调记录沿用 M4。
