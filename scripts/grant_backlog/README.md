# 隔离营销发放积压实验

从仓库根目录运行。依赖 macOS、Bash、JDK 25、Maven 离线依赖、Python 3.13 与 requests、htpasswd、Docker 本地 Unix socket 及预置 mysql:8.4、redis:7.4-alpine、apache/rocketmq:5.3.2 镜像。只用于已批准的独立测试环境。禁止使用 python -O、挂载日常库卷或传入真实账号。不要在其他实验仍运行时并发启动。

## 准备和执行

1. 使用独立干净工作目录，确认 .fluxcore 已被忽略，.fluxcore/backlog12 尚不存在。对照实验基线为 3dd73060 的业务源码。运行 bash scripts/grant_backlog/build.sh，从已提交版本提取副本，仅在副本映射应用与回调端口，离线打包。原仓库的应用源码与 target 不参与写入。
2. 检查 29080–29088、7173、7174、29876、21911、21909 可用。容器固定使用 fluxcore-p1d12 前缀，Redis、MySQL 动态映射至回环地址。实验 JVM 不启用服务发现。预热与测量均使用独立测试凭据。启动前核实本机资源与其他服务状态。
3. 执行下方预演，检查 C0/result.json、bench.out、cleanup.out 后再运行正式组。若失败，保留现场与失败轮目录，先检查停止条件。不要覆盖有效样本。run.py 遇到非零返回会中断后续轮次，finally 终止自己的子进程并按完整容器 ID 和名称停用临时容器。容器退出后临时数据库消失，只有脱敏统计可进入仓库。
4. 正式组结束后运行测试与报告命令。核对每轮输出和停止记录，再检查原服务及端口。不要提交 .fluxcore 下的密钥、原始日志或带身份信息的文件。

```bash
python3 scripts/grant_backlog/run.py C0
python3 scripts/grant_backlog/run.py A1 B1 C1 B2 C2 A2 C3 A3 B3
python3 -B scripts/grant_backlog/test_report.py
python3 -B scripts/grant_backlog/report.py
```

## 数据口径

- A 不加 V2，B 加 V2，C 加 V2 并开启领取优先。各轮 10,000 条历史，2 批预热共 4 次新领取、6 次预览、2 次订单，预热订单先取消。预演 100 条、正式每轮 1,000 条超龄领取同时到期。
- 稳定期 90 秒，排队年龄由 210 秒增至 300 秒。合成数据只用于排空指标。新领取从数据库受理到权益落库，普通下单从提交到轮询首次看到待支付，包含 250 ms 轮询粒度。预览从请求到解析结束。真实重叠按各自发起时刻划分，提交前的预览耗时不纳入下单耗时。
- 业务请求定时并发发送，单笔写入不自动重试。每秒 3 次预览，其中 1 次继续提交，同时发起 2 次领取。仅在测量结束后取消正式订单。原始 http.jsonl 包含预热，latency.jsonl 仅正式窗口。每轮核账目标 11,124 条，包含历史、预热及两类正式领取。
- 连接池等待按 Hikari 累积耗时增量除以获取次数增量，MySQL 锁等待为实例级增量。采样开销计入实验。mqadmin 每 5 秒安排一次，两组串行读取，按返回时间分析，禁止宣称毫秒级位点追平。空 Broker 可能暂未提供位点，启动阶段有界复查，测量后仍要求两组都追平。

本次中止样本使用 python3 -B scripts/grant_backlog/interrupted.py 从 C0、A1-inflight 和 A1 留存目录单独导出。两批预热共 12 条记录，领取响应不代表权益落库。完整 report.py 仅用于九轮均完成的目录。新增异常诊断在负载线程退出后只读采集业务状态和位点，不重试写入，未确认终态时不得判通过。

BUG-015 中止现场可在原机运行 python3 -B scripts/grant_backlog/diagnose.py，只读取 C0、A1-inflight、A1 的归档日志及 Auth JFR。需要 JDK 25 的 jfr。诊断 CSV 中每行代表从 second 开始的一秒，CPU 取该秒内采样值，返回时刻相对于 T0，空值表示未采到。
