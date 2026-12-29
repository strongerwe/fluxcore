# BUG-015 隔离诊断

本目录配合[确认设计](../../../openspec/changes/diagnose-checkout-under-grant-backlog/design.md)及[上层负载脚本](../README.md)使用。运行前核对开发基线、宿主负载、端口、容器及磁盘。工作区需包含本目录和上层 Python 工具，业务源码取自 3dd73060。仅使用本机独立 Docker，禁止连接日常或 6174。依赖 JDK 25 的 jfr、Maven 离线缓存、Python 3.13、requests、htpasswd 和上层说明中列出的镜像。禁用 Python 优化模式。

## 如何复核已有结果

在仓库根目录执行以下命令。第一条只测脱敏导出逻辑，第二条需要本机原始留档，不会启动服务。

```bash
python3 -B scripts/grant_backlog/bug15/test_evidence.py
python3 -B scripts/grant_backlog/bug15/evidence.py
```

导出目录为 doc/experiments/2026-12-29/bug15。导出按固定轮次读到首个未结束目录为止，不可凭文件存在判定八轮完整。检查 rounds 行数、complete 和 audits。缺测留空。所有原始凭据、试验映射、原始日志和 JFR 留在被忽略的 .fluxcore/diag15 下。

## 如何复现

仅在已批准实验范围内使用未占用的新目录。build.sh 从 Git 归档创建隔离副本，端口从 1808x 改到 2908x，回调使用 7173/7174，额外观测仅在副本中。prepare.py 复用上层脚本生成每轮独立驱动。hooks.py 片段由驱动注入，不能直接执行。

```bash
set -e
bash scripts/grant_backlog/bug15/build.sh
python3 -B scripts/grant_backlog/bug15/prepare.py T1
python3 -B .fluxcore/diag15/driver-T1/run.py T1
```

检查 drill.ok、两次 ledger、消费组及 cleanup.out，确认 MySQL 停止后数据仍保留。演练仅提交一笔，丢弃响应后按原买家和预览核对，保留待支付与预占供检查。下列循环遇到错误立即终止，禁止绕过失败轮续跑。

```bash
set -e
test -f .fluxcore/diag15/T1/drill.ok
for tag in A1 B1 C1 D1 D2 C2 B2 A2; do
  python3 -B scripts/grant_backlog/bug15/prepare.py "$tag"
  python3 -B ".fluxcore/diag15/driver-$tag/run.py" "$tag"
  test -s ".fluxcore/diag15/$tag/result.json"
done
```

仅专用进程和按 ID、名称双重校验的专用容器由驱动停止。每轮保留停止的 MySQL 容器与独立卷，避免丢失未决证据，会占用本地磁盘。不要提交原始数据、复用旧轮次目录或批量清理容器。确认退出后核对其他服务。

## 数据口径

- rounds 记录窗口 CPU 采样均值、测量前数据库时间偏差估计、采样重叠峰值、跳过量、业务完成记录数和原批末笔发放时刻。http_ok 仅计预览、下单和领取三类，不含轮询、取消或预热。
- metrics 按轮次使用最近秩。订单计至首次观察待支付，含 250 ms 轮询。claim 计新领取从受理到发放。queries 按同一 Trace 区分首查和库存回查，按工作线程匹配 Mapper 调用。Mapper 耗时包含客户端、映射等成本。秒数相对数据库 T0。
- sql 为 MySQL 按语句摘要的累积值，包含预热，无法逐笔归因。pools 为 Product 的 Hikari 采样，瞬时 pending 不能证明采样间隔没有等待。usage 为 Product JFR 中的主机 CPU、JVM CPU 和 GC 暂停。resources 的 RSS 为进程相加，包含共享页，Docker CPU 可超过 100%。
- sampling 使用单调时钟，跳过行只记录触发时刻。windows 记录原批排队观测。audits 来自两次连续核账及取消后库存断言。dlq_rows 仅统计最后两组 consumerProgress 可见的死信行，不能代替独立死信主题审计。

本次 D2 复现的追加导出使用 python3 -B scripts/grant_backlog/bug15/failures.py，限定该现场的 7 条 503。retained.py 仅供本次 D2 核账，**会启动并再次停止该轮 MySQL**，仅在明确批准的本机隔离核账范围内执行。日常查看使用已导出的 retained.json。
