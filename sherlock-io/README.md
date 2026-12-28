# Sherlock IO · Commerce Lab 本地监控

这是独立运行的学习项目。三个 Spring Boot 服务用 Actuator + Micrometer 导出 Prometheus 文本，Node.js 24 采集器每 5 秒读取一次，在本机 SQLite 保留最近 24 小时的样本。浏览器从同源接口读取历史，不连接外部监控服务。

## 运行

先按 [Commerce Lab](../ecommerce-lab/README.md) 准备 MySQL 并启动三个服务。在本目录运行：

```sh
docker compose up -d --build
docker compose logs --tail 30 dashboard
```

访问 [API 性能监控](http://127.0.0.1:9090/)。默认连接 commerce-lab_default 网络。使用本地 JAR 开发时，可在本目录用 Node.js 24 先执行 `npm ci`，再执行 `node server.mjs`，该模式使用本机管理端口和独立的 metrics.db。请勿同时占用 9090。

| 服务 | 容器内采集地址 | 统计路由 |
|---|---|---|
| 商品 | catalog-service:9081/actuator/prometheus | /products、/lab/products |
| 订单 | order-service:9082/actuator/prometheus | /orders、/lab/orders |
| 库存 | inventory-service:9083/actuator/prometheus | /inventory |

管理端口未发布到宿主机。看板只绑定本机回环地址，无登录功能。请勿直接对公网开放。存储卷为 samples。历史接口为 `GET /api/history?minutes=15`，可选 5、15、60、360、1440。

## 验证

打开[管理台](http://127.0.0.1:5173)，刷新列表并点击商品 ID。等待一个采集周期，点击接口明细中的 GET /products/{id}，查看该路由的吞吐和延迟。以下命令可生成正常和参数错误请求，不修改业务数据。

```sh
curl 'http://127.0.0.1:5173/api/orders/orders?limit=10'
curl 'http://127.0.0.1:5173/api/orders/orders?limit=0'
npm test
```

## 指标口径

- HTTP 计数、总耗时、直方图来自 http_server_requests_seconds。按请求方法和 URI 模板合并，排除 Swagger、探针及采集器自身。未匹配路由的请求不统计。
- 每个采样间隔计算计数器增量。QPS 使用最近间隔增量除以间隔秒数。平均延迟使用总耗时增量除以请求量。错误率为 5xx / 总请求量，4xx 独立计数。
- P95、P99 在选中窗口合并各桶，再查达到目标比例的最小桶上界。超过 30 秒的分位显示为 > 30 s。图表无延迟样本时留空。
- process_cpu_usage 为进程 CPU 占比。jvm_memory_used_bytes 只汇总 heap，单位 MiB。jvm_threads_live_threads 为存活线程。HikariCP 展示活跃连接、连接池上限和等待连接的线程数。
- 在线表示最近一次指标采集成功，不代表所有业务依赖健康。首次采集、服务重启或采集中断后的首个样本仅建立基线，缺口期间的请求可能未计入。暂停只停止页面刷新。当前每服务单实例，未配置告警和高可用存储。

## Redis 和 MySQL

[Redis](http://127.0.0.1:9090/#redis) 和 [MySQL](http://127.0.0.1:9090/#mysql) 与 API 共用时间窗口、暂停按钮和历史接口。Compose 还需连接 commerce-lab-experiments_default 网络。在 ecommerce-lab 目录可执行 `docker compose -f compose.lab.yaml up -d --wait inventory-mysql redis`。

默认使用实验环境的 redis:6379（无认证）和 inventory-mysql:3306（inventory 实验账号）。本机 Node 模式默认连接 127.0.0.1，需先[映射本机端口](../ecommerce-lab/docs/learning-map.md#单独运行-mysql-和-redis)。可通过 REDIS_HOST、REDIS_PORT、REDIS_USER、REDIS_PASSWORD 及对应的 MYSQL_* 环境变量覆盖。Compose 可在本目录 .env 设置，本机运行可用 `node --env-file=.env server.mjs`。其他环境建议使用专用监控账号。

- Redis INFO 提供连接、阻塞、已用及常驻内存、命令、过期和淘汰计数。键命中率为命中增量除以命中与未命中增量之和。
- MySQL SHOW GLOBAL STATUS 提供连接、运行线程、行锁等待、Queries 和 Slow_queries。InnoDB 缓冲池命中率估算为 1 减去物理读增量与逻辑读请求增量之比。
- 指标覆盖整个实例，包括监控连接和查询。速率按实际间隔计算。首个样本、采集中断后及计数器回退时不计算增量。没有访问时命中率为空。升级前的历史记录没有数据库指标。

## 超时诊断

进入 API 性能，选择服务和接口（例如商品、GET /products/page）。查看最新执行数、窗口并发峰值、每次调用的平均耗时和超时次数。曲线展示每个采样区间的均值和采样时点的并发数。暂停后可沿时间轴检查峰值。峰值由 5 秒采样得出，短暂尖峰可能漏采。

- 获取数据库连接统计 Hikari getConnection，包括失败与等待。结合服务级等待数、Tomcat 忙碌线程和 MySQL 运行线程判断拥塞。连接超时表明未及时拿到连接，池满、慢 SQL 和数据库不可达都可能引发它。
- COUNT、分页、其他 SQL 计时覆盖 JDBC PreparedStatement 的 execute 系列调用，包括驱动和网络等待。结果映射、事务收尾及其他 MVC 工作计入应用处理。人工延迟及响应体写出分别计时，写出从 Spring 处理响应体持续至 MVC 完成。
- commerce_stage_active 为当前阶段调用数。commerce_stage_seconds_count 和 sum 按方法、路由模板、阶段和结果分组。计时仅覆盖同步 MVC 请求。每个阶段独立结算，一次请求可以调用多次 SQL，各平均值不能直接相加。未接入分段指标的历史样本无法回填。
- 超时列记录 Hikari 获取连接超时、SQLTimeoutException 和 JDBC 调用中的 SocketTimeoutException。其他异常按发生阶段统计。HTTP I/O 异常单独提示，即使 HTTP 状态是 200 也可能发生。代理 504、浏览器超时及进入 MVC 前的排队需结合 Nginx 日志与客户端时间线判断。此视图用于聚合诊断，无法关联单个请求。
