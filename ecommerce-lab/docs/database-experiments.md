# Redis 与 MySQL 对照实验

商品详情默认直连数据库。启用 `mysql,detail` 后，普通详情也会使用多级缓存，固定直连对照使用 `/lab/products/baseline/{id}`。见[商品详情压测](../catalog-service/performance-test/README.md)。

每组用相同的输入和业务结果比较一个机制。先写出预期，再在 Swagger 连续调用，最后用脚本核对实际数据。用独立实验数据，避免库存、订单或旧缓存影响结论。

## 实验 1 · Redis Cache Aside

**解决的问题**是热点商品的重复读取持续占用数据库连接。适用于允许短暂缓存的详情数据。

| 对照 | Swagger 接口 | 行为 |
|---|---|---|
| 直接查库 | `GET /lab/products/baseline/{id}` | 每次查数据库。 |
| Cache Aside | `GET /lab/products/cached/{id}` | Redis 命中就返回；未命中查同一张表并回填。TTL 为 90–150 秒。 |

用 `POST /products` 创建一个新商品，记录返回的 ID。用同一 ID 各调用两组接口 10 次。两组返回相同的商品 JSON。响应头 `X-Lab-Source` 表示这次结果最终来自 `DATABASE` 还是 `REDIS`。在缓存有效、Redis 正常、全新的商品且顺序请求时，预期分别是 **10 次查库**和 **1 次查库、9 次命中 Redis**。

继续做过期和故障实验。等待 TTL 到期后访问缓存接口，应再次回源并填充。停 Redis 时，缓存接口仍通过数据库返回数据，响应头回到 `DATABASE`。这个实验衡量数据库读取次数，吞吐与 P99 需要另做压测。

## 实验 2 · MySQL 唯一约束和事务

**解决的问题**是客户端超时后重试创建订单，导致同一次业务请求插入多条记录。

| 对照 | Swagger 接口 | 行为 |
|---|---|---|
| 每次创建 | `POST /lab/orders/baseline` | 接收幂等键作为对照输入，每次调用仍提交一个新订单。 |
| 按键创建一次 | `POST /lab/orders/idempotent` | 在同一个事务插入订单及 `order_requests` 记录。复合主键 `(user_id, request_id)` 裁决竞争。 |

对两个接口使用同样的 JSON 请求格式 `{"userId":1001,"productId":1,"quantity":2}` 和 `Idempotency-Key: 741028f5-8250-413d-8d58-527d1e14cf78`。建议按组使用不同的测试用户，方便用 `GET /orders?userId=...` 统计。两组各重复 10 次，预期分别得到 **10 条订单**和 **1 条订单**。优化组首次返回 201，重复请求返回 200 和已有订单 ID；复用已提交的键并更改数量时返回 409。

优化组先插入订单，再写请求记录。遇到唯一键冲突时，整个事务回滚临时插入的订单，然后在事务外读取已提交订单。MySQL 自增值在回滚后可以留下间隔，因此用订单列表和实际行数判断幂等。

## 启动与复现

从项目根目录启动 Redis 商品实验与 MySQL 订单实验：

```sh
LAB_CATALOG_CACHE_ENABLED=true docker compose -f compose.lab.yaml up -d --build catalog-service redis order-service
python3 scripts/compare_learning_apis.py
```

商品和订单 Swagger 分别在 [8081](http://127.0.0.1:8081/swagger-ui.html) 和 [8082](http://127.0.0.1:8082/swagger-ui.html)。如果同名端口已被日常环境使用，先停止对应容器。脚本默认使用新商品和新用户，每组 10 次。Redis 组顺序读取以体现冷缓存首次回源，订单组并发发出重试以验证数据库约束。任一对照的数量偏离预期时脚本会失败。

本机可先用 `mvn package` 打包，直接启动 `order-service/target/order-service.jar` 后执行 `python3 scripts/compare_learning_apis.py --experiment mysql`。默认连接 ec_order。若要对照 H2，启动 JAR 时指定 `--spring.profiles.active=h2`。商品本机启动时需要可用 Redis，并传入 `--lab.catalog.cache-enabled=true`。

## 其余核心知识如何做对照

| 核心知识 | 解决的问题 | A 组 / B 组与观察指标 |
|---|---|---|
| Redis 缓存穿透 | 大量相同的不存在 ID 打到数据库 | 每次查空 / 短 TTL 空值缓存，观察重复无效请求的回源次数和新建后的可见性。 |
| Redis 击穿和雪崩 | 热 Key 失效或大量 Key 同时过期造成回源尖峰 | 直接回源、固定 TTL / 请求合并、TTL 加抖动，观察过期窗口内的数据库峰值和 P99。当前详情缓存已经有 TTL 抖动，固定 TTL 对照和合并待做。 |
| Redis 数据结构与 Pipeline | 高频更新或大量小请求带来扫描和网络往返 | 全量统计商品热度 / ZSet 排行；逐条提交批次 / Pipeline，观察延迟、请求数与带宽。 |
| Redis Lua 与分布式限流 | 多实例并发计数可能超配额 | 分开的读写计数 / Lua 一次校验并扣额度，观察实际放行数和超额量。 |
| Redis 持久化、复制与故障切换 | Redis 重启或节点故障导致数据丢失、服务中断 | 两种持久化配置、单实例 / 主从切换，通过相同读写探针观察恢复时间和丢失条数。 |
| MySQL B+ 树、联合和覆盖索引 | 订单大表扫描过多、回表或排序 | 同一订单查询缺少合适索引 / 使用 `(user_id, id)`，比较 EXPLAIN、扫描行数和 P99。 |
| MySQL 分页与 SQL 优化 | 深分页跳过大量历史订单 | 同一定位点的 OFFSET / 游标翻页，比对结果、扫描量与延迟。 |
| MySQL 锁与条件更新 | 先读库存再写回导致丢失更新 | 读旧值再写 / 原子条件 UPDATE，比对售出数量、最终库存和锁等待。现有库存已实现 B 组。 |
| MySQL 事务、隔离级别和 MVCC | 中途失败造成部分提交，或连续查询看到不同版本 | 两条独立写入 / 同一事务注入失败；同一订单查询在 READ COMMITTED 与 REPEATABLE READ 下复读，记录可见结果，比较锁等待。 |
| MySQL 死锁与重试 | 多 SKU 操作以不同顺序加锁导致事务回滚 | 反序扣减 / 固定加锁顺序及有限重试，统计死锁次数与业务最终结果。 |
| MySQL 日志、主从和恢复 | 从库延迟、误操作、宕机导致读取旧数据或丢失 | 写后读从库 / 写后短时读主库，记录旧读率；在测试库演练 binlog 时间点恢复，核对订单行数和恢复时间。 |

这里只把已实现的两组暴露为成对接口，其余行是实验设计。完整项目接口和架构见[接口与知识体系](learning-map.md)。
