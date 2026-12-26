# 三服务架构与代码导读

商品、订单、库存按业务领域划分，各自部署，在当前 Compose 中各自拥有逻辑库，底层共享一个 MySQL 实例。服务内部采用端口与适配器架构，读写使用不同的入口和用例，共享同一业务库。订单、库存已有的幂等事务边界继续保留。缓存功能通过 detail 配置启用，[运行与验证](detail-ha.md)包含启动命令。

## 仓库与模块边界

[返回首页](../../README.md) · [系统架构图](diagrams/architecture.svg) · [详情读取流程](diagrams/flow.svg) · [写入与重放流程](diagrams/write-flow.svg)

根目录按可单独构建的工程组织。只有 `ecommerce-lab/` 属于 [Maven 聚合工程](../pom.xml)，管理台、压测工具和监控面板拥有各自的构建入口。Java 模块采用 [Maven 标准目录](https://maven.apache.org/guides/introduction/introduction-to-the-standard-directory-layout.html)，实现、资源和模块测试分别放在 `src/main/java`、`src/main/resources` 和 `src/test/java`。

| 模块 | 依赖和运行边界 |
|---|---|
| [商品](../catalog-service)、[订单](../order-service)、[库存](../inventory-service) | 独立的 Spring Boot 应用，各自拥有 API、用例、领域对象、仓储端口与 JDBC 实现。三个业务模块不相互声明 Maven 依赖 |
| [detail-cache](../detail-cache/README.md)、[api-baseline](../api-baseline) | 两个共享库随应用打包，不单独部署。每个 JVM 拥有独立的一级缓存和并发许可 |
| [monolith-baseline](../monolith-baseline) | 单体对照应用，有独立的实验用途，不在三服务请求路径中 |

**验证边界。** 当前 Maven 测试集中在共享缓存模块和单体基线。三个服务的分页、详情和恢复场景主要通过 [脚本](../scripts) 验证。建议优先在各业务模块的 `src/test/java` 增加端口替身测试，分别覆盖商品重复 SKU、订单重复请求和库存并发扣减。仅执行 Maven 测试无法证明跨进程故障恢复有效。

**历史实验。** 仓库保留早期 `performance_test/` 和各服务的 `performance-test/`。历史报告相互引用原始样本、截图与校验值，移动前应先检查引用。[实验索引](../scripts/detail-pairs/RESULTS.md) 是三服务对照入口。不要将历史只读实验的吞吐量标作当前可写版本的容量。

## 部署视图

![Commerce Lab 部署架构](architecture.svg)

[单独打开架构图](architecture.svg) · [商品详情执行流程](product-detail-flow.md) · [detail-cache 逐文件使用手册](../detail-cache/README.md)

| 层次 | 实际入口 | 设计边界 |
|---|---|---|
| Web 与压测 | Web 的 Nginx 把 /api/catalog、/api/orders、/api/inventory 路径前缀去掉后转发。LoadLab 可直接请求服务端口 | 商品详情是 /api/catalog/products/100，转发后是 /products/100 |
| 路由 | [基础 Compose](../compose.yaml) 默认直连 8081、8082、8083。启用 [HA 覆盖](../compose.ha.yaml) 后，网关宿主机端口依次为 18091、18092、18093 | Web 需要接入 commerce-lab_entry 才会经网关。直连主实例不会自动切换 |
| 业务 | [商品](../catalog-service/src/main/java/lab/ecommerce/catalog)、[订单](../order-service/src/main/java/lab/ecommerce/order)、[库存](../inventory-service/src/main/java/lab/ecommerce/inventory) 是独立 Spring Boot 应用 | 单次商品 GET 不会同步访问订单和库存服务。读写分层共享同一业务库 |
| 公共代码 | [api-baseline](../api-baseline) 与 [detail-cache](../detail-cache/README.md) 作为依赖打包到各实例 | 每个 JVM 各有 Caffeine、熔断器、并发许可和失效游标。新增实例会增加总回源并发 |
| 数据与故障域 | 现有 Compose 中三个逻辑库使用相同 MySQL 主机 inventory-mysql。detail 配置使用共享 Redis DB 2 | 实例主备可处理部分进程故障，MySQL、Redis、网关及宿主机仍有单点风险 |
| 监控与实验 | 每个服务的管理端口提供 /actuator/health/readiness 和 /actuator/prometheus。monolith-baseline 是独立实验对照 | 管理端口默认只在容器网络内开放。单体不在三服务的请求链中 |

## 从业务层看依赖方向

```mermaid
flowchart TD
    A["HTTP 读入口 · CatalogApi"] --> B["CatalogQueries"]
    C["HTTP 写入口 · CatalogWriteApi"] --> D["CatalogCommands"]
    B --> E["DetailReads&lt;Product&gt;"]
    D --> F["DetailWrites"]
    B --> G["CatalogRepository"]
    D --> G
    H["JdbcCatalogRepository"] -.实现.-> G
    I["CachedDetails / DirectDetails"] -.实现.-> E
    J["TransactionalWrites / DirectWrites"] -.实现.-> F
    K["CatalogApplication 与 DetailConfiguration"] -.装配.-> I
    K -.装配.-> J
    B --> L["Product · 领域对象"]
    D --> L
```

图中的实线表示代码依赖，虚线表示实现或装配关系。运行时由查询用例将仓储方法作为回调传给 DetailReads。这样即使切换基线和优化实现，也不需要改 Controller 或复制商品 SQL。

## 原有问题与改动

| 原有结构 | 现在的职责 |
|---|---|
| api-baseline 同时承载计时和缓存 | 保留 HTTP、JDBC 阶段指标与实验延迟，新增 detail-cache 独立 Maven 模块 |
| 一个应用服务同时负责读、写、幂等扣减 | Queries 只查，Commands 管理写入，InventoryDeductions 处理扣减和请求幂等 |
| 同一个控制器管理所有路由与错误 | Api 处理 GET，WriteApi 处理修改，库存错误集中映射，读写共用响应对象 |
| DetailCache 混合存储、锁、限流、失效与后台线程 | 业务层依赖 DetailReads、DetailWrites 两个端口，DetailConfiguration 负责装配，内部实现限制为包内可见 |
| 缓存删除失败保存在内存，跨实例全量清空 | 数据库 Outbox 可重放，Redis 记录最近 4096 个变更，各实例按业务 ID 失效 |

## 以库存为例

```mermaid
flowchart LR
    GET[InventoryApi] --> Q[InventoryQueries]
    PUT[InventoryWriteApi] --> W[InventoryCommands]
    PUT --> D[InventoryDeductions]
    Q --> R[DetailReads]
    W --> C[DetailWrites]
    D --> C
    Q --> P[InventoryRepository]
    W --> P
    D --> P
    P --> J[JdbcInventoryRepository]
    J --> DB[(MySQL)]
    R --> L[Caffeine]
    L --> S[(Redis)]
    C --> O[ChangeOutbox]
    O --> DB
    O -.重放.-> F[OutboxRelay]
    F --> S
```

- [InventoryQueries](../inventory-service/src/main/java/lab/ecommerce/inventory/service/InventoryQueries.java) 只将详情读取委托给缓存，分页和总数走仓储。
- [InventoryCommands](../inventory-service/src/main/java/lab/ecommerce/inventory/service/InventoryCommands.java) 负责初始化、修改和删除。更新使用期望库存及可选版本号，回读查库。
- [InventoryDeductions](../inventory-service/src/main/java/lab/ecommerce/inventory/service/InventoryDeductions.java) 先检查扣减并发额度。携带幂等键时，扣减记录、条件更新和失效事件在同一个事务中。缓存结果不参与是否允许扣减的判断。
- [InventoryRepository](../inventory-service/src/main/java/lab/ecommerce/inventory/service/port/InventoryRepository.java) 定义持久化接口。[JdbcInventoryRepository](../inventory-service/src/main/java/lab/ecommerce/inventory/infrastructure/JdbcInventoryRepository.java) 管理本领域的 SQL。领域对象不依赖 Redis、JDBC 或 Spring。

## 共享模块

以下实现位于 [detail-cache](../detail-cache/src/main/java/lab/ecommerce/detail)。每个业务服务只提供详情类型、表名和主键列。配置入口为 [DetailConfiguration](../detail-cache/src/main/java/lab/ecommerce/detail/DetailConfiguration.java)。

| 职责 | 代码 | 实现原因 |
|---|---|---|
| 详情读取与故障回源 | CachedDetails、DirectDetails | 基线直接执行仓储函数，优化模式才启用缓存 |
| 本地缓存与同键加载合并 | LocalDetails | Caffeine 保存有界的在途 Future。读到相同 ID 的请求等待同一份结果。失效时移除 Future，旧查询完成不会重新插入。空值和失败不驻留 |
| 二级缓存 | RedisDetails、CacheCodec | 先 GET，未命中再计算布隆哈希。空值写入专用标记，正常 JSON 采用随机 TTL。损坏的 JSON 按未命中处理 |
| 跨实例冷键互斥 | RedisLease | SET NX 加租约。Lua 原子完成令牌检查、可选回填、释放。锁过期可能产生额外读库，不能用于资金或库存互斥 |
| 穿透防护 | BloomIndex、BloomBuilder | 默认 2 MiB、7 个哈希位置。每批按主键扫描 5000 行，构建期间新增 ID 通过临时位图合并。位图不存在时放行 |
| 数据库隔离 | OriginReader | Resilience4j Bulkhead 限制每实例回源并发。只有获取许可的请求执行 SQL |
| Redis 熔断 | RedisGuard | Resilience4j CircuitBreaker 只包裹 Redis 请求，数据库异常和编解码失败不会被统计为 Redis 故障 |
| 持久化失效 | TransactionalWrites、ChangeOutbox、OutboxRelay | 数据库事务内记录事件，提交后尝试投递，成功后才删除事件。已有外层事务时使用 afterCommit，后台再次幂等投递并确认 |
| 精确失效 | RedisInvalidations | Lua 删除值与租约、为新增 ID 补位、记录变更。每个进程有独立游标，忽略自身通知，断档时清空 L1 |
| 生命周期 | DetailMaintenance | Outbox、按键失效和位图重建分别调度，避免大表扫描阻塞失效任务 |

## 一致性与运维

对照[读流程](diagrams/flow.svg)和[写流程](diagrams/write-flow.svg)时，注意两个不同的完成时刻。业务事务提交后，新数据已经写入 MySQL。每个 JVM 还要消费失效消息才能清理自己的缓存。恢复状态只作用于本实例，不能据此推断所有实例已经读到新值。

[Flyway V3](../detail-cache/src/main/resources/db/detail/V3__detail_outbox.sql) 在三个业务库各创建 detail_outbox 和一个时间索引。使用已有数据库时应由 Flyway 正常执行迁移，避免跳过 V3。新增的 Outbox 带来数据库写入、成功确认和后台轮询开销。多实例可能重复处理同一事件，删除缓存和补位允许重复执行。定期观察积压与最早事件时间。

```sql
SELECT COUNT(*) AS pending, MIN(recorded_at) AS oldest
FROM detail_outbox;
```

关注 lab_detail_events_total 中的 local、coalesced、coalesced_timeout、database、rejected、redis_error、redis_bypass、outbox_retry 和 outbox_replayed。后台轮询不计入详情回源次数。

本方案仍是最终一致。数据库提交与其他实例收到失效通知之间有时间窗口。直接 SQL 导入会绕过 Outbox。布隆参数调整或批量导入需要协调各实例切换到新的缓存空间并重建位图。Redis 仍为单主节点，跨槽脚本需要重新设计才能部署到 Redis Cluster。HAProxy 主备只覆盖应用实例故障。

## 参数与实验

[DetailSettings](../detail-cache/src/main/java/lab/ecommerce/detail/DetailSettings.java) 使用 lab.detail 前缀。ttl-seconds、jitter-seconds、negative-ttl-seconds 控制缓存期限，lease-ms 控制回填锁时长，lock-wait-ms 控制同键等待预算，max-reads 和 wait-ms 控制数据库并发及等待。bloom-bits-exponent 和 bloom-hashes 控制位图容量与哈希次数。

[回归脚本](../scripts/verify_detail.py) 使用临时 Redis 和 H2 验证同键加载、CRUD、重复扣减、订单幂等和缓存恢复。[恢复脚本](../scripts/verify_detail_recovery.py) 用临时 MySQL 和两个 JVM 验证重启重放。历史 D0 至 D9 脚本继续构建各自的实验版本，可以设置 DETAIL_BUILD_DIR 将新构建保存到独立目录。历史曲线不能用来推断这次重构的性能收益。
