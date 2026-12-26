# Commerce Lab · 电商详情服务的并发与故障实验

用商品、订单和库存三个 Java 服务，研究高并发下的两个问题。热点读取能省下多少次远程访问？当 Redis 不可用或应用进程退出时，如何保护数据库、减少失败请求？

[快速启动](#快速启动) · [架构与代码](ecommerce-lab/docs/detail-architecture.md) · [三服务实验总表](ecommerce-lab/scripts/detail-pairs/RESULTS.md) · [实验方法与复现步骤](ecommerce-lab/scripts/detail-pairs/README.md) · [可写版本的故障处理](ecommerce-lab/docs/detail-ha.md)

## 实验结果速览

| 实验 | 控制条件 | 观测结果 |
|---|---|---|
| [进程内缓存](ecommerce-lab/catalog-service/performance-test/D8-vs-D9.md) | 1,000 个热点商品，固定 64 并发，预热后各测 3 秒 | 成功 QPS 从 18,110 升至 46,813，P95 从 6 ms 降至 2 ms |
| [同键回源互斥](ecommerce-lab/catalog-service/performance-test/D5-vs-D6.md) | 5 轮冷键突发，每轮 128 个请求访问同一商品 | 累计查库次数从 212 次降至 5 次 |
| [主实例有序退出](ecommerce-lab/catalog-service/performance-test/failover.md) | 单机双 JVM，目标 1,000 RPS，每组 9 秒，第 3 秒左右退出主进程 | 关闭和开启备用切换时分别有 6,000 / 8,950 和 50 / 9,000 个请求失败 |

以上数据来自 macOS 单机上的历史只读实验，使用模拟数据和真实 HTTP、MySQL、Redis。热点集可完全放入本地缓存。切换实验每组一次，使用 [Go 实验代理](ecommerce-lab/scripts/detail-pairs/switch.go)。结果只适用于上述负载，无法推算交易吞吐、当前代码性能或生产可用率。

## 快速启动

只想验证报告时，从仓库根目录运行下面的命令。需要 Python 3.9+，无需数据库。两个脚本核对三组实验的样本、时间区间、哈希、图表和报告链接。

```bash
git clone https://github.com/huazaizaiii/commerce-lab.git
cd commerce-lab
(cd ecommerce-lab/scripts/detail-pairs && python3 validate.py && python3 integrity.py)
```

体验可写服务时，准备 Docker Compose 和独立的测试环境。首次启动会创建 MySQL 数据卷、数据库账号和本地 `.env`。请先确认 3306 和 8081–8083 端口可用。

```bash
cd ecommerce-lab
docker compose -f compose.lab.yaml -f compose.db-access.yaml up -d --wait inventory-mysql
python3 scripts/setup_mysql.py
docker compose up -d --build
# 服务就绪后读取第一页，新库可以返回空列表
curl 'http://127.0.0.1:8081/products/page?page=1&size=20'
```

## 系统架构与关键设计

![商品、订单与库存服务的架构](ecommerce-lab/docs/architecture.svg)

- **读路径**。从[商品详情请求](ecommerce-lab/docs/product-detail-flow.md)进入共享的 [detail-cache](ecommerce-lab/detail-cache/README.md)。当前优化配置组合 Caffeine 和 Redis，使用布隆过滤器、空值缓存与同键请求合并减少无效回源。Redis 故障时限制查库并发，过载时显式返回 503。
- **写路径**。在同一事务提交业务变更与 Outbox 事件，提交后尝试失效缓存，失败时后台重放。实例间异步失效，短时间内仍可能读到旧值。
- **可用性边界**。当前网关用 HAProxy 主动检查就绪状态，支持应用实例切换。双实例共享宿主机、MySQL 和 Redis，仍存在单点故障。默认配置保留无缓存基线，需手动启用优化配置。

### 缓存失效失败时会发生什么

[ChangeOutbox](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/ChangeOutbox.java) 按时间和事件 ID 排序，每批最多处理 100 条，额外读取 1 条判断是否还有积压。[OutboxRelay](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/OutboxRelay.java) 在发布成功后确认事件。启动、检测到跨批积压或投递失败时，本实例暂时绕过缓存。最后一批成功且期间没有新增失败，才恢复缓存读取。

## 接口与配置

| 服务 | 本机端口 | 示例接口 |
|---|---:|---|
| 商品 | 8081 | `GET /products/{id}` |
| 订单 | 8082 | `GET /orders?userId=1` |
| 库存 | 8083 | `POST /inventory/{productId}/deductions` |

各服务的 `/swagger-ui.html` 提供交互文档。默认基线无详情缓存，业务请求包含 20 ms 模拟延迟。对照实验须统一设置 `LAB_API_DELAY_MS=0`，并保持负载、数据和预热条件一致。启用 Redis 和 HAProxy 前请阅读[运行配置](ecommerce-lab/docs/detail-ha.md)。

## 可写服务的集成验证

下表归档此前隔离环境的执行记录。先执行下方构建命令，再进入 `ecommerce-lab`，用 Python 3 运行表中的脚本。除分页检查外需要 Docker。

| 验证脚本 | 历史观测 |
|---|---|
| [scripts/verify_paging.py](ecommerce-lab/scripts/verify_paging.py) | 三个服务在独立 H2 内存库通过分页、筛选和总数检查 |
| [scripts/verify_detail.py](ecommerce-lab/scripts/verify_detail.py) | H2 + Redis 环境下，每个服务分别以 12 个并发请求读取同一冷键，均只触发一次详情查库。暂停与恢复 Redis 后验证回源和缓存失效 |
| [scripts/verify_detail_gateway.py](ecommerce-lab/scripts/verify_detail_gateway.py) | 使用实际 HAProxy 配置和两个 Nginx 模拟后端，三个路由均通过主实例、备用实例、恢复主实例的切换检查 |
| [scripts/verify_detail_recovery.py](ecommerce-lab/scripts/verify_detail_recovery.py) | 两个商品服务 JVM 共享临时 MySQL 和 Redis，验证跨实例淘汰。暂停 Redis 后更新价格，再放回旧值，重启应用后验证 Outbox 重放及最新价格 |

## 项目结构与技术栈

| 入口 | 功能 |
|---|---|
| [ecommerce-lab](ecommerce-lab/README.md) | Java 21、Spring Boot、MySQL、Redis，包含单体基线、三个服务和压测脚本 |
| [ecommerce-web](ecommerce-web/README.md) | React 管理台，支持商品、订单和库存读写及分页 |
| [loadlab-api](loadlab-api/README.md) | Go 压测引擎，控制并发、速率、时长，记录状态码和分位延迟 |
| [loadlab-web](loadlab-web/README.md) | React 压测台，配置请求、查看每秒结果和导出报告 |
| [sherlock-io](sherlock-io/README.md) | Node.js 采集 Actuator 暴露的 Prometheus 指标，SQLite 保留最近 24 小时样本 |

## 构建与测试

[Outbox 恢复测试](ecommerce-lab/detail-cache/src/test/java/lab/ecommerce/detail/OutboxRelayTest.java) 使用 H2 和可替换的发布函数，检查满批、跨批次、同时间戳顺序和失败重试，无需 Redis。以下命令从仓库根目录执行。

构建与测试需要 JDK 21、Maven、Go 1.22+ 和 Node.js 24。

```sh
(cd ecommerce-lab && mvn package)
(cd loadlab-api && go test -race ./...)
(cd sherlock-io && npm ci && npm test)
(cd ecommerce-web && npm ci && npm run build)
(cd loadlab-web && npm ci && npm run build)
```

## 限制与参与开发

仅在授权的隔离环境中运行压测，写入实验会修改数据。未来可增加可写版本的长时间混合负载和跨主机故障实验。提交缓存改动请附边界测试，提交性能结果请附运行配置、原始样本、错误率与延迟分位数。仓库暂未指定开源许可证。
