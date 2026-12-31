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

#### 同机多实例消息检查

BUG-012 修复版在构造客户端时为通道和角色追加 UUID。组名、主题及 ACL 保持原值。更新时先保留单个原版进程，逐个重新打包并替换受影响服务，确认新实例已注册后再扩容。不要覆盖运行中加载的 JAR。此改动仅处理消息身份，日常启动仍遵循各服务的端口和实例限制。

以营销发放组为例，在两次采样之间至少间隔 10 秒。

```sh
docker compose exec -T broker sh mqadmin consumerConnection -n namesrv:9876 -g fc_marketing_grant_v1_c
docker compose exec -T broker sh mqadmin consumerStatus -n namesrv:9876 -g fc_marketing_grant_v1_c
docker compose exec -T broker sh mqadmin consumerProgress -n namesrv:9876 -g fc_marketing_grant_v1_c
```

检查客户端 ID 各不相同、订阅一致、再均衡后每个队列只有一个归属。流量停止后核对积压和在途归零，再逐事件核对 Inbox 与权益。120 秒仍未收敛就停止扩容并排查。必要时回退至单个原版进程，保留原组和位点。已有领取继续核对，禁止直接返还名额。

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

## 商城身份联调

本机已完成初始化。进入 [商城首页](http://127.0.0.1:5173/)，点右上角“登录 / 注册”，再点“注册账号”。登录名使用 3–64 个英文字母、数字、下划线或短横线。密码使用 15–128 个字符，避免常见弱口令。注册后回到登录页。点昵称可查看本人资料，在原页确认或取消退出。消费者独立注册，没有默认商城账号。

### IDEA 启动顺序

1. 启动本机 MySQL，确认已有员工联调配置。使用服务发现时也启动 Nacos。
2. 启动 UserApplication、AuthApplication 和 GatewayApplication。下表路径均用绝对路径，沿用员工联调的私有文件。IDEA 本次运行使用环境变量，永久配置不入库。

| 应用 | SPRING_PROFILES_ACTIVE | 其他环境变量 |
| --- | --- | --- |
| UserApplication | staff-local,mall-local,discovery | FLUXCORE_USER_SETTINGS 指向 .fluxcore/user-private.properties，FLUXCORE_DISCOVERY_SETTINGS 同上节 |
| AuthApplication | staff-local,mall-local | FLUXCORE_AUTH_SETTINGS 指向 .fluxcore/auth-private.properties |
| GatewayApplication | staff-local,mall-local,discovery | FLUXCORE_DISCOVERY_SETTINGS 同上节 |

3. 等待 Auth 控制台出现 Started AuthApplication。根路径健康检查可能早于商城上下文就绪，另查 `curl --noproxy '*' -g 'http://[::1]:18081/mall/.well-known/openid-configuration'`。确认 issuer 末尾为 /mall。
4. 用 IDEA 启动 FluxCore Mall 的 dev 脚本。验证双端时，Admin 使用 VITE_STAFF_LOCAL=true 并访问 [人员管理](http://127.0.0.1:5174/system/staff)。仅使用固定路由时，移除 Gateway、User 的 discovery 配置并重启这两个服务。
5. 关闭商城联调时，移除三个服务的 mall-local 并重启。Auth 重启会使双端原会话失效。保留消费者数据。未启动后端仍可浏览商城预览，真实身份操作需要后端。

### 新环境初始化

先检查 fluxcore_user 没有同名对象。使用独立迁移身份执行 [V2 建表脚本](../fluxcore-user/src/main/resources/db/migration/V2__customer.sql)。仅授予运行账号 customer_account 的 SELECT、INSERT。运行身份不负责迁移。

在员工私有设置所在目录下创建 mall 子目录。分别生成两组独立 24 字节安全随机数，按小写十六进制写入下表中的口令文件。用 BCrypt 成本 12 对每个 48 字符口令独立编码，属性文件仅写 fluxcore.mall.hash 及对应的原始 BCrypt 编码值，不加编码器前缀。文件权限 600，不要提交、打印或复用员工凭据。

| 调用方向 | 调用方读取 | 接收方读取 |
| --- | --- | --- |
| Auth 调 User 注册、验密、检查会话 | mall/auth.password | mall/auth.properties |
| User 调 Auth 内省 | mall/user.password | mall/user.properties |

该配置仅限本机回环 HTTP。生产部署需单独评审 TLS、域名、持久密钥及授权存储、分布式限流与账号恢复。

## 商品中心联调

商品中心 v1 默认关闭。[Admin 接口](api/product-admin.md)和 [Mall 接口](api/product-mall.md)仅在显式启用后提供。先按上节配置双端身份，再在 IDEA 的运行配置中设置下表。保留已有 Auth、User 私有设置。使用 Nacos 时可在 User 与 Gateway 继续启用 discovery，商品请求始终发往固定的本机 Product。

| IDEA 入口 | SPRING_PROFILES_ACTIVE | 补充设置 |
| --- | --- | --- |
| AuthApplication | staff-local,mall-local | 复用现有双端身份配置 |
| UserApplication | staff-local,mall-local,product-local | 额外返回当前员工的商品权限 |
| ProductApplication | product-local | FLUXCORE_PRODUCT_SETTINGS 指向 .fluxcore/product-private.properties 的绝对路径 |
| GatewayApplication | staff-local,mall-local,product-local | 商品路由只转发到 127.0.0.1 的 18083 端口 |

Product 通过本机 3306 连接独占库 fluxcore_product。私有文件仅设置 spring.datasource.username 和 spring.datasource.password，权限 0600，使用受限运行账号。初次搭建时先确认无同名数据，再按[迁移记录](../openspec/changes/archive/2026-12-19-add-product-catalog/verification.md)由独立身份执行 V1 并核对授权。应用启动不执行 DDL。商品服务要求 User 本人查询在 18082 端口可用，持锁复核等待上限 1500 毫秒。

联调启动后可以检查健康、匿名列表及后台未登录拒绝，依次预期 200、200、401。

```sh
curl -i http://127.0.0.1:18083/actuator/health
curl -i 'http://127.0.0.1:18080/api/mall/products?page=1&size=20'
curl -i http://127.0.0.1:18080/api/admin/products
```

无需启动日常服务即可在仓库根目录运行 `python3 scripts/check-product-schema.py --service`。需要 JDK 25、Maven 离线依赖、Docker 及本地 mysql:8.4 镜像。该命令新建临时容器，随机端口仅映射回环，使用独立测试库和临时凭据，完成后停止容器。测试使用受控身份响应，真实双端身份和网关验收另行执行。

回退时先关闭页面入口及 Gateway 的 product-local，再停用 Product 的该配置，最后撤去 User 的 product-local。保留数据库和审计。

### 前端商品入口

在 `fluxcore-admin/.env.development.local` 和 `fluxcore-mall/.env.development.local` 中分别设置下表变量，每行一项，保留已有配置。这两个文件仅供本机使用。IDEA MCP 启动 npm 配置时不支持临时覆盖环境变量，修改文件后请在 IDEA 重启对应的开发服务，让 Vite 重新读取。仅打开前端开关不会自动启用后端商品服务。

| 运行配置 | 环境变量 | 本地页面 |
| --- | --- | --- |
| FluxCore Admin | `VITE_STAFF_LOCAL=true` 和 `VITE_PRODUCT_LOCAL=true` | [类目与品牌](http://127.0.0.1:5174/product/catalog)、[商品管理](http://127.0.0.1:5174/products) |
| FluxCore Mall | `VITE_PRODUCT_LOCAL=true` | [首页搜索](http://127.0.0.1:5173/)、[全部商品](http://127.0.0.1:5173/products) |

管理员在商品中心新建类目和品牌，录入商品与各规格标价，保存草稿后单独上架。只读人员可以查看资料。若菜单缺失，核对 User 的 product-local 配置和本人接口的 product:read 权限。Mall 的商品查询不携带访问令牌。真实列表为空时先检查商品是否已上架、关联资料是否启用及是否存在启用规格。

两端移除 VITE_PRODUCT_LOCAL 即可关闭新入口。Admin 保留 VITE_STAFF_LOCAL 时继续使用人员管理，移除它后恢复独立预览。无需清理商品数据。

## 库存中心本机联调

先启用商品中心。Inventory 使用 127.0.0.1 的 18084 端口，独占 MySQL 的 fluxcore_inventory。首次核对库不存在后，单独建立 utf8mb4、utf8mb4_0900_ai_ci 库，在空库执行一次 [V1 迁移](../fluxcore-inventory/src/main/resources/db/migration/V1__inventory.sql)，检查 7 张表。应用不自动执行 DDL，不从已有商品推测数量。

运行账号只在该库授权。stock、reservation、两张回执表允许 SELECT、INSERT 和必要列 UPDATE。stock_movement、reservation_line 仅 SELECT 和 INSERT，inventory_outbox 只需 INSERT。私有文件 .fluxcore/inventory-private.properties 仅设置 spring.datasource.username、spring.datasource.password，权限 0600。禁止将该文件用于事务测试。

| IDEA 配置 | 在商品联调基础上的变化 |
| --- | --- |
| UserApplication、GatewayApplication | 保留 staff-local、mall-local、product-local，追加 inventory-local |
| InventoryApplication | 设置 SPRING_PROFILES_ACTIVE=inventory-local，FLUXCORE_INVENTORY_SETTINGS 指向上述私有文件绝对路径 |
| FluxCore Admin、FluxCore Mall | 各自 .env.development.local 设置 VITE_INVENTORY_LOCAL=true 后重启 |

核对 [Inventory 健康状态](http://127.0.0.1:18084/actuator/health)。管理员从工作台或侧栏进入[库存管理](http://127.0.0.1:5174/inventory)，展开商品后选择对应 SKU 的库存管理。商品详情也保留相同入口。初始可填零，调整填写正整数并选增减。请求超时先核对回执。消费者进入[商城商品列表](http://127.0.0.1:5173/products)选择规格。未建账显示暂不可售，已建账且无可用量显示售罄。更新商品信息后重新查询库存。

停用时先关闭两个页面开关，再撤 Gateway 库存路由、停 Inventory，最后撤 User 库存权限。保留余额、流水、回执和待处理事件。库存命令仅有本地测试入口，没有下单、消息投递或定时释放进程。

## 收货地址和购物车联调

从[商城首页](http://127.0.0.1:5173/)登录，点昵称 → 收货地址。点顶部购物袋 → 购物车，或从全部商品 → 商品详情 → 选款 → 加入购物车 → 查看购物车。仅使用合成收货资料。购物车按当前价格估算，不预占库存。

1. 先完成商城身份及真实商品联调。首次安装用迁移账号检查重名，已有对象时停止。对已有 V2 的 fluxcore_user 执行 [V3](../fluxcore-user/src/main/resources/db/migration/V3__shipping_address.sql)。新建 utf8mb4 库 fluxcore_cart，执行 [V1](../fluxcore-cart/src/main/resources/db/migration/V1__cart.sql)。无需回填。
2. User 运行账号仅追加 address_book 的 SELECT、INSERT、UPDATE 和 shipping_address 的同三项及 DELETE。独立 Cart 账号对 cart_header、cart_item 分别授同样的头表和行表权限。把 Cart 的 spring.datasource.username 和 spring.datasource.password 写入权限 600 的本机私有文件 `.fluxcore/cart-private.properties`，禁止提交。
3. 在 IDEA 保留原有配置。User 的 SPRING_PROFILES_ACTIVE 追加 address-local，Gateway 在 mall-local、product-local 基础上追加 address-local,cart-local。CartApplication 使用 SPRING_PROFILES_ACTIVE=cart-local 和 FLUXCORE_CART_SETTINGS 指向上述文件绝对路径。User 18082、Product 18083、Cart 18088 均用 IPv4 回环。Auth 使用 IPv6 回环。
4. Mall 的 .env.development.local 打开 VITE_ADDRESS_LOCAL=true、VITE_CART_LOCAL=true 和 VITE_PRODUCT_LOCAL=true，重启开发服务器。地址可独立启用。检查未登录不能读私有接口、登录后刷新能恢复数据。回退按相反顺序关闭入口和对应 profile，停用 Cart，保留表及版本。

浏览器回归可执行 `node scripts/check-mall-members.cjs`。只在隔离库运行，需 Node 可加载 Playwright、本机 Chrome、首个可选商品在售、空地址簿和空车测试账号。设置 FLUXCORE_DAY3_TEST=isolated、FLUXCORE_TEST_BUYER（day3_b 后接八位小写十六进制）和 FLUXCORE_TEST_PASSWORD_FILE（私有文件路径）。脚本会在该账号创建、修改并移除测试数据。

## 订单确认与下单联调

从[商城首页](http://127.0.0.1:5173/)登录，个人中心先添加合成收货地址。全部商品 → 选择有库存的规格 → 立即购买，或购物袋 → 勾选 → 去结算。核对收件人和金额后提交。在昵称 → 我的订单中查看结果。报价有效期 5 分钟，创建超时 60 秒，待支付 15 分钟后自动发起释放。支付和主动取消未接入。原购物车行保留，同版本再次结算会指向原单。

### 首次安装

本机已完成。其他环境先完成上节，再使用迁移身份检查同名对象。新建 utf8mb4 的 fluxcore_order，执行 [Order V1](../fluxcore-order/src/main/resources/db/migration/V1__order_checkout.sql)。已有库存 V1 的 fluxcore_inventory 执行 [Inventory V2](../fluxcore-inventory/src/main/resources/db/migration/V2__inventory_delivery.sql)。当前版本启用 order-local 前还须执行下节的 Order V2 和 Inventory V3，即使不开模拟支付也需要。跳过已执行版本，不回填历史消息。

- Order 独立运行账号对订单头、收件、发件和预览表授 SELECT、INSERT、UPDATE，对明细只授 SELECT、INSERT，DELETE 只授预览表。将 spring.datasource.username、spring.datasource.password 写入 .fluxcore/order-private.properties。库存账号增加 inventory_delivery 的 SELECT、INSERT、UPDATE 和 inventory_outbox 的 SELECT、UPDATE(status)。
- 在忽略的根 .env 分别配置 MQ_ORDER_SECRET 和 MQ_INVENTORY_SECRET，两份独立随机十六进制值。订单和库存各自的私有 properties 中配置 fluxcore.mq.key、fluxcore.mq.secret。账号分别为 fluxcore_order_mq、fluxcore_inventory_mq，与对应密钥配对。文件权限 600，禁止提交、粘贴凭据或输出展开后的 Compose。
- 先确认 Broker 数据卷和维护窗口。以下启动命令在 ACL 配置变化时会重建 Broker 并短暂中断消息。初次创建两个专用主题前排查重名。保持命令和结果的发布与消费授权相反，禁止用管理账号启动应用。

```sh
docker compose config -q
docker compose up -d --no-deps broker
docker compose exec -T broker sh mqadmin clusterList -n namesrv:9876
docker compose exec -T broker sh mqadmin updateTopic -b 127.0.0.1:10911 -n namesrv:9876 -t fc_order_stock_cmd_v1 -r 2 -w 2
docker compose exec -T broker sh mqadmin updateTopic -b 127.0.0.1:10911 -n namesrv:9876 -t fc_inventory_order_result_v1 -r 2 -w 2
docker compose exec -T broker sh mqadmin consumerProgress -n namesrv:9876
```

### 启动与授权

在根目录使用 JDK 25 执行 `mvn -pl fluxcore-order,fluxcore-inventory -am package`。在 IDEA 运行两个 JAR 配置，日志见 Run。更改 Java 后先重新打包。每个服务只能运行一个实例。当前机器 Maven 打包已包含 RocketMQ 的日志依赖，IDEA 普通 Application 类路径曾缺少该依赖。

| 服务 | 配置 | 附加设置 |
| --- | --- | --- |
| Inventory 18084 | FluxCore Inventory JAR | inventory-local,order-local。FLUXCORE_INVENTORY_SETTINGS 指向 .fluxcore/inventory-private.properties 绝对路径 |
| Order 18085 | FluxCore Order JAR | order-local。FLUXCORE_ORDER_SETTINGS 指向 .fluxcore/order-private.properties 绝对路径 |
| User、Gateway | 原 Application 配置 | 保留商城、购物车、商品、库存、地址相关 profile，追加 order-local |
| Mall、Admin | 原前端配置 | 各自 .env.development.local 增加 VITE_ORDER_LOCAL=true，重启 Vite |

**交易中心默认隐藏**。经授权后在 User 的 FLUXCORE_ORDER_READERS 中按逗号列出获准的员工数字 ID。重启 User 并刷新 Admin 身份。工作台 → 订单查询，或顶部交易中心 → 订单查询，手机用后台导航抽屉。撤权时移除对应 ID 并重启 User。保留其他授权配置，不能以角色替代名单。

### 排障与回退

按订单号只读核对 trade_order、order_outbox、order_inbox，再在库存侧核对 reservation、inventory_outbox 和 inventory_delivery。关注 WAIT_GAP、DEAD、CLOSING 停留时间与消费积压。只对登记的新消息按原 ID 重放，禁止批量发送旧 PENDING。先关闭两端入口并在入口层暂停新增预览与提交，保留查询、消费、超时任务和释放。确认无在途订单和异常预占后，移除新增 profile，保留数据库和主题。

[浏览器回归](../scripts/check-order-checkout.cjs)会真实下单，只能使用隔离库、专用 Broker 和合成账号。需 Node 能加载 Playwright、Chrome，FLUXCORE_ORDER_TEST=isolated，FLUXCORE_TEST_BUYER 为 day3_b 后接八位小写十六进制，FLUXCORE_TEST_PASSWORD_FILE 和 FLUXCORE_TEST_ADMIN_PASSWORD_FILE 指向各自私有口令文件。预置默认收件人“核对测试”、可售首款、已授权 local_admin，运行 `node scripts/check-order-checkout.cjs`。不得连接日常库执行。

## 主动取消和本地模拟支付

仅用于本机模拟，无真实资金、退款和外部回调接口。商城首页 → 昵称 → 我的订单 → 待支付详情，可取消或确认模拟支付。请求超时先刷新详情，禁止重复自动提交。支付中仍可取消，最终状态由 Order 裁决。

### 首次升级

1. 暂停下单，核实无未决预占和积压，备份订单与库存并在独立库试恢复。用迁移账号分库依次执行 [Order V2](../fluxcore-order/src/main/resources/db/migration/V2__payment.sql)、[Inventory V3](../fluxcore-inventory/src/main/resources/db/migration/V3__trade_conflict.sql)。各服务仅对本库 trade_message_conflict 增加 SELECT、INSERT、UPDATE，Order 同样授权 order_payment_inbox。
2. 创建独立 utf8mb4 库 fluxcore_payment，执行 [Payment V1](../fluxcore-payment/src/main/resources/db/migration/V1__payment.sql)。专用账号 fluxcore_payment_app 对 payment_inbox、payment_ledger 仅 SELECT、INSERT，其他四表另加 UPDATE。不给 DDL 和跨库权限。
3. 根目录私有 .env 新增随机 MQ_PAYMENT_SECRET。权限 600 的 .fluxcore/payment-private.properties 写入 spring.datasource.username、spring.datasource.password、fluxcore.mq.key（fluxcore_payment_mq）与 fluxcore.mq.secret（同 MQ_PAYMENT_SECRET）。保留原 Broker 数据卷，核对挂载后更新 ACL 和主题。

```sh
docker compose config -q
docker compose up -d --no-deps broker
# 等待 brokerStatus 成功后执行
docker compose exec -T broker sh mqadmin brokerStatus -n namesrv:9876 -b 127.0.0.1:10911
for topic in fc_order_payment_cmd_v1 fc_payment_order_result_v1; do
  docker compose exec -T broker sh mqadmin updateTopic -n namesrv:9876 -b 127.0.0.1:10911 -t "$topic" -r 2 -w 2
done
mvn -pl fluxcore-order,fluxcore-inventory,fluxcore-payment -am package
```

### 日常启动和排障

在上节配置基础上，User、Gateway、Order 追加 payment-local。IDEA 启动 FluxCore Payment JAR（18086），启用 payment-local，FLUXCORE_PAYMENT_SETTINGS 指向上述 properties 绝对路径。先启动依赖和消费服务，再开网关。两端 .env.development.local 同时设置 VITE_ORDER_LOCAL=true 和 VITE_PAYMENT_LOCAL=true 后重启 Vite。

Admin 工作台 → 交易中心 → 支付记录，仅按完整订单号只读核对。User 取 FLUXCORE_ORDER_READERS 和 FLUXCORE_PAYMENT_READERS 两个逗号分隔的员工 ID 名单交集。后者默认空，单有订单权限看不到流水。经单独授权变更名单后重启 User 并刷新身份。

```sh
curl -fsS http://127.0.0.1:18086/actuator/health
docker compose exec -T broker sh mqadmin consumerProgress -n namesrv:9876
```

按订单号、支付号、事件号与 TraceId 核对 order_outbox、payment_order、payment_ledger、payment_outbox、order_payment_inbox、库存流水及各库 trade_message_conflict。关闭后到账保留 REVIEW，人工核对，禁止自动退款或回改订单。回退先关双端开关，在网关拦截新增交易写入并隔离直连，保留消费、超时与核对。清空在途并确认无异常余额后再停 payment-local，保留库表和主题，不用旧版本覆盖新状态。

仅在专用隔离库和 Broker 下扩展上节浏览器回归，追加 FLUXCORE_PAYMENT_TEST=isolated 和测试员工双权限。Maven 集成测试另需 FLUXCORE_ORDER_TEST=isolated、FLUXCORE_ORDER_SETTINGS 和 FLUXCORE_PAYMENT_SETTINGS 指向隔离配置，禁止复用日常凭据。

## 营销中心与权益交易

### 本机启用

1. 在已有订单、支付、库存和双端登录都可用的环境，先关闭新增写入，核对各库待发消息、订单及卷挂载。备份 fluxcore_order，在隔离 MySQL 试恢复并应用 [Order V3](../fluxcore-order/src/main/resources/db/migration/V3__order_benefit.sql)。历史订单须保持原金额、空优惠和 NONE。
2. 由迁移身份新建独立库 fluxcore_marketing，执行 [Marketing V1](../fluxcore-marketing/src/main/resources/db/migration/V1__marketing.sql)。核对版本后对 fluxcore_order 只执行一次 V3。营销应用仅在本库拥有 SELECT、INSERT，除回执与 Inbox 外按需加 UPDATE。原订单账号增加本库 order_benefit_inbox 的 SELECT、INSERT。应用账号不授予 DDL 或跨库权限。
3. 私有 .env 增加独立的 MQ_MARKETING_SECRET 和 MARKETING_REDIS_SECRET，使用随机十六进制值。私有 .fluxcore/marketing-private.properties 填写 spring.datasource.username、spring.datasource.password、spring.data.redis.username（fluxcore_marketing）、spring.data.redis.password、fluxcore.mq.key（fluxcore_marketing_mq）、fluxcore.mq.secret。Redis 与 MQ 密钥分别对应 .env 两项。权限 600，禁止入库。仅允许 Redis 操作 mk:* 键。健康检查使用 PING。
4. 核实 redis-data、broker-data 挂载，确认可短暂重启。以下命令更新两个容器的 ACL，保留卷。等待 Broker 就绪再创建主题。

```sh
docker compose config --quiet
docker compose up -d --no-deps redis broker
docker compose exec -T broker sh mqadmin brokerStatus -n namesrv:9876 -b 127.0.0.1:10911
for topic in fc_marketing_grant_v1 fc_order_benefit_cmd_v1 fc_benefit_order_result_v1; do
  docker compose exec -T broker sh mqadmin updateTopic -n namesrv:9876 -b 127.0.0.1:10911 -t "$topic" -r 2 -w 2
done
mvn -pl fluxcore-marketing,fluxcore-order,fluxcore-user,fluxcore-gateway -am package
```

5. 在 IDEA 启动 FluxCore Marketing JAR（18087），启用 marketing-local，FLUXCORE_MARKETING_SETTINGS 指向上述 properties 绝对路径。User、Order、Gateway 保留原有配置并追加 marketing-local。迁移后重启 Order 刷新列信息。先启动业务服务再开网关。Admin、Mall 各自私有 .env.development.local 设置 VITE_MARKETING_LOCAL=true 并确认 Vite 已重载。
6. User 的 FLUXCORE_MARKETING_READERS、FLUXCORE_MARKETING_WRITERS 为逗号分隔的员工 ID，默认空。使用 properties 时对应 fluxcore.marketing.readers、fluxcore.marketing.writers。写入要求同时在两份名单、具有 ADMIN 角色和商品读取权限。仅按明确授权修改。重启 User 后刷新权限。订单与支付查询仍各自授权。

### 秒杀临近结束时恢复名额

- Marketing 启动参数 `--fluxcore.marketing.flash-early-recovery.enabled=true` 单独启用，默认关闭。与下方反馈复核开关独立。多实例应使用一致配置，同机运行前另查 BUG-012 的客户端标识风险。
- 只在进行中秒杀最后 30 秒、数据库仍有名额、Redis 余量为零且所有真实预扣满 5 秒时尝试提前检查。锁忙跳过，安全切代并按持久记录重建成功才开放。不要按 503 或查询无记录手动退还。剩余不足 5 秒的场次可能无法重新开放。
- 按分钟查看“秒杀提前核对”。对比 candidates 候选、lockBusy 锁忙、skipped 条件失效或未开放、switched 已切代、published 已开放、scanFailures 单场扫描异常。maxIntervalMs 为最大扫描间隔，maxRecoveryMs 为最大提前尝试耗时。按活动和代次追踪“提前核对”及失败日志，结合排队、已发、余量和领取记录核验。
- 回退时关闭所有 Marketing 实例的提前开关并重启。保留查询和消息消费，观察 REBUILDING 的活动是否由普通扫描超时接管。禁止降低 epoch、清键或重发领取。关闭后短场次仍有名额闲置风险。

### 秒杀领取反馈

- 按 Marketing、Gateway、Mall 顺序升级。Marketing 侧 `fluxcore.marketing.flash-review.enabled` 默认关闭。需要启用时在该服务启动参数加入 `--fluxcore.marketing.flash-review.enabled=true` 并重启。保留原营销与商城开关。关闭合并不影响本人反馈接口。
- 从商城首页 → 限时秒杀 → 活动 → 抢购买资格进入。仅在明确售罄时结束，未核清时不重复提交。登录买家可经 `GET /api/mall/marketing/campaigns/{campaignId}/claim-feedback` 核对本人结果。后台发放进度只统计持久记录。
- 有复核流量时查看 Marketing 每分钟的“秒杀复核”日志。waiting 和 peak 是当前及区间峰值，probes 和 batches 是共享探测及分批查询次数，rejected 是拒绝次数，unknown 是未核清次数。首响待确认率需另用全部首次请求作分母。异常时先关闭合并并重启 Marketing，保留消息消费和查询；若撤回接口，依次回退 Mall、Gateway、Marketing，不清库、不清 Redis、不重发领取。

### 营销发放对账与商城首查

商城首查与 Marketing 历史核对独立，默认关闭，均无需改表。下述领取优先模式另需 V2 索引。

- Mall 在本机开发环境文件设置 `VITE_FLASH_DELAY_FIRST_CHECK=true` 后重启 Vite，静态包需要重新构建。首页 → 限时秒杀 → 活动详情 → 抢购买资格。仅新受理的 202 排队秒杀在 400–650 ms 后首次自动核对。可提前手查。写入结果未知立即核对，禁止自动重交。移除开关重启或重新构建恢复原节奏。
- Marketing 在一台 marketing-local 实例追加 `--fluxcore.marketing.grant-reconciliation.enabled=true` 并重启。看 grant audit 日志中的 status、counts、visited、complete、lastSuccess 和 oldestUnresolvedSeconds。每 30 秒独立扫描，DEAD 直接核对，其他记录满 120 秒判定，扫描周期随历史量增长。停用时去掉参数并重启。
- CHECK_FAILED 表示检查失败，先看数据库连接与索引。CONFLICT 先保留证据并核对归属。UNRESOLVED 核对租约、权限、发送次数和消费积压，稍后用新快照复查。DEAD 且 GRANTED 已发放，EXPIRED 为券过期失败。不得凭发送状态重投、改状态、退额或补发。

`oldestUnresolvedSeconds` 仅表示当前状态本页未决事件的最大年龄，0 不代表其他页已清零。120 秒是判龄门槛，发现时间还取决于扫描位置。排查漏报时可按活动执行[排队领取反查](experiments/2026-12-26/inspect-queued.sql)，结合[实验边界](experiments/2026-12-26/README.md)解读。

#### 领取优先模式（隔离验证）

1. 先看[对照实验与启用门槛](experiments/2026-12-26/queue-first.md)。日常环境需单独安排维护。在独立维护连接上核对目标库、UTC、表结构、长事务、元数据锁、磁盘和现有索引。若已存在同名索引先检查列序和可见性，不重复执行。
2. 由维护账号一次执行 [V2 迁移](../fluxcore-marketing/src/main/resources/db/migration/V2__claim_audit_index.sql)，等待元数据锁最多 5 秒，要求 INPLACE 与 LOCK=NONE。失败时断开维护连接、排查阻塞，禁止降级为阻塞建表。用 `SHOW INDEX FROM claim` 确认 ix_claim_audit 可见且依次为 state、accepted_at、id，保留 ix_queue。应用无需 DDL 权限。
3. 部署新版，仅在一台已开总开关的 Marketing 实例追加 `--fluxcore.marketing.grant-reconciliation.queue-first-enabled=true` 后重启。启动时索引校验不通过会记录错误并沿用历史模式。修复后需重启。运行期间索引不可用会报告 CHECK_FAILED。
4. 检查 `status=QUEUED` 的 counts、missingOutbox 和 complete。按数据库 UTC 受理时间反查满 120 秒的领取，每轮冻结上界，每批最多 50 条，周期结束后等 10 秒。另轮转 DEAD、PENDING、SENT，每次一个状态。MISSING_OUTBOX 用领取 ID 查证，若同时冲突则记 CONFLICT 并保留缺失标志。分类与历史页命中可能重合，不能相加。
5. 首周期及之后每三个周期看 `grant audit global`。sampledAt 为 UTC，queuedCount 和 overdueCount 分别统计排队总数与超龄数，两个 oldest 字段从领取受理时间计算。空队列数量为 0，年龄为 null。CHECK_FAILED、UNKNOWN、STALE 或日志停止超过 90 秒均不能认定已清空。多个实例只选同一库最新有效样本。
6. 回退时去掉子开关重启，确认恢复 30 秒历史调度。压力仍高可关总开关。索引保留，另行评估移除。无需回写领取、重投事件或重建其他服务。

#### 手工复核发放证据

用只读账号连接营销库。把样本事件 ID 绑定到下列查询的问号，只核对必要字段。若仅知道领取 ID，先按 marketing_outbox 的 aggregate_id 和 event_type 查找对应事件。查不到须单独调查，仅历史扫描时无法覆盖缺失的发件记录。

```sql
SELECT o.event_id, o.status, o.attempts, o.due_at, c.id AS claim_id, c.state,
       c.reason, i.event_id AS consumed, b.id AS benefit_id, b.state AS benefit_state,
       EXISTS (SELECT 1 FROM trade_message_conflict f WHERE f.source_id=o.event_id) AS conflict
FROM marketing_outbox o
LEFT JOIN claim c ON c.id=o.aggregate_id
LEFT JOIN marketing_inbox i ON i.event_id=o.event_id AND i.aggregate_id=c.id AND i.event_type=o.event_type
LEFT JOIN benefit b ON b.claim_id=c.id AND b.campaign_id=c.campaign_id AND b.customer_id=c.customer_id
WHERE o.event_id=? AND o.event_type='GrantBenefit';
```

### 核验与回退

- 查健康和公开活动。空活动时 items 为空，未授权后台账号不显示中心。具备权限后，从工作台或顶部营销中心进入「秒杀活动」「优惠券」。商城首页 Banner 下方可进入两类活动，昵称菜单进入「我的权益」。
- 排查时按 requestId 查 operation_receipt，按 campaign_id 复核 campaign.queued、issued、claim 和 benefit。按 order_no 查 benefit_binding 与订单快照，按 event_id 查双侧 Inbox、Outbox 和 trade_message_conflict。对账关注已关闭单残留锁、已付未核销、负余额和单人重复发放。禁止凭 Redis 数值补发。
- 降级时 Marketing 设置 FLUXCORE_MARKETING_WRITES=false 停新发放，保留停止操作、本人查询和消息。待现有权益处理完再设置 Order 的 FLUXCORE_MARKETING_CHECKOUT=false，关闭新优惠试算和提交。配置变更需重启相应服务。必要时关闭两端入口。保留营销消费、支付、超时和对账，未清账前不移除服务、库表或主题。不要直接回退至不认识权益状态的旧订单版本。

```sh
curl -fsS http://127.0.0.1:18087/actuator/health
curl -fsS 'http://127.0.0.1:18080/api/mall/marketing/campaigns?kind=FLASH'
for group in fc_marketing_grant_v1_c fc_marketing_order_v1 fc_order_benefit_v1; do
  docker compose exec -T broker sh mqadmin consumerProgress -n namesrv:9876 -g "$group"
done
```

## 运行中重新打包与订单预览排障（BUG-007）

本机 macOS 上，十个应用的普通包位于 `target/plain/`。IDEA 和命令行继续启动 `target/<模块名>-<版本>.jar`。Common 与 Reliable Message Starter 仍从各自的 `target/` 提供类库。打包后已有进程继续执行旧代码，需通过 IDEA 重启对应服务才能加载新代码。避免同时启动多个构建或在打包未结束时启动服务。

在仓库根目录执行以下检查。

```sh
# 在临时副本打包两次，比较旧文件句柄的 SHA-256 和新产物结构
python3 scripts/check-repackage.py
# 验证当前版本，逐个临时启动新包并检查端口冲突
mvn verify
python3 scripts/check-services.py
```

若商城订单预览约 5 秒后返回 503，先按 TraceId 对照 Gateway 的 elapsedMs 和 Order 的 checkout 日志。elapsedUs 使用微秒，local 为本地验签和范围检查，me 为本人查询，body 为读取解析，addresses 为地址查询，直购查 product，购物车查 cart。inventory 按 SKU 记录并发调用，persist 为预览落库，不能将并行耗时直接相加。阶段退出时才记录，缺少一段日志不能单独证明下游超时。

### 预览认证实验开关

[隔离验证及本机验收记录](../openspec/changes/archive/2026-12-28-reduce-checkout-auth-contention/review.md)，两项默认均为 false。修改对应进程启动参数后重启该副本，不覆盖运行中的 JAR。本机已授权的验收启动通过 IDEA 临时传入两项开关，常规启动仍默认关闭。

|服务|隔离实例参数|检查方法|
|---|---|---|
|Auth|`--fluxcore.auth.machine-secret.early-review-enabled=true`|连续访问时查 `machine domain` 日志。每域首次 cold，完整成功满 45 秒后首个命中 early，60 秒起拒绝沿用旧结果。等待者最多等 500 ms，超时返回 503。每次仍内省令牌。|
|Order|`--fluxcore.order.preview.combined-address-enabled=true`|按同一 TraceId 核查直购预览仅一次 addresses、无 me，User 有一次内省。购物车和营销仍各自鉴权。提交重新查询本人并核价。|

回退时移除相应参数或显式设置为 false 并重启。重启 Auth 后重新登录，确认旧令牌拒绝。双关时直购预览恢复 me 和 addresses 两次调用。无数据库迁移。

```sh
pid=$(lsof -nP -t -iTCP:18085 -sTCP:LISTEN)
lsof -p "$pid" | grep 'fluxcore-order.*jar'
ls -li fluxcore-order/target/*.jar fluxcore-order/target/plain/*.jar
```

检查原句柄大小、文件号及 JVM 类加载异常。旧文件号和新包不同属于正常现象。若原句柄被截短，先确认新包完整，再通过 IDEA 重启受影响服务。用有效买家分别验证直购和购物车预览。提交结果不明时先查询订单状态，避免重复提交。退回旧构建配置前先停服，完成打包后再启动。

## Day 6 本地搜索

沿用 MySQL、RocketMQ 和 Elasticsearch。仅在本机回环网络使用。Search 不接收浏览器或业务请求。应用依赖如下。

| 进程 | ES 本机账号及权限 | MQ 权限 | 本地文件 |
| --- | --- | --- | --- |
| Product | fcsearchproduct 对 fc_products_read 仅读 | fc_product_search_v1 发布 | .fluxcore/product-private.properties |
| Order | fcsearchorder 对 fc_orders_read 仅读 | fc_order_search_v1 发布 | .fluxcore/order-private.properties |
| Search | fcsearchworker 对 fc_products_v*、fc_orders_v* 读取及 index | 订阅两主题，各自消费组为主题名加 _c | .fluxcore/search-private.properties |

### 初始化与开关

1. 在已初始化的商品、订单库核对迁移历史。使用受控管理账号分别执行 Product V2 和 Order V4 的 search_outbox 迁移一次。触发器以创建者权限写入，保留其权限。应用账号分别授予本域 search_outbox 的 SELECT、UPDATE。确认商品库有 1 个 search_ 触发器，订单库有 2 个。商品 SPU 变更依赖同事务写入 product_audit，订单创建依赖 ReserveInventory 写入，后续状态变化依赖 trade_order 更新。新增写入路径必须验证这些条件。
2. 用本地 ES 管理身份创建表中角色和同名 native 用户。每个身份独立生成密码，禁止把管理身份写入应用配置。首次在仓库根目录执行下列命令。已有索引跳过创建。脚本通过 Compose 容器内部环境访问管理接口。

```sh
python3 scripts/search/bootstrap.py create product --first
python3 scripts/search/bootstrap.py create order --first
```

3. 三个账号各生成独立 MQ 密钥，写入未跟踪的 .env 中的 MQ_SEARCH_PRODUCT_SECRET、MQ_SEARCH_ORDER_SECRET 和 MQ_SEARCH_WORKER_SECRET。按 compose.yaml 在 Broker 启用三组 ACL，已运行的 Broker 在维护窗口应用配置。用下列命令创建两个主题。

```sh
for domain in product order; do
  docker compose exec -T broker sh mqadmin updateTopic -b 127.0.0.1:10911 -n namesrv:9876 -t "fc_${domain}_search_v1" -r 2 -w 2
done
```

4. 每个私有文件中分别填入 search.user、search.password、search.key 和 search.secret，依次为 ES 用户、ES 密码、MQ 账号、MQ 密钥。文件仅限本人读写。Search 另填 search.product.targets=fc_products_v1 和 search.order.targets=fc_orders_v1。IDEA 启动 io.fluxcore.search.SearchApplication，设置 SPRING_PROFILES_ACTIVE=search-local 和 FLUXCORE_SEARCH_SETTINGS 指向该文件绝对路径。检查 http://127.0.0.1:18089/actuator/health 和两个消费组在线。
5. 在 Product 和 Order 原有配置中加 search.send=true，重启后对存量数据回填。重复回填会产生新版本。确认无积压和差异后设置 search.read=true，重启两域并加载新版 Gateway。两个前端各自设置 VITE_SEARCH_LOCAL=true 并重启 Vite，保留原商品和订单开关。三类功能开关均默认关闭。

```sh
python3 scripts/search/bootstrap.py backfill product
python3 scripts/search/bootstrap.py backfill order
docker compose exec -T broker sh mqadmin consumerProgress -n namesrv:9876
python3 scripts/search/audit.py product
python3 scripts/search/audit.py order
```

### 对账、重建与回退

- 对账脚本每域最多 10000 条，检查未发送事件、源字段与最新快照、ES 文档字段及外部版本。持续写入时可能出现短时差异。后台进度只检查订单版本，上限 1000 单。消费组零积压仍需检查重试和死信，失败按事件号排查。历史 DEAD 会阻止切换，需保留证据并单独处置。
- 以订单为例，执行 `python3 scripts/search/bootstrap.py create order --version v2`。改为 search.order.targets=fc_orders_v1,fc_orders_v2，重启 Search 并确认所有实例双写后回填订单。执行 `python3 scripts/search/audit.py order --version v2`。商品域替换为 product 与 fc_products_v2。
- `python3 scripts/search/switch_alias.py order v1 v2` 默认只核对和预演。仅在获批维护窗口，停止相关写入且确认没有支付或超时任务在途，等待事务、发件箱、MQ 重试全部排空并核对死信。无法保证则中止。人工核实后才能追加 `--writes-frozen-and-queues-drained`。该标志只声明人工检查结果。脚本刷新、复核两代数据并一次性移除及添加别名。检查读别名后恢复写入，保留双写。回切时在相同条件下互换 v2 与 v1。失败时先查实际别名，禁止盲目重复操作。
- 日常回退先关闭两个前端搜索开关，再关闭 search.read。需要停止投递时关闭 search.send。重启对应进程，保留表、触发器、消息和索引，注意发件箱增长。恢复投递后重新核对。

## 日常 Marketing 消费恢复

仅在 IDEA 的 FluxCore Marketing JAR 的 VM options 添加 `-Dcom.rocketmq.remoting.client.closeSocketIfTimeout=false`。保留 marketing-local、原配置路径与消费组，不写入全局环境。该属性同时影响生产者，须关注半开连接和发送超时。

```bash
pid=$(lsof -nP -tiTCP:18087 -sTCP:LISTEN)
jcmd "$pid" VM.system_properties | grep '^com.rocketmq.remoting.client.closeSocketIfTimeout='
for group in fc_marketing_grant_v1_c fc_marketing_order_v1; do
  for op in consumerConnection consumerStatus consumerProgress; do
    docker compose exec -T broker sh mqadmin "$op" -n namesrv:9876 -g "$group"
  done
done
```

切换前和就绪后第 0、30、60、120、300 秒记录成员、消费报告中的实际 ProcessQueueInfo、位点、积压和在途。无流量时新增消费待验证。60 秒内未获分配、积压持续且连续两段位点不动、重复权益或持续发送超时，暂停推广，撤销新增参数，以原组重启复核。禁止在日常暂停 Broker、造数或重置位点。

## 营销权益发件人工恢复

开关默认关闭。日常 5174 经 18080 接入，员工登录走 18081。隔离 6174 使用 19081 和独立数据。真实恢复须单独授权，写入演练仅用隔离样例。发送耗尽 DEAD 可能已有权益，SENT 也不能证明已消费。RocketMQ 消费死信、证据冲突、缺发件或再次耗尽都需人工排查，不得直接补发、重建事件或改名额。

1. 核准目标库、消息环境、端口和账号。先在独立实例试恢复营销库备份并核对行数。迁移身份仅在缺表时执行 [V3](../fluxcore-marketing/src/main/resources/db/migration/V3__grant_decision.sql)，核对生成列、唯一键、CHECK 和历史索引。已有等价表跳过，结构漂移暂停。仅追加新表 SELECT，操作名单留空，两端 requeue 关闭。先部署服务，保留原营销和 Mall 运行配置。
2. User、Gateway、Marketing 均启用 `fluxcore.marketing.messages.enabled=true`。User 的 `fluxcore.marketing.messages.readers` 填写获准的在职员工 ID。日常仅允许核准后的 local_admin。Gateway 可在 IDEA 单独设置 FLUXCORE_MARKETING_MESSAGES_ENABLED=true。Admin 使用 `VITE_STAFF_LOCAL=true` 和 `VITE_GRANT_MESSAGES=true` 重启或重新构建。授权服务配置变更需重启对应实例。
3. 先检查 5174 的 /api/admin/me 只有消息读权，默认 DEAD 为空时用 SENT 查详情。只读通过且处置权限已获批准后，应用追加新表 INSERT，依次在 Marketing、User 启用 `fluxcore.marketing.messages.requeue=true`，User 设置 `fluxcore.marketing.messages.operators`。操作人须在职、ADMIN 且同时在两个名单。营销写入总开关必须允许写入。通过工作台或顶部运维中心 → 异常消息进入，手机使用后台导航抽屉。
4. 对照原发件、消费、权益、冲突和租约，确认故障确实排除。排队满 120 秒只是必要条件。每事件只能恢复一次发送周期，最多 6 次发送。选择原因后确认，受理后刷新详情并按原买家核对。未知时仅凭原请求号查本人回执，不重复点击或手工清空决定表。
5. 回退先在全部 Marketing 实例关闭恢复开关并重启，再撤销 User 操作名单和开关。核对在途请求和仍在发送的 PENDING，排空后撤新增 INSERT。需要退出只读时关闭前端入口及三端查询开关，重启后撤新增 SELECT。保留审计表和所有已受理业务事实，禁用操作不会撤回已受理消息。

## 订单履约联调

仅使用隔离测试订单。日常库迁移、账号授权和开关切换需要单独安排。默认关闭，未配置名单的管理员也看不到入口。

1. 在已完成 Order V1–V4 的目标库审核并执行 [V5](../fluxcore-order/src/main/resources/db/migration/V5__order_fulfillment.sql)，核查订单外键、承运商与运单号联合唯一键及应用账号对新表的查询、插入和更新权限。无历史回填，符合条件的历史订单也会出现在待发货列表。
2. 保留既有认证、订单和支付配置，在 User、Order、Gateway 的活动配置中保留 `order-local,payment-local` 并追加 `fulfillment-local`。User 的 `fluxcore.fulfillment.readers` 填允许查询的员工 ID，多个用英文逗号分隔。先验只读，再将获准发货的管理员 ID 同时列入 `fluxcore.fulfillment.shippers`。改配置后重启对应进程。订单查询权限独立。
3. Admin、Mall 在现有订单和支付功能开启的基础上增加 `VITE_FULFILLMENT_LOCAL=true`，重启 Vite 或重新构建。后台从工作台或交易中心进入发货管理。支付成功、库存已确认、无权益或已核销且无异常的订单才能发货。整单单运单，提交后不能编辑。商城从个人中心 → 我的订单 → 待收货 → 查看详情确认收货。
4. 响应中断时用“重新检查”按单核实，不重复发货。回退时先清空发货名单并重启 User，关闭两端开关，再撤下网关和服务的履约配置。保留履约表与审计记录。

[双端契约和验收场景](../openspec/changes/archive/2026-12-30-add-order-fulfillment/design.md) · [隔离验证记录](../openspec/changes/archive/2026-12-30-add-order-fulfillment/review.md)

## 整单售后联调

1. 先核对 Order V5、Payment V1、Inventory V3 和库存流水的现有 CHECK。备份三库、应用配置与 Broker ACL，记录订单和履约数据摘要。依次执行 [Order V6](../fluxcore-order/src/main/resources/db/migration/V6__after_sales.sql)、[Payment V2](../fluxcore-payment/src/main/resources/db/migration/V2__after_sales.sql)、[Inventory V4](../fluxcore-inventory/src/main/resources/db/migration/V4__after_sales.sql)。分别新增 6、4、4 张表。DDL 中断后先核对已提交结构，禁止整份重跑。
2. 各应用仅访问本库。新增收件、发件、冲突表和 Order 的 after_sale 需要 SELECT、INSERT、UPDATE。动作、寄回、退款、回补明细只授 SELECT、INSERT。核对原库存账号可更新数量、版本和更新时间。
3. 按 compose.yaml 核对运行中 Broker 的主题和组权限。Order 发布命令并订阅结果，Payment 处理退款，Inventory 处理回补。仅编辑 Compose 文件不会改变现有容器。以下命令用于首次创建缺失主题和启动后检查消费组。

```sh
for topic in fc_refund_cmd_v1 fc_refund_result_v1 fc_restock_cmd_v1 fc_restock_result_v1; do
  docker compose exec -T broker sh mqadmin updateTopic -n namesrv:9876 -b 127.0.0.1:10911 -t "$topic" -r 2 -w 2
done
docker compose exec -T broker sh mqadmin consumerProgress -n namesrv:9876 | grep -E 'fc_(payment_refund|inventory_restock|order_refund|order_restock)_v1'
```

4. 保留各服务原有 profiles，追加 `after-sales-local`。先启动 Payment、Inventory，再启动 Order、User、Gateway。保留履约配置，Order 默认关闭新申请。两端增加 `VITE_AFTER_SALES_LOCAL=true` 并重启 Vite。User 私有配置先在 `fluxcore.after-sales.readers` 填入获准员工 ID，验证后台只读入口后，再按授权填写 `fluxcore.after-sales.reviewers` 与 `fluxcore.after-sales.inspectors` 并重启 User。最后设置 Order 的 `fluxcore.after-sales.accept-new=true` 并重启 Order。
5. 从商城头像 → 我的订单 → 查看详情 → 售后服务进入。使用无优惠、正金额、支付成功且库存已确认的普通测试订单。未发货可仅退款，运输中不可申请，签收后未满 168 小时可退货退款。后台从工作台 → 交易中心 → 售后管理进入。
6. 暂停新申请时将 Order 的 `fluxcore.after-sales.accept-new` 改为 false 并重启，复查资格返回 DISABLED。保留冻结判断、存量案件处理、消费者、审计和 RESTOCK 约束。核账完成前不要撤下消息权限或回退旧包。
