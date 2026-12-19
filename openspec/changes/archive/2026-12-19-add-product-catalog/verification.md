# 商品中心 v1 实施验证

## M1 · 2026-12-18 · 契约与数据基础

[任务清单](tasks.md) 1.1 至 1.3。已将工作文件与 v1 的 18 项 SHA-256 指纹逐一比较，一致。本阶段不启用商品路由或联调开关。

### 1.1 本人接口与客户端

[Admin OpenAPI](../../../../doc/api/admin.openapi.yaml) 的 Me.permissions 枚举解析后为原六项与三个商品权限。现有客户端按字符串数组校验并保留权限。[回归测试](../../../../fluxcore-admin/src/auth/productPermissions.test.ts)覆盖管理员及只读角色的旧响应、新响应、商品权限与人员写权限隔离、缺少本人权限时拒绝。

Admin 目录使用 Node 24.22.3、pnpm 11.25.0 和已安装依赖，依次运行 pnpm lint、pnpm format:check、pnpm typecheck、pnpm test:unit、pnpm build。全部通过，5 个测试文件共 43 项。User 真实权限发放和旧客户端联调留在 M2、M4。

### 1.2 数据库脚本

[迁移文件](../../../../fluxcore-product/src/main/resources/db/migration/V1__product_catalog.sql) SHA-256 为 `25dae55b8d6db06e9a4afc82aba8b5ac2f7ccb1fe2463c536e505023c730a79d`。JDK 25 下运行 `mvn -o -pl fluxcore-product -am verify` 成功。SQL 通过以下独立测试验证。

从根目录执行 `python3 scripts/check-product-schema.py`。需要本地 mysql:8.4 镜像。测试仅创建隔离的临时容器，停止后释放内存数据目录。[测试脚本](../../../../scripts/check-product-schema.py)已验证五表写入、初始 DRAFT 和版本 0、1 分和 999999999 分。14 项非法操作按预期返回 1062、1451、1452 或 3819。重复执行 DDL 在首表报 1050，既有表不会被替换。

### 1.3 本机迁移与授权

- 核对 Docker 端口仅映射 127.0.0.1:3306，MySQL 8.4.13，STRICT_TRANS_TABLES，utf8mb4_0900_ai_ci，服务可写。迁移前在 information_schema.schemata 和 mysql.user 中核对商品库及同前缀账号，计数均为 0。新库无历史数据需备份，保留迁移前检查结果。其他库未迁移。
- 由管理身份创建空库，独立本机迁移账号仅获该库 CREATE、REFERENCES。执行 V1 后锁定迁移账号并撤销权限。逐表比较 SHOW CREATE TABLE，忽略演练库自增计数后五表一致。
- 应用凭据仅保存于仓库忽略的本机私有配置，权限 0600。通过本机 TCP 登录应用账号，四张业务表读取均为空，可更新字段的零行 UPDATE 成功，审计零行 INSERT 成功。四次修改编码、四次 DELETE 和一次读取审计均被拒绝。SHOW GRANTS 无 DDL、DELETE 或转授权。验证未写入测试数据。
- 业务表允许 SELECT 和除自增主键外的列级 INSERT。类目和品牌可更新名称、启停、版本和更新时间。SPU 可更新名称、引用、状态、版本和更新时间。SKU 仅可更新价格、启停和更新时间。审计仅可插入非主键列。

### 回退与未验证项

MySQL DDL 逐条提交，遇错停止执行，保留原库与审计，按校验和及 SHOW CREATE TABLE 逐项比对，禁止直接重跑、删表或覆盖。需要停用时保持联调关闭并锁定应用账号。恢复原权限枚举前先确保所有调用方已停止返回商品权限。未验证真实业务写事务、锁竞争、撤权时序、查询计划与浏览器联调，本记录仅覆盖 M1。

## M2 · 2026-12-18 · 商品服务与网关

