# Task 10 工程骨架验证记录

2026-12-18，macOS ARM64，Maven 3.9.9，OpenJDK 25.0.2。范围为 [v1 工程骨架](design-confirmation.md)。Maven 使用临时空 settings 直连 Central，未修改个人配置。尚无业务代码、单元测试或公共组件实现。

| 任务 | 验证方式 | 本轮结果 |
| --- | --- | --- |
| 1.1、1.2 | 使用空本地仓库执行父工程与 BOM 的 validate，再对完整工程切换 JDK 运行 mvn -v 和 validate | 根 POM 和独立 BOM 无解析循环。JDK 23.0.2 退出 1，提示需要 JDK 25。JDK 25 在插件齐备后通过。 |
| 1.3、4.2 | 对同一套 POM 执行 help:effective-pom 和 dependency:tree | 模型管理 Boot 3.5.11、Cloud Commons 4.3.1、Gateway 4.3.3、Alibaba 2025.0.0.0-preview、MyBatis-Plus 3.5.16、Connector/J 8.0.33、RocketMQ client 与 acl 5.3.1。MySQL、MyBatis、Nacos、Redis、ES、MQ 客户端均未作为应用必需依赖。Java 模块 release 为 25。 |
| 2.4、4.1 | 检查 Reactor、依赖树、源码和 JAR 内容 | 根工程加 11 个子模块共 12 项成功。独立 BOM 为 POM，两个普通库暂为空，八个应用含 BOOT-INF。Starter 仅依赖 common，应用之间无实现依赖。 |
| 3.1、3.2、4.3 | [启动检查脚本](../../../scripts/check-services.py) 使用回环临时端口逐个运行八个 JAR | 全部返回 HTTP 200，正文仅含 status=UP。每次停止 MVC 应用后网关仍健康。核对包内应用名及默认端口 18080 至 18087，网关使用 WebFlux，七个应用使用 MVC。 |
| 4.4 | 在网关临时端口另启 auth | 第二实例非零退出，日志包含冲突端口，网关继续响应。测试进程均已停止。 |
| 4.6 | 新建空仓库执行 clean verify，不跳过测试，不传中间件凭据 | BUILD SUCCESS，耗时 1 分 52 秒。10 个 JAR 模块无测试用例，执行 0、跳过 0。独立运行的启动检查不计入 Maven 测试数。 |
| 4.7 | 检查 Git 忽略、跟踪及待提交文件，核对构建与启动输出 | 已更新根目录 README 和忽略规则。本地凭据、环境文件与 target 产物未进入提交范围。 |

## 复测

在仓库根目录执行。可用临时空 settings 排除本机镜像配置影响。

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
mvn -v
mvn -Dmaven.repo.local="$(mktemp -d)" clean verify
python3 scripts/check-services.py
mvn help:effective-pom -Doutput="$PWD/target/effective.xml" dependency:tree
mvn -pl fluxcore-order -am package
```

初次下载 Surefire 和 Maven Help 依赖出现 TLS 握手中断，重试成功。离线缓存缺少 Boot 打包插件时校验失败，补齐后通过。两个空库打包时有空 JAR 告警。常规构建和单模块打包均无需启动 Compose。

本轮没有复测外部中间件。公共契约和运行栈适配完成后重新执行构建、启动、依赖边界与凭据检查。回退时只撤回本轮新增的工程文件及对应文档改动，保留现有 Compose 数据和用户配置。
