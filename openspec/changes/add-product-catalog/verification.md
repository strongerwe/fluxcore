# 商品中心 v1 实施验证

## M1 · 2026-12-18 · 契约与数据基础

[任务清单](tasks.md) 1.1 至 1.3。已将工作文件与 v1 的 18 项 SHA-256 指纹逐一比较，一致。本阶段不启用商品路由或联调开关。

### 1.1 本人接口与客户端

[Admin OpenAPI](../../../doc/api/admin.openapi.yaml) 的 Me.permissions 枚举解析后为原六项与三个商品权限。现有客户端按字符串数组校验并保留权限。[回归测试](../../../fluxcore-admin/src/auth/productPermissions.test.ts)覆盖管理员及只读角色的旧响应、新响应、商品权限与人员写权限隔离、缺少本人权限时拒绝。

Admin 目录使用 Node 24.22.3、pnpm 11.25.0 和已安装依赖，依次运行 pnpm lint、pnpm format:check、pnpm typecheck、pnpm test:unit、pnpm build。全部通过，5 个测试文件共 43 项。User 真实权限发放和旧客户端联调留在 M2、M4。

### 1.2 数据库脚本

[迁移文件](../../../fluxcore-product/src/main/resources/db/migration/V1__product_catalog.sql) SHA-256 为 `25dae55b8d6db06e9a4afc82aba8b5ac2f7ccb1fe2463c536e505023c730a79d`。JDK 25 下运行 `mvn -o -pl fluxcore-product -am verify` 成功。SQL 通过以下独立测试验证。

从根目录执行 `python3 scripts/check-product-schema.py`。需要本地 mysql:8.4 镜像。测试仅创建隔离的临时容器，停止后释放内存数据目录。[测试脚本](../../../scripts/check-product-schema.py)已验证五表写入、初始 DRAFT 和版本 0、1 分和 999999999 分。14 项非法操作按预期返回 1062、1451、1452 或 3819。重复执行 DDL 在首表报 1050，既有表不会被替换。

### 1.3 本机迁移与授权

- 核对 Docker 端口仅映射 127.0.0.1:3306，MySQL 8.4.13，STRICT_TRANS_TABLES，utf8mb4_0900_ai_ci，服务可写。迁移前在 information_schema.schemata 和 mysql.user 中核对商品库及同前缀账号，计数均为 0。新库无历史数据需备份，保留迁移前检查结果。其他库未迁移。
- 由管理身份创建空库，独立本机迁移账号仅获该库 CREATE、REFERENCES。执行 V1 后锁定迁移账号并撤销权限。逐表比较 SHOW CREATE TABLE，忽略演练库自增计数后五表一致。
- 应用凭据仅保存于仓库忽略的本机私有配置，权限 0600。通过本机 TCP 登录应用账号，四张业务表读取均为空，可更新字段的零行 UPDATE 成功，审计零行 INSERT 成功。四次修改编码、四次 DELETE 和一次读取审计均被拒绝。SHOW GRANTS 无 DDL、DELETE 或转授权。验证未写入测试数据。
- 业务表允许 SELECT 和除自增主键外的列级 INSERT。类目和品牌可更新名称、启停、版本和更新时间。SPU 可更新名称、引用、状态、版本和更新时间。SKU 仅可更新价格、启停和更新时间。审计仅可插入非主键列。

### 回退与未验证项

MySQL DDL 逐条提交，遇错停止执行，保留原库与审计，按校验和及 SHOW CREATE TABLE 逐项比对，禁止直接重跑、删表或覆盖。需要停用时保持联调关闭并锁定应用账号。恢复原权限枚举前先确保所有调用方已停止返回商品权限。未验证真实业务写事务、锁竞争、撤权时序、查询计划与浏览器联调，本记录仅覆盖 M1。

## M2 · 2026-12-18 · 商品服务与网关

[实施清单](tasks.md) 2.1 至 2.6。18 项确认基线指纹一致。未修改服务的日常运行配置，默认保持关闭。启用方式及回退见[本机联调说明](../../../doc/local-infrastructure.md#商品中心联调)。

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
| 2.3 | [CatalogDatabaseTest](../../../fluxcore-product/src/test/java/io/fluxcore/product/catalog/CatalogDatabaseTest.java) 通过 MockMvc 与真实临时库验证类目及品牌维护、停用与上架竞争只有一方成功、审计冲突整笔回滚。在独立连接持有品牌行锁期间模拟撤权，放锁后请求被拒，原版本及名称不变，下一次合法操作可使用同一审计版本。 |
| 2.4 | CatalogInputTest 验证规格组合、规范化、分价和分页输入。数据库测试验证草稿、重复创建、编辑、版本冲突、禁止更换历史 SKU 编码、在线最后一款保护和重复上架。 |
| 2.5 | 以随行音箱为例，草稿详情 404，上架后最低价 19900 分，停用橙色款后仅绿色款可见且起价 22900 分，下架后详情 404、命中数归零。覆盖重复参数、未知字段及方法拒绝。 |
| 2.6 | CatalogGatewayTest 加载网关配置，逐项验证 11 个 Admin 操作和 2 个 Mall 操作固定指向 Product 18083。AdminGatewayTest 验证匿名查询、清理请求头、保留查询条件和追踪号、携带无效令牌时不降级、拒绝错误方法。 |

### 验证边界

数据库测试使用隔离容器及受限运行账号，模拟身份结果。真实 OAuth 会话下的端到端撤权时序、外部依赖中断、跨服务 TraceId、万条商品查询计划、八服务启动和双端浏览器验收保留在 M4。最后一次成功复核与数据库提交之间仍有设计中说明的跨库竞态。未将任何演练数据写入日常商品库。

## M3 · 2026-12-18 · Admin 与 Mall 商品页面

[本地配置与入口](../../../doc/local-infrastructure.md#前端商品入口) · [后台桌面编辑](evidence/m3/edit1280.png) · [后台手机列表](evidence/m3/admin375.png) · [商城桌面列表](evidence/m3/mall1280.png) · [商城手机详情](evidence/m3/detail375.png)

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
