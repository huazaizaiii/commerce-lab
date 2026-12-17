# 三个详情接口的单策略对照

[商品](../../catalog-service/performance-test/README.md) · [订单](../../order-service/performance-test/README.md) · [库存](../../inventory-service/performance-test/README.md)

[三服务实测对照总表](RESULTS.md)

## 实验范围

本次实验在 macOS 本机运行，三个服务逐一发压。压测器、应用和容器共享宿主机资源。数据来自真实 HTTP 与独立 MySQL、Redis。全部商品、订单与库存均为模拟数据。每次请求读取完整响应，LoadLab 按状态码统计。实验关注按主键查询已存在与不存在的详情。没有验证批量写入、分页、下单或库存扣减的吞吐。

[初始化脚本](init.sh)先导入 1,213,254 条商品，再使用 INSERT SELECT 分别导入 1,000,000 条订单和 1,000,000 条库存。三张表使用同一隔离实例，三类详情查询只查各自的表。检查行数、主键范围和执行计划，通过后才开始发压。每份服务报告链接到对应的 seed.txt。

[构建脚本](build.py)复制工作区的 Spring Boot 源码和 POM 到临时目录，每轮把变化编译进三个服务，再按商品、订单、库存顺序逐一启动 JVM。商品统一使用自动映射和 10 个连接。订单和库存保留各自原有设置，连接池上限分别为 10 和 16。一次只比较同一服务的两个版本。没有调整池大小或行映射的实验阶段。

[实验代码](DetailReader.java.in)由 [inject.py](inject.py) 接入原详情 Controller，使用真实域对象和数据库查询，策略由编译时常量确定。原有的 DTO、JSON 和 URL 保持一致。D0 直接读库，之后按下表累计启用。每次用新 JVM 和新 Redis 键前缀。普通工程启动不使用这些临时 JAR。实验代码只适合不可变数据，不能作为可写系统直接发布。

|对照|唯一新增的机制|主要评估指标|
|---|---|---|
|D0 → D3|Redis Cache Aside，正值 120 秒，异常时短暂绕过|最高成功 QPS、对应并发、P95、固定并发 SQL|
|D3 → D4|同一无效 ID 写 30 秒空标记|每万次重复无效请求查库数、404 处理能力|
|D4 → D5|启动时从主键构建本地布隆过滤器|不同无效 ID 的过滤量、误判与查库率|
|D5 → D6|Redis NX 租约、拿锁后重查、令牌校验释放|冷键 128 次请求的 SQL、尾延迟与失败数|
|D6 → D7|正值改为 90–150 秒随机过期|单个自然秒到期键数、加速到期阶段的延迟|
|D7 → D8|每个实例最多同时执行 6 个详情回源|停 Redis 后的数据库压力、503 和恢复|
|D8 → D9|进程内 LRU 缓存 4,096 条，TTL 2 秒|热点吞吐、L1 命中率、Redis 停机可用性|
|single → standby|D9 应用主实例退出后允许代理切换备用实例|固定故障窗口的失败数、状态分布|

## 负载和读数

