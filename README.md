# fluxcore
以事件流和异步消息为核心

## 项目范围

FluxCore 是面向高并发场景的分布式交易与智能运维平台。普通下单、限时秒杀和优惠券抢购共用交易基础设施。订单服务协调库存预占、支付、库存确认及超时补偿。MySQL 保存业务事实，计划用 Elasticsearch 支持商品搜索和订单查询。后续计划通过 MCP 接入只读故障诊断。

应用可独立启动并提供健康检查。已接入双端认证、网关、人员、商品、库存、收货地址和购物车。已支持[普通订单确认、提交与异步预占](doc/local-infrastructure.md#订单确认与下单联调)，并支持[主动取消和本地模拟支付](doc/local-infrastructure.md#主动取消和本地模拟支付)，不涉及真实扣款。可选启用[整单模拟发货与本人签收](doc/local-infrastructure.md#订单履约联调)，默认关闭。已接通[营销中心、单件秒杀和全场满减券](doc/local-infrastructure.md#营销中心与权益交易)，覆盖领取、下单锁定、付款核销及取消释放。

## 双前端启动与验证

[商城](fluxcore-mall/) 和 [管理后台](fluxcore-admin/) 是两个独立的 Vue 3 工程，各自维护锁文件，均可在后端未启动时预览。商城提供本地分类筛选、主题切换和购物入口，后台按权限展示管理、商品、交易和营销四个中心。真实商品模式支持[收货地址和购物车联调](doc/local-infrastructure.md#收货地址和购物车联调)。已支持[商城注册登录和后台身份隔离](doc/local-infrastructure.md#商城身份联调)。

使用 Node 24.22.3（两个目录均有 `.nvmrc`）及 pnpm 11.25.0。在两个终端分别进入 `fluxcore-mall` 和 `fluxcore-admin`，各自执行以下命令。使用 nvm 时可在目录内运行 `nvm install` 和 `nvm use`。

```sh
node -v
pnpm -v
pnpm install --frozen-lockfile
pnpm dev
```

打开 [商城首页](http://127.0.0.1:5173/) 或 [运营工作台](http://127.0.0.1:5174/)。端口占用时启动失败，避免自动切换地址。Ctrl+C 仅停止所在终端的前端进程。开发服务器分别为 `/api/mall/` 和 `/api/admin/` 预留到本机网关 18080 的代理。已开放的本人接口在网关和 User 分别校验身份。

在对应应用目录执行检查，构建结果位于各自的 `dist/`。

```sh
pnpm lint && pnpm format:check && pnpm typecheck && pnpm test:unit && pnpm build
```

## Java 构建和启动

使用 JDK 25 和 Maven（本机验证版本 3.9.9）。从根目录构建，Maven 会同时解析独立 BOM 和父工程。首次构建需要访问依赖仓库。骨架启动无需 Docker 或中间件密码。

```sh
# macOS 上显式选择 JDK 25
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
mvn -v
mvn clean verify
java -jar fluxcore-order/target/fluxcore-order-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1
```

另开终端执行 `curl -fsS http://127.0.0.1:18085/actuator/health`，预期返回 `{"status":"UP"}`。用 Ctrl+C 停止应用。端口占用时可在启动命令末尾加 `--server.port=19085`，同时调整请求地址。

| 应用 | 默认端口 | 应用 | 默认端口 |
| --- | --- | --- | --- |
| fluxcore-gateway | 18080 | fluxcore-inventory | 18084 |
| fluxcore-auth | 18081 | fluxcore-order | 18085 |
| fluxcore-user | 18082 | fluxcore-payment | 18086 |
| fluxcore-product | 18083 | fluxcore-marketing | 18087 |
| fluxcore-cart | 18088 | | |

网关使用 WebFlux，其他八个应用使用 MVC。`fluxcore-dependencies` 管理版本，`fluxcore-common` 和 `fluxcore-reliable-message-starter` 是普通库。单独构建订单服务可在根目录执行 `mvn -pl fluxcore-order -am clean package`。

构建全部模块后，可用 Python 3 执行 `python3 scripts/check-services.py`。脚本在本机临时端口验证九个 JAR 的健康响应、进程隔离及端口冲突，结束时停止本次启动的应用。

## 本地基础设施

应用健康检查只反映骨架自身状态。需要外部依赖时，按[本地 Docker 环境管理手册](doc/local-infrastructure.md)准备私有配置和初始化脚本，分别验证五类中间件。

请勿提交本地配置、密钥或真实业务数据。

## 文档

- [架构设计与版本基线](ARCHITECTURE.md)
- [OpenSpec 与 Codex 协作规则](AGENTS.md)
- [九周计划与初始化清单](ROADMAP.md)
