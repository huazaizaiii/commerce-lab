# 三服务详情读取实验

[环境与复现](README.md) · [商品详情](../../catalog-service/performance-test/README.md) · [订单详情](../../order-service/performance-test/README.md) · [库存详情](../../inventory-service/performance-test/README.md)

在隔离库中批量导入 121 万商品、100 万订单和 100 万库存记录。通过 LoadLab 依次测试每个服务。每个单元格链接到一份独立对照，点开可查看同一策略开启前后的数据、请求状态和回放截图。

## 每项策略的专项收益

|机制|商品|订单|库存|
|---|---|---|---|
|Redis Cache Aside|[单轮最大成功 QPS 6,268.1 → 19,300.5（+207.917%）](../../catalog-service/performance-test/D0-vs-D3.md)|[单轮最大成功 QPS 7,110.8 → 19,030.9（+167.632%）](../../order-service/performance-test/D0-vs-D3.md)|[单轮最大成功 QPS 9,285.4 → 20,002.8（+115.423%）](../../inventory-service/performance-test/D0-vs-D3.md)|
|空值缓存|[32 并发每万请求 SQL 10,000.0 → 4.7（-99.953%）](../../catalog-service/performance-test/D3-vs-D4.md)|[32 并发每万请求 SQL 10,000.0 → 4.6（-99.954%）](../../order-service/performance-test/D3-vs-D4.md)|[32 并发每万请求 SQL 10,000.0 → 7.5（-99.925%）](../../inventory-service/performance-test/D3-vs-D4.md)|
|布隆过滤器|[32 并发每万请求 SQL 10,000.0 → 19.0（-99.810%）](../../catalog-service/performance-test/D4-vs-D5.md)|[32 并发每万请求 SQL 10,000.0 → 6.3（-99.937%）](../../order-service/performance-test/D4-vs-D5.md)|[32 并发每万请求 SQL 10,000.0 → 6.2（-99.938%）](../../inventory-service/performance-test/D4-vs-D5.md)|
|同键回源互斥|[5 次冷键突发累计 SQL 212 → 5（-97.642%）](../../catalog-service/performance-test/D5-vs-D6.md)|[5 次冷键突发累计 SQL 404 → 5（-98.762%）](../../order-service/performance-test/D5-vs-D6.md)|[5 次冷键突发累计 SQL 469 → 5（-98.934%）](../../inventory-service/performance-test/D5-vs-D6.md)|
|随机过期时间|[单个自然秒内最多到期键 892 → 27（-96.973%）](../../catalog-service/performance-test/D6-vs-D7.md)|[单个自然秒内最多到期键 782 → 27（-96.547%）](../../order-service/performance-test/D6-vs-D7.md)|[单个自然秒内最多到期键 782 → 26（-96.675%）](../../inventory-service/performance-test/D6-vs-D7.md)|
|回源并发保护|[Redis 离线 SQL 10,180 → 4,389（-56.886%），失败 0 → 6611](../../catalog-service/performance-test/D7-vs-D8.md)|[Redis 离线 SQL 11,040 → 4,230（-61.685%），失败 0 → 6750](../../order-service/performance-test/D7-vs-D8.md)|[Redis 离线 SQL 11,040 → 4,123（-62.654%），失败 0 → 6717](../../inventory-service/performance-test/D7-vs-D8.md)|
|进程内 L1 缓存|[单轮最大成功 QPS 21,682.2 → 50,288.8（+131.936%）](../../catalog-service/performance-test/D8-vs-D9.md)|[单轮最大成功 QPS 22,043.2 → 49,153.3（+122.986%）](../../order-service/performance-test/D8-vs-D9.md)|[单轮最大成功 QPS 21,776.0 → 52,976.8（+143.281%）](../../inventory-service/performance-test/D8-vs-D9.md)|
|备用切换|[退出主实例，9 秒内失败 6,000 → 50（-99.167%）](../../catalog-service/performance-test/failover.md)|[退出主实例，9 秒内失败 5,990 → 50（-99.165%）](../../order-service/performance-test/failover.md)|[退出主实例，9 秒内失败 5,990 → 50（-99.165%）](../../inventory-service/performance-test/failover.md)|

## 峰值与复测

