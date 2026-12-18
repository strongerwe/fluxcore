# initialize-project 版本兼容性验证

2026-12-18 · macOS ARM64 · 基线提交 `389aa8b` · 待评审

## 结论与决策

**建议保留架构基线，分开管理 MVC 和 Gateway 的运行依赖。** 两个最小工程均在 JDK 25 成功编译并启动，五类本地中间件均完成 Java 客户端只读探测。正式多模块工程、完整消息收发、服务注册和事务回归未验证。以下三项需在设计确认时决定。

1. **MySQL 驱动**。提议在项目 BOM 显式管理 `com.mysql:mysql-connector-j:8.0.33`。本轮通过直接依赖指定版本验证。若省略版本并完全交给 Boot，将得到 9.6.0。切换驱动应另行验证时间类型、事务、批量写入与连接参数。
2. **RocketMQ**。提议保留 Alibaba BOM 解析出的 client 和 acl 5.3.1 作为候选，不单独覆盖其中一个。若需对齐 Broker 5.3.2，应一起核对 common、remoting、acl、client、srvutil 并做收发及失败重试对比。首轮骨架不引入运行时生产者或消费者。
3. **Redis**。建议默认使用 Lettuce，需要分布式锁等能力时再显式创建 Redisson 客户端。保留 3.51.0 为候选，暂不引入会替换连接工厂的自动配置。未验证锁续期、故障切换。

## 版本与证据

