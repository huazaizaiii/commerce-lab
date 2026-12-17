# 跟一次 GET /products/100 读懂商品详情

[项目架构](detail-architecture.md) · [缓存模块逐文件指南](../detail-cache/README.md) · [运行与验证](detail-ha.md)

假设商品 100 已存在。想知道一次请求有没有查库，先看 [CatalogQueries.detail](../catalog-service/src/main/java/lab/ecommerce/catalog/service/CatalogQueries.java#L20) 的这一行。

```java
return cache.get(id, repository::find);
```

`repository::find` 把查询方法传给缓存组件。传递方法引用时还没有执行 SQL。只有后面调用 `loader.apply(id)`，才会执行 `repository.find(100)`。本页讨论的是这次请求产生的详情 SQL，后台位图扫描和 Outbox 轮询会独立访问数据库。

## 1. 先确认入口和运行模式

| URL | 路径 | 适合观察 |
|---|---|---|
| `GET /products/100` | `CatalogQueries.detail → DetailReads.get` | 正式详情接口，启用优化后走完整 L1、L2 路径 |
| `GET /lab/products/baseline/100` | `CatalogQueries.find → repository.find` | 直查 MySQL，绕过详情回源保护 |
| `GET /lab/products/cached/100` | `CatalogQueries.findCached → DetailReads.lookup` | 跳过本地 L1，单独观察 Redis 与回源 |

后两个是 [CatalogLabApi](../catalog-service/src/main/java/lab/ecommerce/catalog/api/CatalogLabApi.java) 的对照接口。成功响应含 `X-Lab-Source`，正式详情接口没有这个头。Web 通过 Nginx 将 `/api/catalog/products/100` 转发为 `/products/100`。直连端口为 8081，启用 HAProxy 后可访问 18091。

[CatalogApplication](../catalog-service/src/main/java/lab/ecommerce/catalog/CatalogApplication.java#L20) 注册 `DetailTable<Product>(Product.class, "products", "id")`。[DetailConfiguration](../detail-cache/src/main/java/lab/ecommerce/detail/DetailConfiguration.java#L25) 在启动时读取配置并选择实现。

- 默认 [compose.yaml](../compose.yaml) 使用 mysql，走 DirectDetails。默认请求额外等待 20 ms。
- 叠加 [compose.detail.yaml](../compose.detail.yaml) 使用 mysql,detail，走 CachedDetails，关闭模拟延迟。比较吞吐时应让两组延迟一致。
- 请求先经过 [ApiDelay](../api-baseline/src/main/java/lab/ecommerce/baseline/ApiDelay.java) 计时。[CatalogApi.get](../catalog-service/src/main/java/lab/ecommerce/catalog/api/CatalogApi.java#L22) 对有值结果调用 [ProductResponse.from](../catalog-service/src/main/java/lab/ecommerce/catalog/api/ProductResponse.java)，空结果转 HTTP 404。

## 2. 第一次查询、第二次查询与本地过期

以下时序假设恢复已结束、布隆过滤器已就绪、商品存在、Redis 还没有这个商品的详情键，且没有并发修改。三个请求发往同一 JVM。

```mermaid
sequenceDiagram
    participant U as 客户端
    participant A as CatalogApi 与 CatalogQueries
    participant L as LocalDetails
    participant R as RedisDetails 与 Redis
    participant D as OriginReader 与 MySQL
    U->>A: 第一次 GET /products/100
    A->>L: get(100, repository::find)
    L->>L: 放入未完成的 Future
    L->>R: lookup(100)
    R->>R: GET 未命中，布隆放行
    R->>R: SET NX 获取租约，再次 GET
    R->>D: 获得回源许可后执行 find(100)
    D-->>R: Product
    R->>R: Lua 校验令牌、写入 JSON、释放租约
    R-->>L: Product
    L->>L: 完成 Future，唤醒等待者
    L-->>A: Optional.of(product)
    A-->>U: 200 JSON
    U->>A: 第二次 GET，同一 JVM 的 L1 仍有效
    A->>L: 读取已完成的 Future
    L-->>A: Product
    A-->>U: 200，无 Redis 或详情 SQL
    U->>A: 约 3 秒后再次 GET
    A->>L: L1 过期，创建新任务
    L->>R: GET 命中，反序列化 JSON
    R-->>L: Product
    L-->>A: Product
    A-->>U: 200，无详情 SQL
```

### 在 IDE 里跟踪一次冷查询

| 断点 | 看哪个变量或条件 | 执行结果 |
|---|---|---|
| [CachedDetails.get](../detail-cache/src/main/java/lab/ecommerce/detail/CachedDetails.java#L9) | `relay.recovering()` | 启动恢复和本实例失效投递失败时，绕过两级缓存，直接经 OriginReader 查询 |
| [LocalDetails.read](../detail-cache/src/main/java/lab/ecommerce/detail/LocalDetails.java#L27) | `hit`、`active` | 先查本地，然后通过 putIfAbsent 选出一个加载者，其他请求等待同一个 Future |
| [RedisDetails.lookup](../detail-cache/src/main/java/lab/ecommerce/detail/RedisDetails.java#L15) | `key`、`hit` | GET 命中商品或空值直接返回。只有未命中才进入布隆检查 |
| [BloomIndex.reject](../detail-cache/src/main/java/lab/ecommerce/detail/BloomIndex.java#L35) | `offsets(100)` | 任一位置为 0 时拒绝。位图缺失时放行，避免初始化期间错误拒绝全部请求 |
| [RedisLease.acquire](../detail-cache/src/main/java/lab/ecommerce/detail/RedisLease.java#L18) | `token` | 获取 5 秒租约。竞争者随机退避并重新 GET，默认等待预算 125 ms |
| [RedisDetails.fill](../detail-cache/src/main/java/lab/ecommerce/detail/RedisDetails.java#L47) | `second` | 再查一次，以防等待期间另一个实例已完成回填 |
| [OriginReader.load](../detail-cache/src/main/java/lab/ecommerce/detail/OriginReader.java#L22) | `loader.apply(id)` | 每个商品实例最多 12 个并发详情回源，获取许可最多等 50 ms。这个值不限制单条 SQL 的执行时间 |
| [JdbcCatalogRepository.find](../catalog-service/src/main/java/lab/ecommerce/catalog/infrastructure/JdbcCatalogRepository.java#L61) | `id`、行映射 | 按主键查询，显式映射为 Product 或 Optional.empty() |
| [CacheCodec.encode](../detail-cache/src/main/java/lab/ecommerce/detail/CacheCodec.java#L31) | `payload` | 正常值序列化为 JSON，TTL 90～150 秒。数据库确认缺失写入 !，TTL 30 秒 |
| [RedisLease.finish](../detail-cache/src/main/java/lab/ecommerce/detail/RedisLease.java#L24) | 返回值 | Lua 验证所有权后才允许回填及解锁。令牌失效会撤掉本地条目，避免旧查询结果驻留 |

注意调试器暂停可能超过 5 秒，导致租约失效。观察锁时优先用条件日志或非暂停断点。

## 3. 走不同分支时如何定位

| 现象 | 实际路径 | 主要指标 event |
|---|---|---|
| 同一商品突发请求 | 单 JVM 先共享 Future，多个 JVM 再通过 Redis 租约协调。等待者同步阻塞，Future 不会额外创建数据库查询线程 | coalesced、database |
| 大量未知商品立即 404 | 位图判断不在集合中，没有写负缓存，也没有查库 | bloom |
| 删除过的商品返回 404 | 位图可能仍放行，第一次查库确认不存在后写 !，再次访问 Redis 可命中 !。L1 不保留空值 | database、negative |
| Redis 连接异常 | RedisGuard 捕获数据访问异常，CachedDetails 走受保护回源。已有 L1 命中通常不需要 Redis | redis_error、redis_bypass |
| 查库成功但 Redis 回填失败 | 删除本地任务，直接返回本次查询结果，不重复查库 | database、redis_error |
| 返回 503 和 Retry-After 1 | 本地合并等待超时、跨实例竞争超时或无法获得数据库许可 | coalesced_timeout、lock_timeout、rejected |

以上等待预算分别作用于各阶段，不能相加得到整个 HTTP 请求的最大时延。SQL 异常也不能当作商品不存在写入负缓存。

## 4. 商品改价后，旧请求还能写回旧价吗

假设 A 已读到旧价 100 元，B 正在改成 80 元。

```mermaid
sequenceDiagram
    participant A as 查询 A
    participant B as 修改 B
    participant M as MySQL
    participant R as Redis
    participant C as 其他 JVM
    A->>R: 获取令牌 A
    A->>M: 读取旧价 100
    B->>M: 同一事务更新为 80 并新增 Outbox 事件
    M-->>B: 提交成功
    B->>R: 删除详情和租约，记录变更 ID
    R-->>B: 投递成功
    B->>M: 确认事件
    A->>R: 用令牌 A 回填旧价
    R-->>A: 租约已撤销，拒绝回填
    C->>R: 按游标拉取变更
    C->>C: 淘汰商品 100
```

[CatalogCommands.update](../catalog-service/src/main/java/lab/ecommerce/catalog/service/CatalogCommands.java) 将更新函数交给 TransactionalWrites。此图假设提交后失效成功且先于 A 回填。A 仍可能把 100 元返回给已开始的请求。若 Redis 失效投递失败，事件留在 MySQL，OutboxRelay 后台重试。其他实例在收到通知前可能短暂返回旧值。这里提供最终一致性，结算应单独核价。

## 5. 动手验证

先按[启动步骤](detail-ha.md)启用优化模式。以下命令只读。先确认 100 存在，不存在时替换为商品列表中实际 ID。独立执行两组实验，因为正式详情和实验接口共用 Redis 详情键。

```sh
base=http://127.0.0.1:8081
id=100
curl -sS "$base/products?limit=1"

# 正式接口连续读两次，超过本地 TTL 后再读一次
curl -sS -i "$base/products/$id"
curl -sS -i "$base/products/$id"
sleep 3
curl -sS -i "$base/products/$id"

# 实验接口从响应头观察 DATABASE 或 REDIS
curl -sS -i "$base/lab/products/baseline/$id"
curl -sS -i "$base/lab/products/cached/$id"
```

若作为本地 JVM 启动且管理端口可访问，分别在请求前后运行以下命令，比较计数增量。默认 Compose 未向宿主机发布 9081，可改用同一网络中的 Prometheus。

```sh
curl -fsS http://127.0.0.1:9081/actuator/prometheus | grep '^lab_detail_events_total'
```

假设起始两层缓存都为空、无其他流量且第一次加载在 2 秒内完成，上面前三次正常请求预期分别增加 database、local、redis 各 1 次。若第一次已命中 Redis，database 就不会增加。需要可重复的冷键测试时，使用 [verify_detail.py](../scripts/verify_detail.py) 的隔离数据，避免清空共享 Redis。