延迟单位 ms。每版包含 8 档并发、两次复测。峰值和中位轮分别取各自样本的并发与延迟，失败数为峰值轮。只有在 1,000 个热点 ID 的闭环访问下才适用。

|服务|版本|峰值并发|最高成功QPS|P95|P99|失败|复测并发|中位QPS|P95|
|---|---|---|---|---|---|---|---|---|---|
|[商品](../../catalog-service/performance-test/README.md)|D0|64|6,268.1|20|30|0|64|5,698.8|22|
|[商品](../../catalog-service/performance-test/README.md)|D3|512|19,300.5|55|72|1|512|18,641.8|52|
|[商品](../../catalog-service/performance-test/README.md)|D9|32|50,288.8|1|2|0|32|43,698.8|1|
|[订单](../../order-service/performance-test/README.md)|D0|64|7,110.8|19|27|0|64|6,705.8|19|
|[订单](../../order-service/performance-test/README.md)|D3|256|19,030.9|27|36|0|256|18,699.6|29|
|[订单](../../order-service/performance-test/README.md)|D9|512|49,153.3|16|35|23|512|47,901.1|17|
|[库存](../../inventory-service/performance-test/README.md)|D0|512|9,285.4|144|257|0|512|8,258.3|173|
|[库存](../../inventory-service/performance-test/README.md)|D3|256|20,002.8|26|34|0|256|17,778.5|29|
|[库存](../../inventory-service/performance-test/README.md)|D9|256|52,976.8|8|14|0|256|51,535.9|8|

## 固定 64 并发

每档 3 秒。对照相同并发下的 200 QPS 和尾延迟，避免将最佳并发的变化当成同一负载的收益。

|服务|D0直连|D3Redis|D9多级|D0到D9|D0P95|D9P95|D0失败|D9失败|
|---|---|---|---|---|---|---|---|---|
|[商品](../../catalog-service/performance-test/README.md)|6,268.1|14,790.3|46,812.5|+646.838%|20|2|0|0|
|[订单](../../order-service/performance-test/README.md)|6,212.3|17,795.5|46,964.6|+655.995%|21|2|0|0|
|[库存](../../inventory-service/performance-test/README.md)|8,604.4|11,627.2|50,050.7|+481.686%|15|2|0|0|

## 项目经历怎么写

> 设计三服务百万行模拟数据的单机压测实验，用 LoadLab 对商品、订单和库存详情进行 1–512 并发阶梯测试，按策略拆分缓存穿透、热点回源和批量失效场景，结合 JDBC 指标及 Redis、应用实例故障注入，评估吞吐、尾延迟和可用性。

可搭配下列专项中的一项，附完整原始记录链接。

- 商品详情在 32 并发、无效 ID 不重复的 3 秒实验中，加入布隆过滤器后，每万次请求的 SQL 从 10,000.0 次降至 19.0 次。
- 订单详情在 32 并发、无效 ID 不重复的 3 秒实验中，加入布隆过滤器后，每万次请求的 SQL 从 10,000.0 次降至 6.3 次。
- 库存详情在 32 并发、无效 ID 不重复的 3 秒实验中，加入布隆过滤器后，每万次请求的 SQL 从 10,000.0 次降至 6.2 次。

## 如何选策略

- 重复访问集中且允许短时旧读时，先看 Redis 能节省多少查库。L1 在热点集能装入时降低网络往返，但每个实例都要处理更新与失效。
- 相同无效 ID 重复访问适合短期空值。无效 ID 不断变化时比较布隆过滤器误判率和更新成本。不能凭过期过滤器拒绝合法新记录。
- 同一冷键并发到达时检查回源次数、锁等待与失败。多个键同时到期时按秒检查过期分布。二者解决不同的负载形态。
- Redis 故障时，优先给关键写入保留数据库余量。按接口实测容量设置并发上限，衡量拒绝成本。应用实例退出时，用冗余实例承接后续请求。
- 当查询工作集远大于内存、写入或跨机网络成为瓶颈时，本实验无法判断最佳方案。下一步可针对读副本延迟、按业务键分片、消息队列削峰、跨可用区故障转移分别设计写入与恢复实验。这里没有给未实测的策略标注收益。
