# FluxCore 本地 Docker 环境管理手册

适用于 macOS 上的 Docker Desktop。所有命令均在项目根目录执行，服务名与 [compose.yaml](../compose.yaml) 一致。当前环境已完成初始化，日常使用从第一节开始。

## 1. 日常启停与排查

```sh
docker desktop status              # 查看 Docker Desktop 状态
docker desktop start               # 引擎未启动时执行
docker compose config --quiet      # 校验配置，不输出展开后的密码
docker compose ps -a               # 查看全部容器，包括已退出的容器
docker compose start               # 启动已创建的容器
docker compose logs --tail 100 -f broker nacos  # Ctrl+C 退出日志查看
docker compose restart redis       # 仅重启指定服务
docker compose stop                # 停止整个项目，保留容器和数据
```

以上是独立操作，按需选择。修改 Compose 配置后，用 `docker compose up -d <服务名>` 应用变更。单纯执行 `restart` 不会重新加载环境变量。首次部署或容器已移除时，见第 4 节。

## 2. 连接信息

端口仅绑定本机 `127.0.0.1`。下表是 2026-12-18 的本地部署记录，MySQL 和 Redis 镜像标签允许补丁版本更新。

| 服务名 | 实测版本 | 本机端口 | 连接说明 |
| --- | --- | --- | --- |
| `mysql` | 8.4.13 LTS | 3306 | 管理账号 `root`，Nacos 专用账号 `nacos`，数据库 `nacos_config` |
| `redis` | 7.4.12 | 6379 | 用户 `default`，已启用密码和 AOF |
| `namesrv` | RocketMQ 5.3.2 | 9876 | 客户端的 NameServer 地址为 `127.0.0.1:9876` |
| `broker` | RocketMQ 5.3.2 | 10911、10909 | Broker 主端口和 VIP 端口，ACL AccessKey 为 `fluxcore` |
| `nacos` | 3.0.3 slim | 8848、9848、8080 | 客户端连接 8848，gRPC 使用 9848，[控制台](http://127.0.0.1:8080/) 使用 8080，管理员为 `nacos` |
| `elasticsearch` | 8.19.26 | 9200 | [HTTP API](http://127.0.0.1:9200/)，本地管理用户 `elastic` |

MySQL、Redis、Nacos 管理员、Elasticsearch 的本地密码及 RocketMQ Broker 的 SecretKey 统一取根目录 `.env` 中的 `LOCAL_PASSWORD`。Nacos 管理员密码在首次初始化时单独设置。请勿把 `.env`、展开后的配置或登录令牌提交到 Git。

Nacos 容器通过 `mysql:3306` 访问数据库。Broker 公告地址为 `127.0.0.1:10911`，适用于直接运行在 Mac 上的客户端。若业务服务迁入容器，需先调整 Broker 公告地址，容器内的回环地址指向容器自身。

## 3. 验证服务

### MySQL 与 Nacos 表结构

```sh
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -unacos nacos_config -e "SELECT VERSION(); SHOW TABLES; SELECT username,role FROM roles;"'
```

预期返回 MySQL 8.4.x、10 张 Nacos 表和管理员记录 `nacos / ROLE_ADMIN`。需要交互式管理时执行 `docker compose exec mysql mysql -uroot -p`，按提示输入密码。

### Redis

```sh
docker compose exec -T redis redis-cli ping
docker compose exec -T redis redis-cli info memory
docker compose exec -T redis sh -c 'unset REDISCLI_AUTH; redis-cli ping'
```

第一条应返回 `PONG`，最后一条应返回 `NOAUTH`。最后一条只清除本次测试进程的认证变量。

### RocketMQ

```sh
docker compose exec -T broker sh mqadmin clusterList -n namesrv:9876
docker compose exec -T broker sh mqadmin brokerStatus -b 127.0.0.1:10911 -n namesrv:9876
docker compose exec -T broker sh mqadmin topicList -n namesrv:9876
```

在 Broker 容器内运行管理工具可使用已配置的 ACL 凭据。集群列表应包含 `fluxcore-broker`，地址为 `127.0.0.1:10911`，激活状态为 `true`。仅出现表头时，等待注册后重试。

### Nacos

```sh
curl -sS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8080/
docker compose logs --tail 200 nacos | grep -E 'external storage|ERROR|Caused by'
```

控制台应返回 HTTP 200。检查启动日志是否包含 `external storage`，再登录控制台确认配置列表可打开。HTTP 200 只能证明页面可访问。

### Elasticsearch

单节点集群 `fluxcore` 使用 1 GiB JVM 堆，容器内存限制为 2 GiB。启用了密码认证，HTTP 未启用 TLS，仅供本机开发。宿主机连接 `http://127.0.0.1:9200`，同一 Compose 网络中的服务连接 `http://elasticsearch:9200`。未安装 Kibana。

```sh
# 从 Mac 发起请求，按提示输入本地密码
curl -fsS -u elastic http://127.0.0.1:9200/
# 在容器内查询集群和索引，无需手动输入密码
docker compose exec -T elasticsearch sh -c 'curl -fsS -u "elastic:$ELASTIC_PASSWORD" "http://127.0.0.1:9200/_cluster/health?pretty"'
docker compose exec -T elasticsearch sh -c 'curl -fsS -u "elastic:$ELASTIC_PASSWORD" "http://127.0.0.1:9200/_cat/indices?v"'
docker compose logs --tail 100 elasticsearch
```

`green` 表示分片均已分配。单节点有副本无法分配时会出现 `yellow`，此时主分片仍可用。`red` 表示有主分片不可用，应先检查日志与磁盘空间。已有数据卷的 `elastic` 密码不会随 `.env` 自动更新。

## 4. 首次部署与重建

**已有环境无需重复初始化。** 新机器需先准备本地文件，Git 忽略了 `.env` 和 `.fluxcore/`。确认 Docker 引擎已启动，以下命令仅在对应文件不存在时创建文件。

```sh
mkdir -p .fluxcore
chmod 700 .fluxcore
if [ ! -e .env ]; then
  (umask 077
   printf 'LOCAL_PASSWORD=\nNACOS_TOKEN=%s\nNACOS_ID=%s\n' "$(openssl rand -base64 48)" "$(openssl rand -hex 24)" > .env)
fi
if [ ! -s .fluxcore/mysql-schema.sql ]; then
  docker run --rm --entrypoint cat nacos/nacos-server:v3.0.3-slim /home/nacos/conf/mysql-schema.sql > .fluxcore/mysql-schema.sql
fi
shasum -a 256 .fluxcore/mysql-schema.sql
```

用本地编辑器填写 `.env` 的 `LOCAL_PASSWORD`，保留随机生成的签名密钥 `NACOS_TOKEN` 和身份值 `NACOS_ID`。本次 3.0.3 脚本的 SHA-256 为 `5f8292d8add62e4275ad103cdd5757ec6b2abb77a01e2d06cf0434c3f0b6317d`。若文件为空或校验不符，先核对镜像和脚本，再启动 MySQL。

按以下顺序逐条执行，遇到失败先排查。MySQL 仅在数据目录为空时执行初始化 SQL。

```sh
docker compose config --quiet
docker compose up -d --wait mysql
docker compose up -d --wait redis
docker compose up -d namesrv
# 仅新建的 Broker 数据卷需要设置写入权限
docker compose run --rm --no-deps -u root --entrypoint chown broker 3000:3000 /home/rocketmq/store
docker compose up -d broker
docker compose exec -T broker sh mqadmin clusterList -n namesrv:9876
# 确认 Broker 注册成功后继续
docker compose up -d nacos
docker compose up -d --wait elasticsearch
docker compose ps -a
```

首次打开 [Nacos 控制台](http://127.0.0.1:8080/) 时，为管理员 `nacos` 设置与 `LOCAL_PASSWORD` 相同的密码。随后按第 3 节验证。已有数据库中的 MySQL 和 Nacos 账号密码不会随 `.env` 自动修改。

## 5. 数据保护与常见故障

MySQL、Redis、Broker 和 Elasticsearch 分别使用 `mysql-data`、`redis-data`、`broker-data`、`elasticsearch-data` 命名卷。Nacos 配置与账号存入 MySQL。日常停机用 `docker compose stop`。执行 `docker compose down` 会移除容器和项目网络，默认保留命名卷。**不要添加 `-v`，它会删除项目数据卷。**

```sh
docker stats --no-stream          # 查看运行容器的 CPU 和内存
docker system df                  # 查看镜像、卷和构建缓存占用
df -h .                           # 查看 Mac 宿主机剩余空间
docker volume ls --filter label=com.docker.compose.project=fluxcore
lsof -nP -iTCP:3306 -sTCP:LISTEN  # 按需替换端口
```

变更数据库前可在本机备份 Nacos。备份含账号及配置，需限制访问并另行妥善保存。

```sh
(umask 077
 backup=".fluxcore/nacos-$(date +%Y%m%d-%H%M%S).sql"
 docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --no-tablespaces nacos_config' > "$backup" && test -s "$backup" && echo "$backup")
```

| 现象 | 优先检查 |
| --- | --- |
| Docker 引擎连接失败 | 执行 `docker desktop status` 和 `docker context show`，本机使用 `desktop-linux` |
| 端口已占用 | 用 `lsof` 确认进程及 `docker ps` 确认端口映射，避免误停其他项目 |
| MySQL 长期不健康 | 查看 `docker compose logs --tail 100 mysql`，检查脚本是否存在、账号是否可用及 `users` 表是否创建。已有数据卷先备份，勿盲目重跑建表脚本 |
| Redis 无法读取配置 | 检查启动命令是否将 `/tmp/redis.conf` 的所有者设为 `redis:redis` |
| Broker 启动后退出 | 检查 `docker compose logs --tail 100 broker`，若存储目录不可写，按第 4 节修复项目卷权限后再启动 |
| Nacos 无法登录 | 区分控制台 8080 与 API 8848，检查 MySQL 健康状态、管理员角色和首次设置的密码 |

## 后台接入本机 Nacos 服务发现

默认启动无需注册中心。需要联调时，先确认 MySQL、Nacos 健康，宿主机可访问 8848 和 9848。8080 是控制台端口。这里只使用注册发现，Auth 保持原有固定地址。

1. 在项目根目录的 `.fluxcore/discovery/settings.properties` 私有文件填入以下配置，限制权限为 `chmod 600 .fluxcore/discovery/settings.properties`。本机已配置时请保留原文件，不要提交或打印凭据。

   ```properties
   fluxcore.discovery.username=<本机 Nacos 用户名>
   fluxcore.discovery.password=<本机 Nacos 密码>
   fluxcore.discovery.user-ports=18082
   ```

2. 保留已有员工联调配置，尤其是 User 的 `FLUXCORE_USER_SETTINGS`。在 IDEA 的 UserApplication 和 GatewayApplication 运行配置分别设置 `SPRING_PROFILES_ACTIVE=staff-local,discovery` 和 `FLUXCORE_DISCOVERY_SETTINGS`，后者填写上述文件的绝对路径。AuthApplication 仅用 `staff-local`。若 IDEA 找不到入口类，重新加载 Maven 并构建项目。
3. 启动 User、Auth 和 Gateway。在 Nacos 默认命名空间的 `FLUXCORE_LOCAL` 分组检查临时实例 `fluxcore-user` 和 `fluxcore-gateway`，默认端口分别为 18082、18080。登录 Admin 读取员工列表，核对响应及三个服务的 TraceId。
4. 网关每次只选择健康、启用、权重大于零且地址为 127.0.0.1 的许可实例。端口仅填写由本项目 User 独占的端口，多个端口用逗号分隔。没有合格实例或发现超时会返回 503，先核查注册分组、端口和服务健康。写入结果不明时先查询确认，避免重复写入。
5. 回到固定地址模式时，将 Gateway、User 的活动配置改回 `staff-local` 并重启。无需删除注册中心数据。该配置只适用于本机回环联调。
