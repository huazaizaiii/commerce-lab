# detail-cache 实现与使用手册

[系统架构](../docs/detail-architecture.md) · [逐步跟踪商品 GET](../docs/product-detail-flow.md) · [部署与验证](../docs/detail-ha.md)

这是打进每个 Spring Boot 服务的 Maven 库。业务代码注入 **DetailReads<T>** 和 **DetailWrites** 即可。其余类主要是包内实现，由配置类统一组装。本文覆盖 24 个主代码文件、1 个 SQL 迁移、1 个测试文件和模块 POM，排除 target 构建产物。

## 最小接入示例

### 1. 添加依赖并提供表信息

参考 [catalog-service/pom.xml](../catalog-service/pom.xml) 和 [CatalogApplication](../catalog-service/src/main/java/lab/ecommerce/catalog/CatalogApplication.java)。在本仓库同一 Maven 聚合工程中加入依赖。

```xml
<dependency>
    <groupId>lab.ecommerce</groupId>
    <artifactId>detail-cache</artifactId>
    <version>${project.version}</version>
</dependency>
```

```java
@SpringBootApplication
@Import({ApiDelay.class, DetailConfiguration.class})
public class CatalogApplication {
    @Bean
    DetailTable<Product> detailTable() {
        return new DetailTable<>(Product.class, "products", "id");
    }
    // 保留原有 main 方法
}
```

ApiDelay 来自 api-baseline 模块，负责接口计时。DetailConfiguration 需要应用提供 JDBC、事务管理器、Redis 连接、Jackson 和 MeterRegistry。当前每个应用上下文使用一张详情表，主键必须能用 long 表达。表名和列名由开发者固定，布隆构建器会将它们拼入 SQL，不能来自请求参数。

| 服务 | Java 类型 | 数据库表 | 主键列 | Redis 键前缀 |
|---|---|---|---|---|
| 商品 | Product | products | id | commerce:v3:products: |
| 订单 | Order | orders | id | commerce:v3:orders: |
| 库存 | StockLevel | stock | product_id | commerce:v3:stock: |

### 2. 接入读写接口

以下片段展示注入后的方法体，分别对应 [CatalogQueries](../catalog-service/src/main/java/lab/ecommerce/catalog/service/CatalogQueries.java) 与 [CatalogCommands](../catalog-service/src/main/java/lab/ecommerce/catalog/service/CatalogCommands.java)。假设已通过构造方法注入 repository、reads 和 writes。

```java
// 详情 GET。仅需要回源时才执行 repository.find(id)
Optional<Product> detail(long id) {
    return reads.get(id, repository::find);
}

// 实验专用。绕过 L1，保留 Redis、布隆、租约和回源保护
DetailReads.Result<Product> inspect(long id) {
    return reads.lookup(id, repository::find);
}

// 新增。取回数据库分配的主键，同时让布隆位图认识新 ID
Product create(ProductDetails details) {
    return writes.create(() -> repository.create(details.forCreation()), Product::id);
}

// 更新。Optional.empty() 表示没有成功修改，不记录失效事件
Optional<Product> update(long id, ProductDetails details) {
    return writes.update(id, () -> repository.update(id, details));
}

// 删除、条件更新或扣减。只有 true 才记录失效
boolean delete(long id) {
    return writes.modify(id, () -> repository.delete(id));
}
```

**选方法时先判断是否会新增 ID。** 新增必须调用 create，才能在失效时给位图补位。将插入误接到 modify 可能导致布隆检查拒绝真实商品。loader 只做查询，异常必须向上抛出，不能把 SQL 超时转换成 Optional.empty()。写操作必须使用参与同一个 Spring 事务的业务数据源。库存扣减、订单幂等校验和写后回读都直接使用仓储。

### 3. 选择配置

商品服务的 [application.yml](../catalog-service/src/main/resources/application.yml) 将旧的 lab.catalog 参数映射到 lab.detail。[application-detail.yml](../catalog-service/src/main/resources/application-detail.yml) 启用商品优化。也可在应用自己的 Spring 配置中直接指定以下值。示例对应商品优化模式，Redis 主机和凭据由运行环境提供。

