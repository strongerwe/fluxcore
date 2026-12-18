# fluxcore
以事件流和异步消息为核心

## 项目范围

FluxCore 是面向高并发场景的分布式交易与智能运维平台。普通下单、限时秒杀和优惠券抢购共用交易基础设施。订单服务协调库存预占、支付、库存确认及超时补偿。MySQL 保存业务事实，Elasticsearch 承担商品搜索和订单查询。后续计划通过 MCP 接入只读故障诊断。

项目处于设计阶段。首个 OpenSpec 变更为 `initialize-project`，范围包括 Maven 多模块骨架、健康检查和 Docker Compose 开发环境。暂不接入真实支付、购物车或物流。

## 开发准备

使用 JDK 25、Maven 和 Docker Compose。运行 `java -version`、`mvn -v` 和 `docker compose version` 核对环境。工程骨架就绪后，在根目录执行以下命令。

```sh
docker compose config --quiet
docker compose up -d
docker compose ps
mvn clean verify
```

请勿提交本地配置、密钥或真实业务数据。

## 文档

- [架构设计与版本基线](ARCHITECTURE.md)
- [OpenSpec 与 Codex 协作规则](AGENTS.md)
- [七周计划与初始化清单](ROADMAP.md)
