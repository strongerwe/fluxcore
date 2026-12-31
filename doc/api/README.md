# FluxCore · Admin 与 Mall API 边界规范

**双端业务约定**　先按调用方确定契约，再按业务域决定服务。一个业务服务可以同时提供两端接口，每个对外操作只属于一端。本文约束后续设计，当前前端已分开路径前缀，M4 已验证 Admin 本人查询的网关与服务端独立校验，Mall 已接入消费者本人查询。

## 1. 请求应该发到哪里

| 判断项 | Admin 运营后台 | Mall 消费者商城 |
| --- | --- | --- |
| 调用者 | 后台员工 | 游客或消费者 |
| 业务路径 | `/api/admin/**` | `/api/mall/**` |
| Web 客户端 | `fluxcore-admin-web`，5174 | `fluxcore-mall-web`，5173 |
| 受众 aud | `fluxcore-admin-api` | `fluxcore-mall-api` |
| 身份 sub | `staff:<员工ID>` | `customer:<消费者ID>` |
| 登录后必需的业务 scope | `admin.access` | `mall.access` |
| 授权依据 | 员工在职状态、权限点、可管理的数据范围 | 本人身份、资源归属、业务状态 |
| 匿名业务操作 | 无 | 仅逐条登记的公开商品查询等 |
| 契约文件 | [人员管理设计](admin.md) · [Admin OpenAPI](admin.openapi.yaml) | [本人信息](mall.md) · [Mall OpenAPI](mall.openapi.yaml) |

两端可共用认证中心和网关，独立登记客户端、来源、回调和受众。身份和权限不可互换。员工本人同时是消费者时也必须以对应身份登录。拒绝将同一访问令牌签给两个业务受众。

**其他请求不归入任一端的业务 API**

- Auth 托管的登录、OIDC 发现、授权、换码、密钥发布和退出使用协议路径及标准响应。前端页面 `/login`、`/auth/callback` 也不属于业务 API。禁止新增接收登录密码的 `/api/admin/login` 或 `/api/mall/login`。
- 服务间使用 `/internal/**` 或专用协议端点，如 Auth 的令牌内省。调用必须验证服务身份。网关不对浏览器开放这些路径，员工令牌也不能充当服务凭据。
- `/actuator/**` 归运维入口。公开访问范围单独配置，不能利用任一端的业务通配路由转发。

## 2. 同一业务域如何拆分

本人查询和后台人员管理已开放。其余为规划示例。商品目录 v1 正在评审，详见 [Admin 维护](product-admin.md) 与 [Mall 浏览](product-mall.md)。

| 业务 | Admin | Mall | 数据限制 |
| --- | --- | --- | --- |
| 当前身份 | GET /api/admin/me | GET /api/mall/me | 后台返回员工权限；商城不能返回员工角色、后台菜单或内部状态 |
| 后台员工 | GET /api/admin/staff | 无对应接口 | 员工与消费者分开管理，商城没有 staff 资源 |
| 商品 | PUT /api/admin/products/{id} | GET /api/mall/products/{id} | 后台校验维护权限；商城仅展示可见商品及公开字段 |
| 订单详情 | GET /api/admin/orders/{orderNo} | GET /api/mall/orders/{orderNo} | 后台要求订单查询权限和数据范围；商城按订单 ID 与本人 ID 联合查询 |
| 下单 | 无默认代客下单能力 | POST /api/mall/orders | 消费者 ID 来自令牌，成交价由服务端重新核定 |

**以订单为例**　Mall 请求订单 42 时，服务端从已校验的主体得到消费者 ID 7，在查询和计数时都带上归属条件。订单属于他人或不存在时统一返回 404。Admin 查询同一订单必须另有订单权限，不能用人员管理的 ADMIN 角色直接获得所有订单。若将来需要代客下单，应额外设计授权、原因和审计。

## 3. 代码与契约分层

| 层级 | 分开维护 | 可以复用 |
| --- | --- | --- |
| 前端 | 各应用的 API 客户端、类型、回调与缓存 | 约定的响应外壳和错误语义 |
| Gateway | 各端独立的路径、HTTP 方法、目标服务、凭据规则和限流策略 | 追踪、错误脱敏和通用校验逻辑 |
| 服务入口 | 按服务根包划分 `api.admin`、`api.mall`、`api.internal`，各自的 Controller、请求对象、响应对象与授权策略 | 通过服务内部用例复用领域规则 |
| 领域与持久化 | 区分员工数据范围、消费者归属和内部操作权限 | 同一领域内的实体、事务、仓储与领域能力 |
| 文档与测试 | 独立 OpenAPI 文件、独立 operationId、各端正反例 | ApiResponse、TraceId 等通用约定 |

禁止在同一个 Controller 方法上同时挂载两端路径，禁止使用 `?source=admin`、客户端头或布尔参数决定是否放宽权限。禁止直接向浏览器序列化数据库实体。两端字段即使今天相同，也分别维护可写字段和返回字段白名单。禁止在商城复用后台 DTO 后仅由页面隐藏敏感字段。

## 4. 从入口到数据的检查顺序