```yaml
lab:
  api:
    delay-ms: 0
  detail:
    enabled: true
    local-capacity: 4096
    local-ttl-ms: 2000
    max-reads: 12
    wait-ms: 50
    ttl-seconds: 120
    jitter-seconds: 30
    negative-ttl-seconds: 30
    lease-ms: 5000
    lock-wait-ms: 125
    bloom-enabled: true
    bloom-bits-exponent: 24
    bloom-hashes: 7
```

- **容量和时间**。local-capacity 是条目上限。设为 0 无法依赖本地驻留或在途合并。正缓存 TTL 在基础值上下均匀抖动，抖动必须小于基础值，空值使用独立过期时间。
- **三个等待参数**。wait-ms 是获取数据库许可的预算。lock-wait-ms 同时用于等待本机 Future 和跨实例租约竞争。lease-ms 是获取锁后的所有权期限。三者都无法替代 JDBC、Redis 或 HTTP 超时。
- **布隆容量**。位数为 2 的 bloom-bits-exponent 次方，指数范围 10～28，哈希次数 1～32。默认正式位图为 2 MiB，临时快照和增量位图另占空间。统一调整所有实例参数，避免各版本写入不同位图。
- **数据库迁移**。业务库的 Flyway locations 需包含 classpath:db/detail 和原有迁移目录。默认基线也会建表，但不写 Outbox。新服务需先确认 V3 版本无冲突。

## 逐文件导读

### A. 编译、配置和对外契约

| 文件 | 实现 | 如何使用 |
|---|---|---|
| [pom.xml](pom.xml) | 聚合 Spring Data Redis、Caffeine、Micrometer、Resilience4j 2.3.0 两个组件以及测试依赖。Web 和 JDBC 由父 POM 提供 | 在项目根目录用 Maven 的 -pl 与 -am 一起构建依赖 |
| [DetailTable.java](src/main/java/lab/ecommerce/detail/DetailTable.java) | 类型、表名、主键列的不可变记录。类型供 Jackson 解码，表和列供扫描器使用 | 每个应用在启动类声明一个 Bean。Redis 前缀按表名生成，不含租户或环境 |
| [DetailSettings.java](src/main/java/lab/ecommerce/detail/DetailSettings.java) | 绑定 lab.detail，在构造时校验容量、时长及位图参数 | 参数不合法会阻止启动。类默认 max-reads 为 8，商品与库存优化配置覆盖为 12 |
| [DetailConfiguration.java](src/main/java/lab/ecommerce/detail/DetailConfiguration.java) | 组合根。在数据库初始化后创建 Components，并暴露读、写和维护 Bean | 通过 @Import 引入。只在启用优化时创建缓存、熔断器与维护任务 |
| [DetailReads.java](src/main/java/lab/ecommerce/detail/port/DetailReads.java) | get 返回 Optional，lookup 返回含 value 和 fromRedis 的 Result | 正式详情用 get。lookup 供来源对照实验。布隆拒绝也会返回 fromRedis=true，故不能据此统计正缓存命中率 |
| [DetailWrites.java](src/main/java/lab/ecommerce/detail/port/DetailWrites.java) | create 接收主键提取器，update 接收返回 Optional 的回调，modify 把布尔结果转为 Optional | 每次实际变更都经过对应接口，避免业务代码直接删 Redis |
| [DirectDetails.java](src/main/java/lab/ecommerce/detail/DirectDetails.java) | get、lookup 直接调用 loader，来源标为数据库 | 关闭 detail 后自动选择。没有本地合并或数据库 Bulkhead |
| [DirectWrites.java](src/main/java/lab/ecommerce/detail/DirectWrites.java) | 直接执行 mutation，不附加事务或写事件 | 无缓存基线使用。外层业务自己开启的幂等事务仍保留 |

### B. 从 JVM 到 Redis、再到数据库

