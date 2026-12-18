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
