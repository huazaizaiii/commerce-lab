# Commerce Lab 接口和知识体系

商品详情默认直连数据库。启用 `mysql,detail` 后，普通详情也会使用多级缓存，固定直连对照使用 `/lab/products/baseline/{id}`。见[商品详情压测](../catalog-service/performance-test/README.md)。

## 当前实现

三个服务采用[领域分层和端口适配器](domain-model.md)。商品、订单和库存独立部署；单体基线保留自己的事务下单，用于对照实验。

| 包 | 职责 |
|---|---|
| `api` | 接收 HTTP、校验请求格式、转换 DTO、映射状态码。 |
| `service` | 执行业务用例，使用领域对象，组织事务、并发准入和缓存回源。 |
| `domain` | 纯 Java 业务规则。商品规范化名称和校验价格，订单限制数量并表达初始状态，库存约束库存量和扣减量，单体订单比较幂等重试的业务内容。 |
| `service.port` | 定义仓储接口和商品缓存接口。 |
| `infrastructure` | 执行 SQL，将数据库行转换为领域对象。防超卖仍由数据库的条件更新保证。 |

单体基线仍用 `repository` 包。订单独立服务目前保存待处理订单，库存预占与支付联动待做。

| 服务 | 接口 | 已实现的用途和知识点 |
|---|---|---|
| 商品 | `POST /products` | SKU 规范化与唯一索引、SQL 参数绑定、自增主键。 |
| 商品 | `GET /products/{id}` | 默认按主键查库。开启 cache-enabled 后使用 Redis，detail 配置另外启用回源并发保护与本地缓存。 |
| 商品实验 | `GET /lab/products/cached/{id}` | 显式启用后使用 Redis String、JSON 序列化、Cache Aside、90–150 秒随机 TTL。Redis 连接和命令设置 200 毫秒超时，访问失败时回源数据库，并暂时绕过缓存约 2 秒。 |
| 商品 | `GET /products?limit=20` | 按主键倒序和有界结果集。 |
| 商品 | `PUT /products/{id}` | SKU 冲突返回 409，写入后失效缓存。 |
| 订单 | `PUT /orders/{id}` | 更新成交快照和数量，总额按分计算，保护幂等订单。 |
| 库存 | `PUT /inventory/{productId}` | 版本与可用量双重校验，拒绝过期编辑。 |
| 库存 | `POST /inventory` | 商品 ID 主键去重，重复初始化返回 409。数据库约束保证库存非负。 |
| 库存 | `GET /inventory/{productId}` | 按主键查询当前库存；未知商品库存返回 404。 |
| 库存 | `POST /inventory/{productId}/deductions` | 条件 UPDATE、原子扣减、事务提交与回滚、持久化幂等、并发竞争、Java Semaphore、连接池。耗尽许可时返回带 `Retry-After` 的 429；扣减成功返回 204；库存不足或已提交的幂等键与参数冲突时返回 409。 |
| 库存 | `GET /health/ready` | 数据库就绪探测。HAProxy 据此摘除不可用实例。 |
| 订单 | `POST /orders` | 参数校验、订单写入和初始状态 `PENDING`。库存预占与支付联动待做。 |
| 订单 | `GET /orders/{id}` | 按订单主键查询。 |
| 订单 | `GET /orders?userId=1&limit=20` | `(user_id, id)` 组合索引、倒序和有界查询。 |
| 单体基线 | `GET /health/live`、`GET /health/ready` | 存活探针与数据库就绪探针。 |
| 单体基线 | `GET /products/{productId}` | 商品主键查询。 |
| 单体基线 | `POST /orders` | MySQL 目标部署下单，事务内完成订单与扣库存，条件更新防超卖，唯一幂等键。可用 H2 本地验证，也可部署至 MySQL。 |
| 单体基线 | `GET /users/{userId}/orders?before=100000&limit=20` | 组合索引、游标分页、大表造数和 EXPLAIN。 |

带 `Idempotency-Key` 的扣减请求把请求记录与库存更新放在同一个本地事务。多个实例共享数据库时，唯一主键在数据库端裁决竞争。一次库存不足的请求会回滚对应的请求记录。同键同参数在成功后重试返回 204，同键更换参数返回 409。兼容原来的无键调用，每次请求会尝试扣减。并发许可按实例发放，默认每实例 32 个，可用 `LAB_INVENTORY_MAX_IN_FLIGHT` 调整。

商品详情与订单创建另有成对的实验接口，一组作为基线，一组启用 Redis 缓存或数据库幂等。路径、测试脚本和后续对照设计见[数据库对照实验](database-experiments.md)。

## 单独运行 MySQL 和 Redis

从 `ecommerce-lab` 目录执行。容器之间通过 `inventory-mysql:3306` 和 `redis:6379` 通信，默认不发布数据库端口。

```sh
docker compose -f compose.lab.yaml up -d --wait inventory-mysql redis
```

若需从宿主机运行 Java 或 Node.js，请在首次启动时改用以下命令，只绑定本机回环地址。仅需 MySQL 时可以去掉最后一个服务名 `redis`，保留两份配置。

```sh
docker compose -f compose.lab.yaml -f - up -d --wait inventory-mysql redis <<'YAML'
services:
  inventory-mysql:
    ports: ["127.0.0.1:3306:3306"]
  redis:
    ports: ["127.0.0.1:6379:6379"]
YAML
```

如果端口已占用，修改映射中间的宿主机端口，并同步调整客户端配置。该配置仅适合隔离的本机实验。MySQL 使用数据卷，Redis 未配置持久化卷。

## 在浏览器里查询数据库

先启动上面的 MySQL 和 Redis 容器，再从项目根目录启动 DbGate：