| 文件 | 实现 | 如何使用和排查 |
|---|---|---|
| [CachedDetails.java](src/main/java/lab/ecommerce/detail/CachedDetails.java) | get 先检查恢复状态，再调用 local.read。lookup 协调二级缓存和 Redis 异常回源 | 想知道为什么跳过了缓存，检查 relay.recovering() 与 RedisGuard.Unavailable |
| [LocalDetails.java](src/main/java/lab/ecommerce/detail/LocalDetails.java) | Caffeine 保存 CompletableFuture。putIfAbsent 选出加载者，其他请求限时等待。失效后旧任务只完成原 Future，不能重新插回缓存 | local 表示已完成，coalesced 表示等待中。TTL 从插入任务开始计算。加载失败与空结果会移除任务 |
| [RedisDetails.java](src/main/java/lab/ecommerce/detail/RedisDetails.java) | GET → 布隆检查 → 获取租约 → 再次 GET → 查库。竞争者以 3、6、12、20 ms 为递增上限随机等待。finally 结束租约 | 在 lookup、fill 设断点。若查库成功后回填失败，保留本次结果，撤销本地条目，不重复查询 |
| [CacheCodec.java](src/main/java/lab/ecommerce/detail/CacheCodec.java) | JSON 正常值、! 负缓存、null 未命中。损坏 JSON 视作未命中，编码失败不写 Redis | decode_error 排查旧格式，encode_error 排查序列化。字符串值 "!" 序列化后带引号，与标记不同 |
| [BloomIndex.java](src/main/java/lab/ecommerce/detail/BloomIndex.java) | 对 long 主键计算多个偏移量，Lua 验证 GETBIT。任一位为零可拒绝，位图缺失放行 | 只在 Redis 未命中时调用 reject。位图不保证数据库与过滤器已同步，错误 404 要查新增事件与导入记录 |
| [BloomBuilder.java](src/main/java/lab/ecommerce/detail/BloomBuilder.java) | 使用 120 秒构建租约，每批按主键扫描 5000 条，按 Redis 位序生成快照。Lua 验证令牌后用 BITOP OR 合并增量，正式位图一小时过期 | 后台 ensureReady 仅在位图缺失时尝试构建。大表应关注构建时间、临时内存及过期重建期间的回源峰值 |
| [RedisLease.java](src/main/java/lab/ecommerce/detail/RedisLease.java) | acquire 使用 SET NX 和带过期时间的 UUID。finish 在同一 Lua 中验令牌、按需回填并解锁 | 由 fill 在 finally 调用。无 payload 时只释放。租约无续期，超时可能产生额外查询，不能用于库存正确性判断 |
| [OriginReader.java](src/main/java/lab/ecommerce/detail/OriginReader.java) | Resilience4j Bulkhead 包围 loader.apply。获取许可失败抛出 DetailBusy | 约束单个实例的详情回源并发，不限制全局 QPS，也不管分页和位图扫描 |
| [RedisGuard.java](src/main/java/lab/ecommerce/detail/RedisGuard.java) | 最近 20 次受保护调用中至少采样 5 次，DataAccessException 失败率达到 50% 后熔断 2 秒，半开允许 2 次探测 | 保护 Redis 查询、租约和失效通知。BloomBuilder 直接使用 Redis，构建错误独立上报。熔断统计单位为命令调用，不能按 HTTP 请求数解读 |

### C. 写后失效与恢复

| 文件 | 实现 | 如何使用和排查 |
|---|---|---|
| [TransactionalWrites.java](src/main/java/lab/ecommerce/detail/TransactionalWrites.java) | 使用 TransactionTemplate 在同一事务中执行业务 SQL 与事件插入。返回后交给 relay | 在 create、update 查看 mutation 的结果。外层事务存在时加入外层事务，回滚时事件也回滚 |
| [ChangeOutbox.java](src/main/java/lab/ecommerce/detail/ChangeOutbox.java) | append 写 UUID 事件，pending 按时间及事件 ID 取最早 100 条，额外读取一条判断积压，acknowledge 按 UUID 删除 | 每个业务库独立一张表。用记录数和最早时间判断积压，不要手动删除待投递事件 |
| [OutboxRelay.java](src/main/java/lab/ecommerce/detail/OutboxRelay.java) | 无外层事务时立即发布并确认。有外层事务时注册 afterCommit，先发通知，后台再重放并确认。失败时保留记录 | 启动、发现跨批积压或本实例投递失败后进入恢复状态。成功处理最后一批（含恰好 100 条）且失败计数未变化时退出。允许重复投递，不是全局同步屏障 |
| [RedisInvalidations.java](src/main/java/lab/ecommerce/detail/RedisInvalidations.java) | Lua 删除数据与锁，创建时补位，维护 changes 列表和 revision。各 JVM 独立轮询，跳过自身通知。游标倒退或断档则清空 L1 | publish 在 finally 清除本地键。poll 负责远端变更。列表只保留最近 4096 条。多键 Lua 直接迁移 Cluster 会有跨槽风险 |
| [DetailMaintenance.java](src/main/java/lab/ecommerce/detail/DetailMaintenance.java) | 启动三个守护线程，按固定延迟分别执行失效轮询 250 ms、Outbox 1 秒和位图检查 5 秒。销毁时关闭调度器 | 首次执行无需等待一个周期。周期从上次执行完成计算，不能把 250 ms 当成强一致上限 |
| [V3__detail_outbox.sql](src/main/resources/db/detail/V3__detail_outbox.sql) | 创建事件 ID 主键、实体 ID、创建标志、记录时间和时间索引 | 交由 Flyway 管理。事件不包含商品快照，失效后由下一次读取加载最新数据 |

