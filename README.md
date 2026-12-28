<h1 align="center">Commerce Lab</h1>
<p align="center"><strong>在商品、订单和库存服务上，对照验证缓存、并发控制与应用故障切换。</strong></p>
<p align="center"><code>Java 21</code>　<code>Spring Boot</code>　<code>MySQL 8.4</code>　<code>Redis</code>　<code>HAProxy</code>　<code>Go</code></p>

[快速启动](#快速启动) · [系统架构](#系统架构) · [详情读写](#详情读写流程) · [主备切换](#haproxy-主备切换) · [实验结果](#实验结果) · [构建与测试](#构建与测试)

**128 个请求同时读取同一件冷门商品，需要查多少次数据库？** 在[五轮冷键实验](ecommerce-lab/catalog-service/performance-test/D5-vs-D6.md)中，加入 Redis 租约和二次检查后，累计查库从 **212 次降至 5 次**。仓库保留原始样本、压测脚本和对照报告，可以沿着一次请求核对实现与实验条件。

## 快速启动

### 路径一 · 只验证实验报告

使用 Git 和 Python 3.9+ 即可离线校验已下载的样本，无需启动数据库。

```bash
git clone https://github.com/huazaizaiii/commerce-lab.git
cd commerce-lab
(cd ecommerce-lab/scripts/detail-pairs && python3 validate.py && python3 integrity.py)
```

预期看到商品、订单、库存三组 `PASS`，最后一行确认 378 条记录。脚本检查样本、时间区间、校验值、图表与链接，不会重新发起压测。

### 路径二 · 运行可写服务

准备 Docker Compose 和 Python 3，在克隆后的 `commerce-lab` 目录开始。请使用独立的本地实验环境。初始化脚本会创建 MySQL 业务库和账号，把各库凭据保存到本机 `.env`。

```bash
cd ecommerce-lab
docker compose -f compose.lab.yaml up -d --wait inventory-mysql
python3 scripts/setup_mysql.py
docker compose up -d --build
```

等待 Spring Boot 就绪后，在同一终端请求商品列表。新数据库可以返回空的 `items` 和 `hasNext=false`。

```bash
curl -fsS 'http://127.0.0.1:8081/products/page?page=1&size=20'
```

[商品 Swagger](http://127.0.0.1:8081/swagger-ui.html) · [订单 Swagger](http://127.0.0.1:8082/swagger-ui.html) · [库存 Swagger](http://127.0.0.1:8083/swagger-ui.html) · [创建商品与扣减库存示例](ecommerce-lab/README.md#用-swagger-调用)

## 系统架构

**默认每个服务一个实例，直连 MySQL。** 缓存与 HAProxy 按需开启。三个应用各自拥有逻辑库，共享一台 MySQL。读取商品详情只访问商品服务，创建订单保存待处理记录，不会自动串联库存扣减或支付。

[![管理台与压测工具可以直连业务服务，或通过可选的 HAProxy 访问主备实例。三个服务共用 MySQL 实例，启用详情缓存后接入 Redis。](ecommerce-lab/docs/diagrams/architecture.svg)](ecommerce-lab/docs/diagrams/architecture.svg)

| 部署模式 | 新增组件与行为 | 如何确认 |
|---|---|---|
| [默认基线](ecommerce-lab/compose.yaml) | 三个独立 Spring Boot 应用，默认模拟 20 ms 业务延迟 | 直连 `8081 / 8082 / 8083`，库存宿主机端口可用 `INVENTORY_PORT` 改写 |
| [详情缓存](ecommerce-lab/compose.detail.yaml) | 进程内 Caffeine、Redis DB 2、受限回源、失效重放。关闭模拟延迟 | 在详情 GET 中观察缓存命中和数据库读取次数 |
| [主备切换](ecommerce-lab/compose.ha.yaml) | 在详情模式上增加一个 HAProxy 和三个备用 JVM | 通过 `18091 / 18092 / 18093` 访问各服务，直连端口绕过网关 |

<details>
<summary>在基线上启用详情缓存或 HAProxy</summary>

在 `ecommerce-lab` 目录中完成上面的数据库初始化后，先启动实验用 Redis，再任选一种组合。请使用独立的 Redis DB 2。

```bash
docker compose -f compose.lab.yaml up -d redis

# 仅开启详情缓存
docker compose -f compose.yaml -f compose.detail.yaml up -d --build

# 或者开启详情缓存和主备模式
docker compose -f compose.yaml -f compose.detail.yaml -f compose.ha.yaml up -d --build
```

使用管理台时需将 Web 接入 `commerce-lab_entry` 网络，LoadLab 访问网关时需将目标端口加入 `LOADLAB_PORTS`。比较缓存前后性能时，基线也应设 `LAB_API_DELAY_MS=0`，保持数据、预热和负载一致。

[运行与恢复手册](ecommerce-lab/docs/detail-ha.md) · [完整部署视图](ecommerce-lab/docs/detail-architecture.md#部署视图)

</details>

## 详情读写流程

### 读请求怎样避免重复查库

[![商品详情优先查询 Caffeine 与 Redis，冷键竞争租约并二次检查。Redis 不可用时受限回源，许可不足时返回 503。](ecommerce-lab/docs/diagrams/flow.svg)](ecommerce-lab/docs/diagrams/flow.svg)

同一 JVM 内的同键请求共享加载任务。多个 JVM 同时遇到冷键时，先竞争租约，得到租约后再看一次缓存，避免重复加载刚被其他实例写回的数据。Redis 读取不可用时仍会限制查库并发。

[读取入口](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/CachedDetails.java) · [共享缓存与租约](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/RedisDetails.java) · [回源许可](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/OriginReader.java) · [逐步跟读 GET](ecommerce-lab/docs/product-detail-flow.md)

### 写请求怎样让各实例清除旧值

[![更新商品和写入 Outbox 属于同一事务。提交后发布失效通知，失败则后台重放，各实例独立清除本地旧值。](ecommerce-lab/docs/diagrams/write-flow.svg)](ecommerce-lab/docs/diagrams/write-flow.svg)

[TransactionalWrites](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/TransactionalWrites.java) 把业务更新和失效事件写入同一事务。[OutboxRelay](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/OutboxRelay.java) 在提交后发布失效事件，失败时保留记录并按批重放。恢复期间本实例暂时绕过缓存。各 JVM 独立轮询失效日志，**数据库提交后，其他实例短时间内仍可能读到旧值**。

## HAProxy 主备切换

[![商品请求从网关进入主实例。两次探测失败后改走健康备用实例，主实例连续两次就绪后恢复。](ecommerce-lab/docs/diagrams/ha-flow.svg)](ecommerce-lab/docs/diagrams/ha-flow.svg)

[HAProxy 配置](ecommerce-lab/deploy/detail-haproxy.cfg)为三个服务分别设置主备。网关每秒探测各自管理端口的 `/actuator/health/readiness`，连续两次失败后摘除，连续两次成功后恢复。[就绪检查](ecommerce-lab/catalog-service/src/main/resources/application.yml)包含应用和数据库，Redis 故障由应用层降级处理。

**故障范围**　切换只保护经过网关的请求，无法保证在途请求成功。网关不自动重放写请求。宿主机、网关和共享数据库仍有单点风险。[路由演练](ecommerce-lab/scripts/verify_detail_gateway.py)使用真实 HAProxy 配置与两个模拟后端，依次检查主实例、备用实例和恢复后的主实例。

## 实验结果

以下为 macOS 单机、模拟数据、真实 HTTP 和 MySQL / Redis 的**历史只读实验**。每行只比较同一接口的一项变化，结果不能用于推算当前可写服务的生产容量。

| 商品详情实验 | 控制条件 | 实测变化 |
|---|---|---|
| [增加进程内缓存](ecommerce-lab/catalog-service/performance-test/D8-vs-D9.md) | 1,000 个热点商品，64 并发，预热后各测 3 秒 | 成功 QPS 18,110 → 46,813，P95 6 → 2 ms |
| [增加同键互斥](ecommerce-lab/catalog-service/performance-test/D5-vs-D6.md) | 5 轮，每轮 128 个请求同时读取同一个冷键 | 累计查库 212 → 5 次 |
| [主进程退出](ecommerce-lab/catalog-service/performance-test/failover.md) | 两个 JVM，目标 1,000 RPS，每组 9 秒，第 3 秒左右退出主进程 | 失败请求 6,000 / 8,950 → 50 / 9,000 |

最后一组使用[自编 Go 代理](ecommerce-lab/scripts/detail-pairs/switch.go)，每种配置只测一次。**这组数据不能作为当前 HAProxy 的切换性能指标。**

[三服务实验总表](ecommerce-lab/scripts/detail-pairs/RESULTS.md) · [实验方法和复现步骤](ecommerce-lab/scripts/detail-pairs/README.md) · [缓存模块手册](ecommerce-lab/detail-cache/README.md)

## 构建与测试

| 目录 | 用途 |
|---|---|
| [ecommerce-lab](ecommerce-lab/README.md) | Java 服务、单体对照、公共模块、数据库初始化和故障验证 |
| [ecommerce-web](ecommerce-web/README.md) | React 管理台，通过 Nginx 转发业务请求 |
| [loadlab-api](loadlab-api/README.md) · [loadlab-web](loadlab-web/README.md) | Go 压测引擎和 React 控制台，记录状态码、速率与延迟分位数 |
| [sherlock-io](sherlock-io/README.md) | Node.js 采集 Actuator 指标，SQLite 保存最近 24 小时样本 |

<details>
<summary>构建全部模块，按场景选择集成验证</summary>

准备 JDK 21、Maven 3.9、Go 1.22+ 和 Node.js 24。从仓库根目录执行。

```bash
(cd ecommerce-lab && mvn package)
(cd loadlab-api && go test -race ./...)
(cd sherlock-io && npm ci && npm test)
(cd ecommerce-web && npm ci && npm run build)
(cd loadlab-web && npm ci && npm run build)
```

在 `ecommerce-lab` 下使用 Python 3 执行对应脚本。除分页检查外需 Docker。请在隔离测试环境运行。

| 验证脚本 | 检查目标 |
|---|---|
| [verify_paging.py](ecommerce-lab/scripts/verify_paging.py) | 三服务分页、筛选与总数 |
| [verify_detail.py](ecommerce-lab/scripts/verify_detail.py) | 冷键并发、Redis 不可用与恢复 |
| [verify_detail_gateway.py](ecommerce-lab/scripts/verify_detail_gateway.py) | 三个入口的主备路由与回切 |
| [verify_detail_recovery.py](ecommerce-lab/scripts/verify_detail_recovery.py) | 两个 JVM 的本地缓存失效、重启后重放 Outbox |

</details>

## 参与实验

仅对获授权的隔离环境发压。提交性能结果时请附运行配置、负载、原始样本、错误率和延迟分位数。提交缓存改动请附失败与恢复场景的测试。

[架构与实现](ecommerce-lab/docs/detail-architecture.md) · [提交问题](https://github.com/huazaizaiii/commerce-lab/issues) · [维护者](https://github.com/huazaizaiii)

仓库暂未指定开源许可证。
