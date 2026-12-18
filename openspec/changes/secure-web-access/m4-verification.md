# M4 · Gateway 与 User 本人接口验证

2026-12-18，在 0.0.1-SNAPSHOT 验证 AC-001、003、011、012 的后端部分。入口为 `GET http://127.0.0.1:18080/api/admin/me`，直连验证地址为 `GET https://user.fluxcore.test:18082/api/admin/me`。真实令牌来自 [M3](m3-verification.md) 的本机 Auth。浏览器回调与界面恢复留在 M5，人员写入留在 M6。

## 设计落点

- [Gateway](../../../fluxcore-gateway/src/main/java/io/fluxcore/gateway/admin/AdminGateway.java) 只登记本人查询。按原始路径和方法匹配，重建转发请求头，仅传入 Bearer、TraceId 与 JSON 接收类型。清除响应 Cookie。验签和公钥加载在 boundedElastic 调度器上执行。
- [后台校验适配器](../../../adapters/admin-security/src/main/java/io/fluxcore/security/AdminTokens.java)仅由 Gateway、User 编译，两个服务分别加载公钥、验签和判定身份。限定 RS256、at+jwt、固定发行方、单一后台受众、后台客户端、员工主体、时间、会话版本及 admin.access。公钥按 kid 缓存 5 分钟，刷新间隔至少 1 秒。未缓存人员权限或内省成功结果。参照 [RFC 9068 第 4 节](https://www.rfc-editor.org/rfc/rfc9068.html#section-4)。
- [User 认证](../../../fluxcore-user/src/main/java/io/fluxcore/user/api/admin/AdminAuthentication.java)用独立服务身份在每次请求中调用 Auth 内省。核对 active、sub、client_id、aud 和 exp，再以员工 ID、启用状态和 session_version 查询主库，实时推导角色权限。参照 [RFC 7662 第 2.2 节](https://www.rfc-editor.org/rfc/rfc7662.html#section-2.2)。[本人接口](../../../fluxcore-user/src/main/java/io/fluxcore/user/api/admin/AdminMeController.java)仅返回 id、login、displayName、role 和 permissions。
- 首次离线构建发现 Spring Security JOSE 默认选择 9.37.4，本机未缓存。已将 Nimbus JOSE JWT 版本在项目 BOM 中对齐到 M3 授权服务器的 9.47，复查三个应用的打包依赖一致。

## 复验环境

IDEA 依次启动 UserApplication、AuthApplication、GatewayApplication。三个实例都使用 staff-local，监听回环地址。沿用 [M2](m2-verification.md) 和 [M3](m3-verification.md) 的私有配置。User 须在私有设置文件同级准备 user-to-auth.password 及 tls/auth.pem。Gateway 的 FLUXCORE_TLS_DIR 使用项目私有证书目录的绝对路径，目录内为 auth.pem 和 user.pem，无需网关接触内省密码。默认启动不注册此业务路由。

使用 JDK 25.0.2，保持 IDEA User 实例可用，设置 M2 与 M3 的私有测试环境变量后执行 `mvn -o -pl fluxcore-auth,fluxcore-user,fluxcore-gateway -am verify`。Common 4、Gateway 10、Auth 15、User 9，合计 38 项，失败、错误、跳过均为 0。

## 实测结果

| 条件 | 观测 |
| --- | --- |
| 真实员工登录并提交访问令牌 | 网关及直连均为 200，local_admin 的角色为 ADMIN，返回 6 个权限点，无密码或会话版本 |
| 传入伪造员工编号、角色及 Cookie | 身份只取自验证通过的令牌与主库。网关单元测试核对下游请求头白名单 |
| 无凭据、误用 ID Token、签名篡改、注销后重放 | 两条路径均为 401 UNAUTHENTICATED，无人员数据 |
| 网关请求 Mall、内部身份接口、内省及尚未开放的员工列表 | 404。对本人入口发送 POST 返回 405 |
| 真实 Auth 进程正常停止，重复使用原令牌 | 直连和网关均为 503 DEPENDENCY_UNAVAILABLE，未按缓存权限放行 |
| 通过 IDEA 恢复 Auth | 旧令牌两条路径均为 401，重新登录后均为 200，注销后再次为 401 |
| 请求追踪 | 样本 m4-c18fa91985df1d5a 同时出现在 Gateway、User 和 Auth 内省日志，响应头和响应体一致。本人结果均含 no-store |

[临时签名密钥测试](../../../fluxcore-gateway/src/test/java/io/fluxcore/security/AdminTokensTest.java)覆盖错误发行方、跨端受众、双受众、客户端、主体和时效。[网关测试](../../../fluxcore-gateway/src/test/java/io/fluxcore/gateway/admin/AdminGatewayTest.java)和 [User 测试](../../../fluxcore-user/src/test/java/io/fluxcore/user/api/admin/AdminAuthenticationTest.java)覆盖缺少 scope 返回 403、内省错误和角色变化。首版 Auth 仅登记 Admin，缺 scope 与商城身份使用受控测试输入，未签发真实商城令牌。真实员工状态变更、人员写入期间内省中断和浏览器跨端行为尚待后续验收。

回退时先关闭网关联调入口，再恢复兼容版本。默认配置下核验健康检查，保留人员库及审计。联调密钥、证书与真实令牌均不入库。

## 默认启动补充回归

引入 Spring Security JOSE 后，Boot 自动创建了网关不需要的响应式默认账号。已单独排除 ReactiveUserDetailsServiceAutoConfiguration，保留后台 Bearer 校验。沙箱内默认测试首次因 Mockito 无法附加 Byte Buddy 而失败；同一 JDK 25 本机执行默认 Gateway、User、Common 测试通过 20 项，按环境跳过 3 项。重新提供联调配置后联合 verify 38 项全部通过。IDEA 重启网关后再次完成登录、本人查询与注销，启动日志和两次构建日志均未再出现默认密码生成提示。