### D. API 错误、指标和测试

| 文件 | 实现 | 如何使用和排查 |
|---|---|---|
| [DetailBusy.java](src/main/java/lab/ecommerce/detail/port/DetailBusy.java) | 统一运行时异常，表达详情资源暂时不可用 | 在合并等待、租约竞争或数据库许可不足时抛出。不能转换成 404 |
| [DetailBusyAdvice.java](src/main/java/lab/ecommerce/detail/DetailBusyAdvice.java) | Spring REST 全局异常处理，返回 503、ProblemDetail 和 Retry-After 1 | 由 DetailConfiguration 导入。调用方可结合总体超时预算决定是否重试 GET |
| [DetailMetrics.java](src/main/java/lab/ecommerce/detail/DetailMetrics.java) | 将事件写入 Micrometer 的 lab.detail.events 计数器 | 在 Prometheus 中查询 lab_detail_events_total，按 application 和 event 区分，不按业务 ID 打标签 |
| [DetailPoliciesTest.java](src/test/java/lab/ecommerce/detail/DetailPoliciesTest.java) | 验证旧读不能覆盖新值、空值和异常不留在 L1、许可释放、熔断拒绝、编码及 TTL | 在根目录运行下方测试命令。它不启动真 Redis，跨实例行为由集成脚本覆盖 |

## 查一个键，定位一类问题

以 Redis DB 2 的商品 100 为例，以下命令只读取信息。在连接到有权限的测试 Redis 后执行。

```redis
SELECT 2
TTL commerce:v3:products:100
PTTL commerce:v3:products:100:lock
EXISTS commerce:v3:products:bloom:24:7
GET commerce:v3:products:revision
LRANGE commerce:v3:products:changes 0 4
```

TTL 为 -2 表示键不存在，-1 表示存在但未设置过期时间。查询不到锁通常很正常，回填完成即释放。布隆位图存在只说明已发布，不能证明某条新增记录已同步。

| 问题 | 先看 | 再看 |
|---|---|---|
| 请求 404 但数据库有记录 | 检查 negative 和 bloom 哪个增加 | 查 Outbox、是否绕过业务直接写库、各实例位图参数 |
| 大量 503 | 对比 coalesced_timeout、lock_timeout、rejected | 检查慢 SQL、Redis 延迟与连接池等待，区分排队位置 |
| Redis 已恢复但查库仍多 | 检查 redis_bypass、outbox_retry、outbox_replayed | 检查待处理事件和恢复状态。熔断结束与 Outbox 清空是两个条件 |
| 数据修改后其他实例仍返回旧值 | 查看 revision 与 changes | 检查 eviction_error、实例的管理指标和本地 TTL |

## 验证命令

在 ecommerce-lab 根目录运行。集成脚本使用本机 Java 和 Docker 创建临时测试环境，需可用的测试端口。

```sh
mvn -pl detail-cache -am test
mvn -pl catalog-service,order-service,inventory-service -am package
python3 scripts/verify_detail.py
python3 scripts/verify_detail_recovery.py
```

[详情回归](../scripts/verify_detail.py) 覆盖三服务并发冷读、CRUD、缓存恢复和幂等行为。[恢复验证](../scripts/verify_detail_recovery.py) 使用临时 MySQL、Redis 和两个商品 JVM，显式恢复旧缓存快照来验证进程重启后能补做失效。