| 组件 | 实际解析或运行版本 | 证据与限制 |
| --- | --- | --- |
| 工具链 | OpenJDK 25.0.2、Maven 3.9.9、Compiler Plugin 3.14.1 | javac release 25 成功。[Boot 3.5 系列要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html)涵盖 Java 25，具体补丁组合以下方实测为依据。 |
| Spring Boot | 3.5.11、Framework 6.2.16 | [Boot BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/3.5.11/spring-boot-dependencies-3.5.11.pom) 管理基础版本。MVC、WebFlux 分开启动。 |
| Spring Cloud | 2025.0.1、Commons 4.3.1、Gateway Server WebFlux 4.3.3 | [发布说明](https://spring.io/blog/2025/12/17/spring-cloud-2025-0-1-aka-northfields-has-been-released)以 Boot 3.5.8 为发布基线。本轮 Boot 3.5.11 未关闭兼容检查，健康端点通过。未测路由转发。 |
| Spring Cloud Alibaba | 2025.0.0.0-preview、Nacos Client 3.0.3 | [预览版 BOM](https://repo.maven.apache.org/maven2/com/alibaba/cloud/spring-cloud-alibaba-dependencies/2025.0.0.0-preview/spring-cloud-alibaba-dependencies-2025.0.0.0-preview.pom) 可解析。Discovery Starter 声明 Commons 4.3.0，最终为 4.3.1。Nacos 3.0.3 服务列表查询成功，返回 0 项。未测注册、订阅、配置刷新。 |
| MyBatis-Plus | Boot 3 Starter 3.5.16、MyBatis-Spring 3.0.5 | 按[官方安装说明](https://baomidou.com/getting-started/install/)选择 Boot 3 坐标。会话工厂加载 MybatisConfiguration，未执行业务 Mapper。 |
| MySQL | Connector/J 8.0.33、Server 8.4.13 | [驱动发布说明](https://dev.mysql.com/doc/relnotes/connector-j/en/news-8-0-33.html)。在 MyBatis 会话的 JDBC 连接上以 sslMode=REQUIRED 执行只读查询，返回 8.4.13 和 1。未验证服务端证书身份。 |
| Redis | Spring Data Redis 3.5.9、Lettuce 6.6.0.RELEASE、Redisson 3.51.0 | 对现有 Redis 7.4.12，Spring 连接工厂 PING 返回 PONG，手动创建的 Redisson 客户端 pingAll 返回 true。使用[对应 Spring Data 的适配模块](https://redisson.pro/docs/integration-with-spring/) redisson-spring-data-35。 |
| Elasticsearch | Spring Data Elasticsearch 5.5.9、Java Client 8.18.8、Server 8.19.26 | [Spring Data 版本表](https://docs.spring.io/spring-data/elasticsearch/reference/elasticsearch/versions.html)列出 5.5.x 对应 8.18.1；实际解析由 Boot 管理。[客户端兼容说明](https://www.elastic.co/docs/reference/elasticsearch/clients/java)支持同主版本向更高次版本通信。认证调用 info 返回 8.19.26。未验证索引映射。 |
| RocketMQ | Spring Boot Starter 2.3.4、Client 与 ACL 5.3.1、Broker 5.3.2 | [Starter 父 POM](https://repo.maven.apache.org/maven2/org/apache/rocketmq/rocketmq-spring-boot-parent/2.3.4/rocketmq-spring-boot-parent-2.3.4.pom)声明 Boot 2.7.18 和 RocketMQ 5.3.2。Boot 3.5.11 环境可加载自动配置类，另用带 ACL 签名的 Remoting 请求直连 Broker，运行状态响应码 0。未经过 NameServer 路由或 RocketMQTemplate。 |

## 验证方法与边界

本轮在仓库外创建三个临时 Maven 工程，使用空 settings、Maven Central 和已有本地缓存。按以下顺序导入 BOM，均为 import 范围的 pom。临时源码和日志不纳入项目，以下为复测所需的输入和观测值。

1. `org.springframework.boot:spring-boot-dependencies:3.5.11`
2. `org.springframework.cloud:spring-cloud-dependencies:2025.0.1`
3. `com.alibaba.cloud:spring-cloud-alibaba-dependencies:2025.0.0.0-preview`

| 探测 | 直接依赖与执行方式 | 结果 |
| --- | --- | --- |
| web | Actuator、starter-web、MyBatis-Plus Boot 3、Connector/J、Alibaba Nacos Discovery。启动时关闭发现并排除数据源自动配置。 | BUILD SUCCESS，回环随机端口 GET /actuator/health 返回 200 和 UP。 |
| gateway | Actuator、spring-cloud-starter-gateway-server-webflux。独立启动并请求健康端点。 | BUILD SUCCESS，HTTP 200 和 UP。 |
| web 独立连接检查 | 在 web 的类路径上启用数据源，使用现有 nacos 账号连接 nacos_config，仅执行 SELECT VERSION(),1。另用 NacosFactory 读取服务列表。 | 两项通过，无表变更及服务注册。 |
| clients | Boot Data Redis、Boot Data Elasticsearch、Redisson Spring Data 35、RocketMQ Spring Boot Starter。解析依赖后用 Java 源文件模式分别运行连接探测。 | 依赖解析及上述只读检查通过。未对该工程运行 Maven verify。 |

在两个最小工程目录分别执行以下命令。健康请求由临时入口在应用启动后发起，随后关闭应用。

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
mvn -v
mvn -U -s ../settings.xml -B -ntp clean verify dependency:tree dependency:build-classpath -Dmdep.outputFile=cp
"$JAVA_HOME/bin/java" -cp "target/classes:$(cat cp)" probe.Check \
  --server.address=127.0.0.1 --server.port=0 \
  --spring.cloud.nacos.discovery.enabled=false \
  --spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
```

两个 Maven 工程均无单元测试，测试数为 0。健康端点和连接检查单独执行。Micrometer 和 Jakarta JSON 首次下载失败，重试后成功。观察到 Jansi 原生访问、Unsafe 弃用和默认编码警告，正式工程显式指定 UTF-8，并保留 JDK 升级回归检查。

本记录为 [设计](design.md) 中 AC-003、AC-005、AC-006、AC-012 的前置证据。正式验收仍需检查有效 POM、全模块依赖树、隔离空仓库构建、八个应用和实际测试报告。
