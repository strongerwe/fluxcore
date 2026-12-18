## Why

本地 Admin 网关只支持固定地址，需要跑通既有 Nacos 的服务发现，并保持独立启动和后台访问边界。

## What Changes

新增显式启用的本机发现模式，注册 Gateway 与 User，仅为已登记后台接口解析 User。保留固定地址模式。Auth 发行方与内部认证地址不变。

## Capabilities

### Modified Capabilities

- service-bootstrap 增加本地注册、发现、失效与恢复行为。

## Impact

Gateway 与 User 使用现有 BOM 管理的 Nacos Client，无新增服务、数据库、前端依赖或通配路由。