```sh
docker compose -f compose.dbgate.yaml up -d --build
```

打开 [DbGate](http://127.0.0.1:3000)，使用 `tools/dbgate/dbgate.local.env` 中的本机登录凭据。首次安装时需创建该文件，填入 `LOGIN` 和 `PASSWORD`，并限制文件权限到 `0600`。工作台已预配 `MySQL - inventory` 和 `Redis - local lab`。MySQL 控制台可执行 `SELECT VERSION(), DATABASE();`，Redis 命令控制台可执行 `PING` 和 `SCAN 0 COUNT 20`。DbGate 加入现有数据库网络，界面仅绑定本机地址，配置保存在独立 Docker 数据卷。宿主机 3000 端口有冲突时，可用 `DBGATE_PORT` 调整。

## 启动和验收

从项目根目录启动实验环境。商品 Swagger 使用 [8081](http://127.0.0.1:8081/swagger-ui.html)，库存 Swagger 从 HAProxy 的 [8084](http://127.0.0.1:8084/swagger-ui.html) 访问。

```sh
docker compose -f compose.lab.yaml up -d --build
python3 scripts/verify_inventory.py --port 8084
```

实验环境包括 Redis、MySQL、两个共享 MySQL 的库存实例以及 HAProxy。应用层可演练故障切换。HAProxy、实验 MySQL 和商品数据库仍是单点。日常独立服务部署仍使用根目录的 `compose.yaml`，其中 Redis 缓存默认关闭。两套部署都使用商品端口 8081，切换环境时请先停止原有商品容器。

按顺序执行以下实验：

1. **防超卖与幂等**。验证脚本创建两个新 SKU。25 个扣减请求竞争 10 件库存时，校验恰好 10 次成功。25 个相同幂等请求全部返回 204，但库存只减少一件。脚本还验证库存不足会回滚幂等记录。
2. **应用实例切换**。执行 `docker compose -f compose.lab.yaml stop inventory-a`。等就绪探针恢复后重新运行验证脚本，再启动该实例。记录切换窗口的失败请求、第一次恢复时间和最终库存。对结果未知的扣减使用原键重试。
3. **Redis 停机和恢复**。按[对照实验](database-experiments.md)启用缓存，在商品 Swagger 创建商品并通过 `GET /lab/products/cached/{id}` 查询详情，记录返回的 ID。用 `docker compose -f compose.lab.yaml exec redis redis-cli TTL commerce:catalog:product:v2:1` 查看 TTL，把末尾的 1 换成实际 ID。停 Redis 后继续查询详情，再启动 Redis 并等待约 2 秒，回查 TTL。
4. **MySQL 执行计划**。在 `inventory-mysql` 连接 `inventory` 库。对 `SELECT quantity FROM stock WHERE product_id = 1` 和 `SELECT product_id, quantity FROM stock_deductions WHERE request_id = '741028f5-8250-413d-8d58-527d1e14cf78'` 执行 EXPLAIN，观察主键访问。用热门 SKU 抢占压测观察吞吐、P99、429 和锁等待。历史订单百万行实验在[单体基线](../monolith-baseline/README.md)中复现。

无 Docker 时可在根目录 `mvn package`，用 `--spring.profiles.active=h2` 启动库存 JAR，改用 `python3 scripts/verify_inventory.py --port 8083` 验证 H2 的 API 并发行为。实验拓扑的 MySQL 与 HAProxy 切换需要在 Docker 环境复验。

## 后续知识体系

下表把适合这套项目验证的知识点落到具体业务功能。已覆盖项有实现或现有基线，其余是后续实验。

| 体系 | 已覆盖 | 后续功能与验收 |
|---|---|---|
| MySQL 查询与索引 | 主键、唯一约束、组合索引、游标分页、单体造数与 EXPLAIN | 用商品查询和大订单表实验数据类型、覆盖索引、最左前缀、回表、排序、索引选择、慢 SQL 与统计信息。对比扫描行数与 P99。 |
| MySQL 事务与并发 | 条件写入、事务、回滚、连接池、幂等唯一键 | 用批量多 SKU 预占实验隔离级别、MVCC、快照读与当前读、行锁与间隙锁、死锁与重试。用真实 MySQL 复现阻塞与一致性。 |
| MySQL 存储与高可用 | MySQL 8.4 实验配置 | 用订单库实验 InnoDB 页与 B+ 树、Buffer Pool、undo/redo、binlog、备份和时间点恢复、主从延迟、故障切换。用订单核对恢复数据。 |
| Redis 数据结构与性能 | String、键规范、TTL、Cache Aside、故障回源 | 用购物车 Hash、活动用户 Set、队列 List/Stream、销量排行 ZSet，实验 Pipeline、热点 Key、大 Key、过期和内存淘汰。 |
| Redis 并发与高可用 | 客户端超时、单实例短暂绕过、随机 TTL | 用秒杀准入实验 Lua 原子操作、限流、热点回源合并、缓存穿透与击穿。用 Stream 消费组做通知，再实验 RDB/AOF、复制、Sentinel、Cluster 和故障恢复。 |
| Java 并发 | 多客户端并发、Semaphore 限制在途量、原子库存操作 | 用秒杀入口与批量下单实验 JMM、happens-before、锁、CAS、原子类、并发集合、有界队列、线程池、CompletableFuture、虚拟线程、超时和取消。记录并发量、资源开销、拒绝率和延迟。 |
| 分布式一致性 | 跨实例共享同一成功幂等记录的设计 | 用库存预占、支付和超时关单实验状态机、Outbox、重试退避、消费去重、补偿和对账。注入中途故障后核对订单与库存。 |