- 使用相邻目录 loadlab-api 的真实 Go 引擎。仅将两个监听端口调整到 18790、18791。设置 GOMAXPROCS=4。普通详情端口 18381，管理端口 19381。每个 JVM 堆 512–768 MiB，ActiveProcessorCount=6，人工延迟 0 ms。MySQL 8.4 分配 3 CPU、2304 MiB 内存、1 GiB Buffer Pool。Redis 7.4 限制 128 MiB，allkeys-lru。见 [Compose](compose.yml)。
- [run.py](run.py) 调用 LoadLab 的 start/status 接口。热点集用 {{id}} 循环访问 1–1,000。先 64 并发预热 4 秒，再按 1、8、16、32、64、128、256、512 各 3 秒，不限速，超时 3 秒。成功率至少 99.9% 的首轮里选成功 QPS 最高档，再跑两次各 4 秒。单轮最高值覆盖 8 档和两次复测，单列失败。中位轮取候选档三轮按成功 QPS 排序的中间一轮，延迟也取该轮。初筛和复测未通过的样本仍保留。
- 默认成功 QPS 是 200 次数除以实际用时。无效 ID 专项预期 404，故用 404 次数除以实际用时，另列其他错误。LoadLab UI 的 RPS 包含失败，红色也包括预期 404。P50/P95/P99 针对所有完成请求，含失败，按整数毫秒向下取整，0 代表小于 1 ms。无法据此估计仅成功请求的延迟。
- SQL 为该 GET 路由执行计数差，连接获取与执行均值由 Prometheus timer 差分计算。SQL 不含压测前批量导入与建过滤器。布隆构建耗时在启动阶段采集，不计入业务耗时。构建计时指标持有强引用，避免数值被 JVM 回收。过滤计数、连接和 SQL 计数独立记录。
- [专项场景](scenarios.py) 在每个版本的热点复测后执行。不同无效 ID 用 {{index}} 递增，组间起点相同，实际请求数会随吞吐变化。冷键选取先前从未访问的相同 5 个有效主键。过期专项先原样保存键的到期时间，再用受控时间缩放模拟到期。故障专项只停启本项目 Redis。恢复第一个样本开始前等 3 秒。
- 数据校验在每轮前后进行，抽查 1、42、1000 和 1000000 的响应体 SHA-256 与 D0 一致，另抽查无效 ID 的 404。校验和控制面 GET 允许重试，LoadLab 不在应用层重试业务请求。每阶段 passed.txt 保存 JAR、编译输入源文件摘要、发压引擎源码摘要及抽样响应摘要。
- 各组顺序执行，预热和宿主机负载并非完全一致。热点集小于本地缓存，顺序递增也不同于实际长尾流量。较小变化、首次运行或一次故障的结果不具有统计显著性。最大值是本机网格内的观测峰值，不能当作长期稳定 QPS 或线上 SLA。
- [主备实验](ha.py) 在独立的端口 18384、18385 启动两份 D9 JAR，堆下限改为 384 MiB。两组走[相同代理](switch.go)，在 18381 接收 GET，只改变切换开关。主实例退出测试另记于 failover 目录，不计入普通接口峰值。

## 复现

推荐在干净副本中执行。需要 Docker Compose、JDK 21+、Maven、Go 1.22+、Python 3.9+、Git，和同级目录的 loadlab-api 与 loadlab-web。也可设置 LOADLAB_SRC 与 LOADLAB_WEB 为两者的绝对路径。截图需要已安装前端依赖以及 Chrome，可通过 CHROME 指定可执行文件。以下命令在 ecommerce-lab 根目录执行。

先检查实验专用端口及上述应用端口是否空闲。实验使用 ec-detail-pairs 项目及回环地址 23326、26399。不要将 Compose 指向日常库。数据库初始化会校验已有记录，未通过时不会继续。下方归档操作仅移动副本内旧报告，避免误把已通过的旧版本当作本次样本。

```bash
set -e
mvn -pl catalog-service,order-service,inventory-service -am package
mkdir -p .local-history/replay
for s in catalog order inventory; do
  dir="$s-service/performance-test"
  if [ -d "$dir" ]; then mv "$dir" ".local-history/replay/$s-$(date +%s)"; fi
done
cd scripts/detail-pairs
bash init.sh
bash batch.sh D0 D3 D4 D5 D6 D7 D8 D9
python3 ha.py
docker compose stop
python3 diagnostics.py
python3 normalize.py
python3 report.py
python3 overview.py
python3 capture.py
python3 validate.py
python3 integrity.py
```

构建使用离线 Maven，首次运行先按上面命令拉取依赖。日志和实验 JAR 位于 .build。脚本跳过已存在 passed.txt 的阶段。若中断后重新构建 D9，主备实验会核对 D9 的 JAR 哈希，必须保留与记录一致的构建包或在新副本完整重跑。截图由实际 JSON 驱动 LoadLab React 页面离线回放，页面注明版本，未截取实时控制台。对比报告可从原始数据重新生成。每个服务的 performance-test 目录下，SUMMARY.md 为三节总结，DETAILS.md 汇总八组分析、回放截图和逐轮指标。