1. **匹配路由**　显式登记“方法 + 完整路径模板 + 下游服务”，保留端前缀到下游，不跨端重写。拒绝异常编码、路径穿越及歧义路径。未登记路径 404，已知路径不支持的方法 405，预检由 CORS 策略单独处理。禁止兜底转发全部 /api 请求。
2. **验证身份**　只允许明确声明的 Mall 公开读请求匿名访问，匿名与携带无效凭据分开处理。受保护接口由 Gateway 与资源服务独立校验访问令牌类型、签名、发行方、时效、本端受众、client_id 与主体类型。错误端、ID Token、无效或缺失凭据返回 401。不得信任客户端自报的身份、角色或来源。参见 [RFC 9068 §4](https://www.rfc-editor.org/rfc/rfc9068.html#section-4)。
3. **验证权限**　检查本端业务 scope，再检查当前角色、权限点与资源范围。身份有效但无操作权返回 403。后台撤权规则以[后台契约](admin.md)为准。网关放行后服务端仍须校验，直连同样生效。
4. **限制数据**　先加入归属与数据范围约束，再查询、分页、统计、导出或写入。ES、缓存与数据库沿用同一边界。缓存键区分端、主体和授权范围，不跨用户缓存私有响应。参考 [OWASP 对象级授权](https://owasp.org/API-Security/editions/2023/en/0xa1-broken-object-level-authorization/)。
5. **输出**　仅返回本端字段。业务错误保留 HTTP 状态码与脱敏追踪号，不暴露堆栈、凭据或其他主体是否存在。不得把依赖不可用伪装成登录失效。保护策略不依赖 Vite 代理、CORS 或菜单隐藏。

## 5. 新接口评审清单

每项操作记录所属端、方法、路径、目标服务、匿名规则、受众、主体、scope、权限点、数据范围、入参与输出白名单、错误码、幂等策略、审计和 TraceId。变更同一端时核查另一端的契约是否意外改变。破坏性变更单独评审兼容与迁移，文档版本不自动增加 URL 版本段。

| 必测情形 | 预期结果 |
| --- | --- |
| 持 Mall 令牌访问已开放 Admin 接口，或持 Admin 令牌访问已开放 Mall 受保护接口 | 网关、直连资源端均 401。尚未登记的路径仍为 404 |
| 同端有效身份缺少业务 scope 或权限点 | 403，无写入 |
| Admin 只读员工调用写接口，或通过头声明自己为管理员 | 403，不信任外部声明 |
| 商城用户 B 查询 A 的订单、翻页、统计或命中缓存 | 详情 404，列表及总数不含 A 的数据 |
| 商城写请求带入 ownerId、内部价格或角色字段 | 400，未授权字段不能生效 |
| 从浏览器访问内部认证或内省接口 | 网关无对应路由；服务端拒绝非服务凭据 |
| 只修改 Admin 响应字段 | Mall 契约快照及用例无需改变，反向同理 |

真实令牌双向互拒已在网关与直连 User 验证。订单和地址已在隔离环境验证跨买家访问拒绝。

### 库存 v1

[Admin 库存契约](../../openspec/changes/archive/2026-12-19-add-inventory-management/admin.openapi.yaml)包含余额、流水、本人回执、建账和调整。前 3 项要求 inventory:read，后 2 项要求 inventory:write，数量单位为件。[Mall 可售状态](../../openspec/changes/archive/2026-12-19-add-inventory-management/mall.openapi.yaml)只对可见商品的公开 SKU 开放匿名 GET，携带身份时必须验证消费者身份。两端默认关闭，详见[联调说明](../local-infrastructure.md#库存中心本机联调)。

### 商城本人资源

[收货地址](../../openspec/changes/archive/2026-12-21-add-mall-addresses/mall.openapi.yaml)由 User 管理，[购物车](../../openspec/changes/archive/2026-12-21-introduce-cart/mall.openapi.yaml)由 Cart 管理。只从已校验的消费者身份确定归属。写入携带集合版本，冲突或网络结果不明时重新查询，由用户核对后决定下一步。员工端无代操作入口。

### 订单确认与核对

[Mall 订单接口](../../openspec/changes/archive/2026-12-20-add-order-checkout/mall.openapi.yaml)按本人试算、提交、核对提交结果、分页和查询详情。提交仅接受 previewId。202 代表已受理，待预占成功后再显示待支付。响应不明先按本人确认号查结果。另一个确认号命中已下单的购物车版本时，409 CART_ALREADY_ORDERED 携带本人 relatedOrderNo。

[Admin 订单接口](../../openspec/changes/archive/2026-12-20-add-order-checkout/admin.openapi.yaml)仅允许具备 order:read 的在职员工按完整订单号查询。订单号为 FC 后接 32 位大写十六进制字符。后台不返回收件字段。

## 主动取消与模拟支付

[Mall 本人订单操作](../../openspec/changes/archive/2026-12-21-complete-order-flow/mall.openapi.yaml)与 [Admin 只读支付核对](../../openspec/changes/archive/2026-12-21-complete-order-flow/admin.openapi.yaml)分开授权。支付结果走内部消息，不提供外部到账写入口。

## 营销权益发件处置

[Admin OpenAPI](marketing-messages-admin.openapi.yaml)覆盖异常发件列表、详情、人工恢复及本人回执。活动管理权限不授予消息处置权。Mall 仅使用既有本人领取、权益查询。操作开关和回退见[运维说明](../local-infrastructure.md#营销权益发件人工恢复)。

## 售后运维只读核查

[Admin OpenAPI](after-sales-operations-admin.openapi.yaml) 限定五个 GET 接口。员工需独立的 `after-sales-ops:read`，原售后审批和营销处置权限均不授予核查权。无 Mall 接口、无恢复写路由。

Order 按案访问支付与库存服务的 `GET /internal/after-sales/{caseNo}/evidence`。使用分域独立的 Bearer 服务凭据，传入 X-Order-No，仅支付另传 X-Payment-No。不接收请求体或查询参数。响应带 source、caseNo、orderNo、checkedAt、sent、received、original、ledger、status，库存另有 confirmed 和 restocked。仅在成功查询且无流水时返回 ABSENT。下游拒绝、超时和无法解析均按 UNKNOWN 处理。网关不代理此内部路径。