[实施清单](tasks.md) 2.1 至 2.6。18 项确认基线指纹一致。未修改服务的日常运行配置，默认保持关闭。启用方式及回退见[本机联调说明](../../../../doc/local-infrastructure.md#商品中心联调)。

### 验证命令

在项目根目录使用 JDK 25。测试进程显式加载本机已有的 Mockito 代理，网关测试需要允许绑定回环随机端口。独立数据库测试需要 Docker。

```sh
mvn -o -pl fluxcore-user,fluxcore-gateway,fluxcore-product -am \
  -DargLine="-javaagent:$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar" verify
python3 scripts/check-product-schema.py --service
```

Maven 构建成功。常规执行中 Common 4 项、Gateway 15 项、User 12 项、Product 6 项通过。跳过需要本机身份环境的 6 项 User 测试和需临时库的 4 项 Product 测试。后者在第二条命令下全部通过。临时 MySQL 8.4 还复验了 14 个约束反例和重复迁移。演练期间发现列表分页偏移量未正确绑定，改为显式传参后重新通过。

### 分项证据

| 任务 | 测试与结果 |
| --- | --- |
| 2.1 | AdminAuthenticationTest 核对两角色默认及开启商品配置的本人响应，人员权限保持原样，未更改 Auth 令牌内容。 |
| 2.2 | CatalogDefaultTest 验证默认模式无商品数据源、入口和身份客户端。CatalogAccessTest 使用受控验签及 HTTP 响应，覆盖匿名边界、消费者本人地址、无效令牌拒绝、失权 403、主体错配与复核超时 503。 |
| 2.3 | [CatalogDatabaseTest](../../../../fluxcore-product/src/test/java/io/fluxcore/product/catalog/CatalogDatabaseTest.java) 通过 MockMvc 与真实临时库验证类目及品牌维护、停用与上架竞争只有一方成功、审计冲突整笔回滚。在独立连接持有品牌行锁期间模拟撤权，放锁后请求被拒，原版本及名称不变，下一次合法操作可使用同一审计版本。 |
| 2.4 | CatalogInputTest 验证规格组合、规范化、分价和分页输入。数据库测试验证草稿、重复创建、编辑、版本冲突、禁止更换历史 SKU 编码、在线最后一款保护和重复上架。 |
| 2.5 | 以随行音箱为例，草稿详情 404，上架后最低价 19900 分，停用橙色款后仅绿色款可见且起价 22900 分，下架后详情 404、命中数归零。覆盖重复参数、未知字段及方法拒绝。 |
| 2.6 | CatalogGatewayTest 加载网关配置，逐项验证 11 个 Admin 操作和 2 个 Mall 操作固定指向 Product 18083。AdminGatewayTest 验证匿名查询、清理请求头、保留查询条件和追踪号、携带无效令牌时不降级、拒绝错误方法。 |

### 验证边界

数据库测试使用隔离容器及受限运行账号，模拟身份结果。真实 OAuth 会话下的端到端撤权时序、外部依赖中断、跨服务 TraceId、万条商品查询计划、八服务启动和双端浏览器验收保留在 M4。最后一次成功复核与数据库提交之间仍有设计中说明的跨库竞态。未将任何演练数据写入日常商品库。

## M3 · 2026-12-18 · Admin 与 Mall 商品页面

[本地配置与入口](../../../../doc/local-infrastructure.md#前端商品入口) · [后台桌面编辑](evidence/m3/edit1280.png) · [后台手机列表](evidence/m3/admin375.png) · [商城桌面列表](evidence/m3/mall1280.png) · [商城手机详情](evidence/m3/detail375.png)

### 检查与构建

两端使用 Node 24.22.3、pnpm 11.25.0 和各自已有依赖，分别执行 `pnpm lint`、`pnpm format:check`、`pnpm typecheck`、`pnpm test:unit` 和 `pnpm build`。Admin 6 个文件共 47 项测试通过，Mall 4 个文件共 33 项测试通过。两端在商品开关开启、独立预览关闭商品开关两种模式下均成功构建。独立预览访问首页和未登记的 /products 时未发出 API 请求，商品地址显示原有缺失页。全量冻结安装回归留在 M4。

### 浏览器验证

使用无头 Chrome 和 Playwright，在 1280 × 840 与 375 × 840 两个视口验证。商城使用商品模式构建，后台使用仅用于此次离线测试的模拟员工身份。所有接口响应由测试数据提供。截图来自实际 Vue 组件，未在日常应用写入测试账号或演示回退逻辑。

| 任务 | 已验证的行为 |
| --- | --- |
| 3.1 | 类目和品牌分栏、类目新建、弹窗取消、商品查询、只读隐藏编辑和直接访问编辑页拒绝。单测覆盖双开关、合法站内路径和操作权限映射。 |
| 3.2 | 新建时选择基础资料、填标价并保存草稿。编辑时三位小数阻止提交并聚焦输入，在线修改二次确认。下架预览支持 Esc 取消及确认。单测覆盖整分转换、SKU 标识、重复组合及最后一款保护。 |
| 3.3 | 409 后保留输入并查当前版本，503 后禁止自动重放并提供核对，403 后撤下编辑表单并刷新一次本人权限。 |
| 3.4 | 首页搜索、卡片列表、空结果清空、503 错误、延迟查询不覆盖最新结果。公开请求未带 Authorization。 |
| 3.5 | 空格键选绿色款显示 ¥229.00，返回列表聚焦原卡片。刷新时橙色款失效自动改选，404 后移除旧价格和选项。六类关键页面在两个宽度下均无整页横向溢出。 |

本轮未启动 IDEA 日常服务，未修改本机登录凭据或 Vite 私有配置。真实 OAuth 回跳、Gateway 转发、数据库写入和跨端同步需按 M4 复核。回退时移除两端商品开关并重启 Vite。

## M4 联调与回归（2026-12-18）

### 4.1 并发、事务与查询成本

Product 连接隔离的 MySQL 8.4.13，业务联调用 fluxcore_product，基准数据单独放入 bench。临时容器使用内存卷，切回日常配置后已停止并清理。

- 两次并发新建同名品牌分别返回 201、409。上架与停用关联资料竞争，停用成功，上架返回 409。
- 预先写入下一版本的冲突审计记录，经网关同时更新商品与规格返回 409。直连重查，商品和规格都保持原值。
- 创建后丢弃 201 的响应体，按编码查到唯一一条记录，重发返回 409。该用例只模拟客户端未读取响应体。隔离库离线时网关公开查询、直连后台写入分别返回 503，恢复后查询 200，数据未变。

在隔离空库 bench 执行 Product V1 迁移后，在 [evidence/m4](evidence/m4/) 中运行下列命令。mysql 客户端需已指向该隔离实例并能读取 performance_schema。生成 1000 个类目、1000 个品牌、1 万款商品（9000 款在线）、10 万个规格（每款启用 9 个）。

```sh
mysql --default-character-set=utf8mb4 bench < benchmark.sql
python3 measure.py | mysql --default-character-set=utf8mb4 -NBr bench
```

单连接执行与 CatalogMapper 对应的 SQL，每页 20 条。每组 33 次，去掉编号 0–2 的预热，剩余 30 次升序取第 29 个值。耗时来自 events_statements_history.TIMER_WAIT，单位换算为毫秒。见[原始样本](evidence/m4/samples.csv)和[执行计划](evidence/m4/plans.txt)。

| 场景 | 计数 ROWS_EXAMINED | 计数 P95（ms） | 列表 ROWS_EXAMINED | 列表 P95（ms） |
| --- | ---: | ---: | ---: | ---: |
| 首页 | 28000 | 10.224 | 220 | 14.889 |
| 偏移 8000 | 28000 | 11.283 | 220 | 12.345 |
| 包含“音箱”，命中 100 款 | 10200 | 4.972 | 220 | 4.800 |

列表的 220 不能代表全部工作量。EXPLAIN ANALYZE 显示先扫描 1000 个类目，通过 idx_spu_category_status 关联商品并检查品牌与规格。无关键词时内层排序接收 9000 条，深页需保留前 8020 条，关键词场景接收 100 条。外层通过 idx_sku_min_price 取每款 9 个启用规格计算起价。扩大数据规模前应重测深分页和包含匹配。以上为单机 SQL 耗时，无法推算并发下的 API P95。

### 4.2 双入口鉴权与锁后复核

通过真实 OAuth 登录员工和买家，双端本人接口均为 200。网关 18080 与直连 18083 分别验证员工后台查询、商城匿名及买家查询均为 200。跨端令牌、伪造身份头匿名访问后台、商城无效凭据均为 401，重复查询参数为 400，商城 POST 为 405。核对响应追踪号及 no-store。

在隔离库持有类目行锁，通过 performance_schema.data_lock_waits 确认写入等待后，由另一管理员降级操作者。超时场景短暂暂停本次启动的 User 约 2.1 秒并定时恢复，释放行锁触发 1500 ms 复核时限。

| 场景 | 网关 | Product 直连 | 数据库结果 |
| --- | --- | --- | --- |
| 等锁期间撤权 | 403，167 ms | 403，88 ms | 版本 0，审计 1 条 |
| 复核超时 | 503，1642 ms | 503，1630 ms | 版本 0，审计 1 条 |
| 同版本竞争 | 409，25 ms | 200，23 ms | 版本 1，审计 2 条 |

创建与成功更新的追踪号分别为 `cat_0dfd79441f2575`、`cat_40b559424228d7`，均与审计一致。测试员工已在 User 停用，保留人员和审计记录。锁后复核仍无法消除复核成功到本地事务提交之间的跨服务时间窗。

### 4.3 双端浏览器

Chrome 实连 IDEA 服务。后台 1280×840 新建音频设备类目、声屿品牌和随行音箱，草稿在商城返回 404。[后台上架](evidence/m4/published.png)后，375×840 下匿名搜索显示[起价 199 元](evidence/m4/starting-price.png)，空格键[选中绿色款 229 元](evidence/m4/green.png)。买家登录后回到详情。

两个管理员会话从同一版本编辑，先保存 209 元，后提交收到 409，保留本地 218 元并显示服务端 209 元。停用橙色款后刷新提示改选，列表[起价变为 229 元](evidence/m4/final-price.png)。下架后返回 404 并清空旧价格，重新上架恢复 229 元。商品最终版本 5，对应 6 条独立追踪号审计。延迟放行上一次真实搜索响应，结果未覆盖新查询。检查了 39 个 API 响应，公开商品请求未携带令牌。

375px 下长追踪号挤占错误标题，已移到独立小字区域。切回日常库后使用不存在的商品编号复测[不可见提示](evidence/m4/unavailable.png)、重查和返回空列表。

### 4.4 运行、回归与回退

- IDEA 核对八服务健康状态均为 UP。沿用已运行的 Auth，验证后停止本轮临时启动的 Inventory、Order、Payment、Marketing。保留 Gateway、Auth、User、Product 和两个 Vite 服务。
- Node 24.22.3、pnpm 11.25.0。双端执行 `pnpm install --offline --frozen-lockfile`、`pnpm lint`、`pnpm format:check`、`pnpm typecheck`、`pnpm test:unit` 和开启商品功能的 `pnpm build`。Admin 47 项、Mall 33 项通过，样式修改后已复跑 Mall。双端登录退出、人员查询、商城本人信息及退出后匿名浏览通过。关闭两个开关的独立预览首页无 API 请求，商品路由不可用。
- 移除前端商品开关，Gateway、Product、User 去掉 product-local 后重启，双端入口隐藏，人员权限保留，商品权限移除，网关与直连公开列表均为 404。隔离库回退前后均为 3 类目、3 品牌、3 款商品、5 个规格、21 条审计（含故障注入），版本合计 26。
- 按[本地环境说明](../../../../doc/local-infrastructure.md)恢复商品开关与日常库。网关及直连查询均为 200，公开列表总数为 0。未向日常商品库导入测试商品。
- JDK 25 下启用本地 Auth、User 配置及 FLUXCORE_MALL_TEST，执行 `mvn -o -DargLine=-javaagent:$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar verify`，68 项中通过 63 项，条件跳过 5 项。另用 `python3 scripts/check-product-schema.py --service` 在新隔离库补跑 4 项 CatalogDatabaseTest，全部通过，14 项非法写入均被拒绝。剩余 StaffTransactionTest 会在日常 User 库新增员工和审计，本轮未开启 FLUXCORE_STAFF_WRITE_TEST。

## M5 代码评审与复测（2026-12-18）

[评审报告](review.md)逐项对应 AC-001 至 AC-013。仓库根目录和 baseline/v1 内分别执行 `shasum -a 256 -c` 指向各自清单，均为 18/18。V1 迁移摘要与 M1 记录一致。

- `python3 scripts/check-product-schema.py --service` 首次新增的审计断言因运行账号没有 SELECT 权限失败。保留原授权，改由隔离容器管理连接核对，再次运行 6 项 CatalogDatabaseTest 全通过，14 项非法写入被拒绝，竞争审计为 `OFFLINE 0:CREATE:42,1:PUBLISH:42,2:UNPUBLISH:43`。临时容器自动停止。
- 使用 M4 相同 JDK 25、私有配置和离线 Maven verify 命令，70 项中 63 项通过、7 项条件跳过。上一步覆盖其中 6 项，合计 69 项通过。未启用会在日常人员库留存记录的 StaffTransactionTest。
- 两端分别执行 `pnpm test:unit`，Admin 47/47、Mall 33/33。M5 仅改测试、验证脚本和文档，冻结安装、静态检查、前端构建、真实 IDEA 联调和浏览器记录沿用 M4。

## 6. 后台验收反馈

6.1、6.2 的复测命令、结果、截图与限制见[第二轮评审](review-v2.md)。

### 6.3 同类缺陷预防

[Bug 防复发清单](../../../../doc/FluxCore-Bug防复发清单.md)记录 BUG-001 和 BUG-002 的适用场景及例外。用 openspec instructions design 和 apply 确认设计与实施均读取新规则。修正复审状态，开发验证通过不代表用户验收。

通过 pnpm exec eslint --stdin --stdin-filename src/FeedbackProbe.vue 向两端分别传入含 globalThis.confirm、window.alert 和 prompt 的 script setup。改动前未命中 no-alert，改动后每端均命中 3 次。现有退出弹窗的局部同名函数通过。两端均通过 pnpm install --offline --frozen-lockfile、lint、format:check、typecheck、test:unit 和启用商品配置的 build，Admin 48 项、Mall 33 项通过。本次仅改规范及静态检查，交互验证沿用 6.1、6.2。回退可单独撤销本次规范和 ESLint 变更，不影响已修复的页面。

### 6.4 商城搜索栏 · BUG-003

本机 Mall 开启商品功能并监听 127.0.0.1:5173。使用已有 Chrome 和 Playwright，通过 NODE_PATH 指向安装 Playwright 的 node_modules，执行 `node scripts/check-mall-search.cjs`。可用 SHOTS 指向已存在的截图目录。脚本只操作本地商城和公开查询，不写入业务数据。

修复前 375、720、768、1280px 共 16 处均测得中心偏差 5px 和输入框描边冲突。修复后增加 320、721px 和插画间距检查，6 个宽度各 3 张 Banner 及商品列表共 24 处通过。检查中心偏差不超过 0.5px、容器聚焦轮廓、按钮 Tab 焦点、页面无水平溢出、首页回车与列表按钮更新查询参数。见[截图与复审](review-v3.md)。未覆盖手机真机和其他浏览器引擎。

Mall 使用 Node 24.22.3、pnpm 11.25.0，执行 pnpm install --offline --frozen-lockfile、pnpm lint、pnpm format:check、pnpm typecheck、pnpm test:unit 和 VITE_PRODUCT_LOCAL=true pnpm build，全部通过，单测 33/33。
