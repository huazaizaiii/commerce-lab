# 三服务详情缓存与主备切换

[历史压测](../scripts/detail-pairs/RESULTS.md)使用只读实验构建。当前实现增加了写入失效、共享布隆位图和主动健康检查，历史 QPS 不代表当前版本性能。

## 运行方式

默认 `compose.yaml` 保留无缓存和 20 ms 模拟延迟。下列命令假设已按根 README 初始化三个 MySQL 库和 .env。优化配置关闭模拟延迟，使用实验网络上的 Redis DB 2，需与其他环境隔离。做两组性能对照时请同时关闭基线的延迟。

```sh
docker compose -f compose.lab.yaml up -d redis
docker compose -f compose.yaml -f compose.detail.yaml up -d --build
```

需要主备时使用以下组合。Web 已支持通过环境变量选择网络，切换后仍使用原有 API 路径。取消该环境变量并重新创建 Web 即可恢复直连。

```sh
docker compose -f compose.yaml -f compose.detail.yaml -f compose.ha.yaml up -d --build
cd ../ecommerce-web
COMMERCE_API_NETWORK=commerce-lab_entry docker compose up -d --force-recreate
```

| 详情接口 | 直连主实例 | HAProxy 入口 | 每个实例最大同时回源数 |
|---|---:|---:|---:|
| GET /products/{id} | 8081 | 18091 | 12 |
| GET /orders/{id} | 8082 | 18092 | 8 |
| GET /inventory/{productId} | 8083 | 18093 | 12 |

只有通过网关的请求才有主备切换。网关每秒检查管理端口的 `/actuator/health/readiness`，检查应用就绪状态和数据库。连续两次失败摘除、连续两次成功恢复。Redis 故障可回源，暂不影响就绪状态。切换窗口内在途请求可能失败，网关不自动重放写请求。单机双实例只覆盖部分进程故障。

## 从报告到实现

[代码导读](detail-architecture.md)介绍查询、写入和基础设施的边界。仅详情 GET 经过多级缓存。分页、总数、写后回读、幂等判断和库存扣减仍访问数据库。启用 detail 前要让 Flyway 执行 V3 迁移。即使关闭缓存，Flyway 也会创建空的 detail_outbox 表，基线不会写入该表。

| 对照 | 当前实现 | 验证信号 |
|---|---|---|
| D0 → D3 | Cache Aside，Redis 连接和命令超时配置均为 200 ms | redis、database |
| D3 → D4 | 查库确认不存在后缓存 30 秒，不在本地缓存空值 | negative |
| D4 → D5 | 共用 2²⁴ 位、7 次哈希的 Redis 位图。按主键每批读 5000 个 ID，合并构建期间新增 ID，每小时过期。未就绪时允许查库 | bloom、bloom_build_error |
| D5 → D6 | 每键 NX 租约 5 秒，抢到后重新查缓存。Lua 核对令牌后回填和释放。同一进程合并加载，跨进程随机退避，默认等待预算 125 ms，单次网络耗时可能使总延迟超过预算 | database、lock_timeout |
| D6 → D7 | 每个正缓存随机过期 90 到 150 秒 | Redis TTL |
| D7 → D8 | Redis 调用按最近 20 次统计，最少 5 次、失败率达 50% 后熔断 2 秒，半开时允许 2 次探测。Resilience4j Bulkhead 在每实例隔离详情查库，默认等待 50 ms，过载返回 503 和 Retry-After 1 秒 | redis_error、rejected |
| D8 → D9 | Caffeine 本地缓存与同键请求合并，最多 4096 项，过期 2 秒 | local |
| 单实例 → 主备 | [HAProxy](../deploy/detail-haproxy.cfg) 主动探活，备实例共享数据库和 Redis | 网关连续请求失败数、恢复时间 |

在各服务管理端口 9081、9082、9083 的 `/actuator/prometheus` 查看 `lab_detail_events_total` 的 event 标签。DB 计数为详情加载尝试，不含位图后台扫描。冷键竞争失败与回源满载分开计数。可用 `LAB_DETAIL_MAX_READS`、`LAB_DETAIL_WAIT_MS`、`LAB_DETAIL_LOCAL_CAPACITY`、`LAB_DETAIL_LOCAL_TTL_MS` 调整，设 `LAB_DETAIL_BLOOM_ENABLED=false` 可单独观察空值缓存。主备要同步配置。回源阈值是初始值，需结合连接池余量、写入延迟和成功率复测。

## 一致性限制

- 写入和失效事件在同一数据库事务提交。提交后同步尝试撤销回填租约、删除 Redis 详情并补充新 ID 的布隆位。失败时保留 Outbox 行，后台每轮最多重放 100 条。启动恢复和本机投递失败时暂时绕过缓存，读请求仍受回源并发上限保护。
- 每个实例独立消费 Redis 的有界失效记录，约每 250 ms 拉取一次，按 ID 淘汰本地条目。若游标倒退或错过超过 4096 条记录，清空本地缓存。跨实例只能保证最终一致。Redis 故障期间其他实例在本地 TTL 内可能读到旧值。
- 直接导入 SQL 或无缓存模式写入不会产生失效事件。切回优化配置时使用空的专用 Redis 逻辑库。主备使用相同位图参数。旧版缓存实例与新版不要混合运行。Lua 操作涉及多键，当前按单 Redis 主节点部署。

## 验证与后续实验

```sh
mvn -pl catalog-service,order-service,inventory-service -am package
python3 scripts/verify_paging.py
python3 scripts/verify_detail.py
python3 scripts/verify_detail_gateway.py
python3 scripts/verify_detail_recovery.py
```

前三个脚本依次验证分页与总数、三服务详情与 Redis 故障恢复、HAProxy 主备路由。网关演练使用两个模拟后端。最后一个脚本运行两个商品 JVM、临时 MySQL 8.4 和 Redis，验证跨实例缓存失效，并在故障后显式放回旧值，验证 JVM 重启后重放 Outbox。所有测试都使用隔离数据。历史压测数据不适用于本版本。

| 后续优先项 | 故障演练 | 记录指标 |
|---|---|---|
| Outbox 积压与批量消费 | 长时间暂停 Redis 后恢复 | 旧值持续时间、事件积压、漏失效数 |
| MySQL 跨主机副本、自动切换和备份恢复 | 主库断开、从备份恢复到指定时间 | 恢复耗时 RTO、丢失数据窗口 RPO、重复订单、超卖数 |
| Redis 主从与 Sentinel、冗余网关和跨主机副本 | Redis 主节点、网关或整机下线 | 成功 QPS、P99、数据库峰值连接、切换失败数 |
| 总超时预算、有限重试、入口限流和读写隔离 | 注入慢 SQL 和突发流量，混合下单与读取 | 写入成功率、排队时间、503 比例、恢复时间 |
