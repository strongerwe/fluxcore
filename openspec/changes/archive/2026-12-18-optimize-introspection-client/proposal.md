## Why

本机 32 并发下，Auth 重复校验同一机器客户端凭据，User 出现内省超时。需要减少重复 BCrypt 工作，保持会话与权限实时判定。

## What Changes

仅在 staff-local 的 Auth 内省客户端校验中短期复用已通过 BCrypt 验证的机器凭据指纹。保留原始哈希和超时，不改变员工登录、客户端协议、撤销路径或授权结果。

## Capabilities

### Modified Capabilities

- admin-access 增加服务身份校验的性能和失效约束。

## Impact

Auth 进程内新增一条短期记录，无持久化、前端或数据库变更。
