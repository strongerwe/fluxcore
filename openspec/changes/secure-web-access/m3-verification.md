# M3 · Auth 协议与故障验证

2026-12-18，分支 `0.0.1-SNAPSHOT`。对照 [v3.2 确认记录](design-confirmation.md) 以及 [14 项场景](specs/admin-access/spec.md)。本阶段只验认证协议，Admin 浏览器、Gateway 和人员写入另行验收。

## 运行方式

IDEA 的 UserApplication 和 AuthApplication 依次以 `staff-local` 启动，仅绑定回环。User 的参数见 [M2 记录](m2-verification.md)。IDEA 本次启动覆盖不会永久修改默认配置。Auth 的配置入口是 [application-staff-local.yaml](../../../fluxcore-auth/src/main/resources/application-staff-local.yaml)。

| 配置 | 用途 |
| --- | --- |
| FLUXCORE_AUTH_SETTINGS | 私有 properties 文件的绝对路径。fluxcore.introspection-hash 为内省服务独立 BCrypt 12 哈希 |
| FLUXCORE_AUTH_KEYSTORE | Auth 主机证书的 PKCS12 文件 URI |
| FLUXCORE_AUTH_KEYSTORE_PASSWORD | 私有密钥库及本地项目 TLS 信任库的保护口令，可由本机私有附加配置提供 |
| 与 settings 同级的 auth-to-user.password、tls/trust.p12 | Auth 访问 User 的独立凭据及项目 HTTPS 信任库。拒绝不受信任的服务和重定向 |

真实联调测试还从私有目录读取本机虚构员工及内省客户端凭据。所有私有文件均在 Git 忽略的 .fluxcore 目录。测试用账号仅限隔离本机。复跑时先启用 User，再提供 M2 和本节环境变量，使用 JDK 25 运行 `mvn -pl fluxcore-auth,fluxcore-user -am verify`。未设置本地环境时，真实联调用例会跳过，不能用默认构建结果替代。

## 关键约束和证据

- Boot 3.5.11 BOM 实际解析 Spring Authorization Server 1.5.6。使用 [Spring 的公开客户端与 PKCE 机制](https://docs.spring.io/spring-authorization-server/reference/guides/how-to-pkce.html)，再在 [协议入口](../../../fluxcore-auth/src/main/java/io/fluxcore/auth/staff/ProtocolGuard.java) 严格校验 5174 回调、S256、state 和 nonce。OIDC 发现仅公布本轮启用的授权方式。
- [授权记录](../../../fluxcore-auth/src/main/java/io/fluxcore/auth/staff/StaffGrants.java)以登录会话对象区分设备，同一授权码串行兑换。访问令牌签名密钥与授权记录仅在实例内有效。会话最长 8 小时、空闲 30 分钟，内省不续期。授权码 60 秒，访问令牌 600 秒。初版在内存中查找令牌，每分钟清理过期记录，未做分布式存储和容量压测。
- [登录校验](../../../fluxcore-auth/src/main/java/io/fluxcore/auth/staff/StaffLogin.java)使用进程内 10 分钟固定窗口，同一来源和登录名连续 5 次失败后限速，来源总量每窗口 100 次，计数表限制 4096 项。窗口边界会清零。联调仅用本机地址，多个本地客户端共享来源上限。
- User 的服务身份认证失败返回 Basic 挑战，员工凭据错误不带服务挑战。Auth 区分服务不可用与员工登录失败，避免用服务错误消耗账号失败次数。
- 首轮失败发现同一登录被两次调用、部分换码错误缺少跨域头。改为单一 ProviderManager，协议检查置于跨域过滤后。复测包含五次失败后第六次限速及旧码错误响应的来源头。

## 验证结果

JDK 25.0.2，Maven 离线联合 verify，Common 4、Auth 15、User 6，共 25 项，失败 0、错误 0、跳过 0。核心测试见 [AuthFlowTest](../../../fluxcore-auth/src/test/java/io/fluxcore/auth/staff/AuthFlowTest.java) 与 [StaffSessionTest](../../../fluxcore-auth/src/test/java/io/fluxcore/auth/staff/StaffSessionTest.java)。

| 场景 | 方法与结果 |
| --- | --- |
| AC-001、002 | 实际 HTTPS 和本地 MySQL 完成表单、授权码、换码和签名核验。错误端口、缺 nonce、错误 PKCE 被拒。同码并发兑换一次 200、一次 400，无刷新令牌 |
| AC-003、011 | 访问令牌含后台受众、客户端、员工主体、会话版本，无角色。ID Token 内省无效。错误 Basic 或员工 Bearer 访问内省返回 401。公开 JWKS 无私钥 |
| AC-004 | 两个独立 Cookie 会话。退出前校验 CSRF 和回跳地址，退出后同一会话两枚访问令牌内省均不活跃，未换码失效，第二设备仍可用 |
| AC-008 | 通过目录故障注入模拟校验返回停用，换码被拒并撤销关联授权。真实人员停用与再启用在 M6 补测 |
| AC-010、012 | 另对 IDEA 18081、18082 做真实演练。User 停止时新登录与已有会话复用均 503。恢复后 Auth 重启，旧令牌不活跃，旧会话要求重新登录。新登录、换码、内省、注销、撤销复测成功 |
| AC-014 | 限速 429 带 Retry-After；时间边界用可控时间值验证。真实浏览器回调状态、异常提示、注销失败和旧页面恢复留待 M5 |

IDEA 两个服务已恢复。回退时先停止联调实例使内存授权失效，移除本次启动覆盖并用默认配置复测健康端点。保留 User 数据与审计。不得将本地配置用于生产。
