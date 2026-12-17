# Commerce Lab 单体压测基线

[独立服务版](../README.md)在项目根目录提供商品、订单和库存三个独立部署模块。下文命令均在 `monolith-baseline/` 执行。

用一个限量商品贯穿高并发、高可用和大数据量实验。第一版提供商品详情、事务下单和订单历史。所有 API 实例共享同一个数据库，大量用户可以同时争抢同一个 SKU 的库存。

## 本地启动

需要 Java 21 或以上、Maven 3.9 和 Python 3.9 或以上。默认使用进程内 H2，适合本地开发和运行集成测试。服务退出后，默认库的数据会清空。

```sh
mvn test
mvn package
java -jar target/ecommerce-lab-0.1.0.jar --server.address=127.0.0.1
```

另开终端执行：

```sh
curl -fsS http://127.0.0.1:8080/health/ready
curl -fsS http://127.0.0.1:8080/products/1
curl -fsS -X POST http://127.0.0.1:8080/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 741028f5-8250-413d-8d58-527d1e14cf78' \
  -d '{"userId":1,"productId":1,"quantity":1}'
curl -fsS 'http://127.0.0.1:8080/users/1/orders?limit=20'
```

首次下单返回 201。相同幂等键和请求内容重试返回已有订单，状态码为 200。库存不足或换了请求内容却复用已提交的幂等键时返回 409。订单历史按订单 ID 倒序返回，使用末条记录的 `id` 作为下一页的 `before` 参数。

## 双 API 实例与 MySQL

需要 Docker Compose。在项目目录执行：

```sh
docker compose build api-a
docker compose up -d
curl -fsS http://127.0.0.1:8080/health/ready
```

HAProxy 每秒检查各 API 实例是否能访问数据库，将流量分给就绪实例。MySQL 数据保存在命名卷。实验账号、示例用户 ID 和本机端口仅供开发练习。

在压测期间另开终端执行 `docker compose stop api-a`，记录切换窗口内的失败请求与恢复耗时。随后执行 `docker compose start api-a`，确认其重新加入。应用实例退出时，客户端可以使用同一幂等键重试结果未知的订单。当前拓扑的单个 HAProxy 和 MySQL 仍是单点，适合验证应用层故障切换。数据库和入口的自动故障切换在后续高可用实验实现。

## 造数与压测

为同一个 MySQL 实例补充合成历史订单。建议先用 10 万确认磁盘和耗时，再逐步扩大至 100 万或 1,000 万。每批 1,000 条，任务可重跑，历史数据不会消耗当前库存。

```sh
docker compose run --rm --no-deps api-a \
  --spring.main.web-application-type=none --lab.seed.enabled=true --lab.seed.rows=100000
python3 scripts/load.py --mode history --clients 32 --seconds 20
python3 scripts/load.py --mode mixed --clients 64 --seconds 20
```

`--mode product` 测热门商品读取，`--mode history` 测热门用户的订单查询，`--mode buy` 让全部客户端竞争 SKU 1。脚本输出吞吐、状态码分布和延迟分位数。下单的 409 在库存耗尽时属于预期结果。比较两次写压测时，先记录初始库存并使用相同状态的测试环境，分别比较 201 成功吞吐与 409 拒绝吞吐。初始库存为 2,000，持续多轮写压测会使它耗尽。

MySQL 中可以直接检查索引和售卖结果：

```sql
EXPLAIN SELECT id, product_id, quantity, created_at
FROM purchase_orders
WHERE user_id = 1 AND id < 100000
ORDER BY id DESC LIMIT 20;

SELECT stock FROM products WHERE id = 1;
SELECT COUNT(*) AS orders, COALESCE(SUM(quantity), 0) AS sold
FROM purchase_orders
WHERE product_id = 1 AND request_id NOT LIKE '00000000-0000-5000-8000-%';
```

SKU 1 未补货时，剩余库存加实际售出量应等于 2,000。压测前后记录行数、并发客户端数、延迟分位数和异常数，便于后续改造复测。

## 后续实验

| 知识点 | 电商功能 | 验证方式 |
|---|---|---|
| Java 并发 | 给下单入口设置有界队列和并发上限，比较线程池和虚拟线程 | 逐步增加客户端，观测线程数、数据库连接等待和过载拒绝 |
| Redis 缓存 | 商品详情缓存、热点 SKU 回源合并、随机 TTL | 比较命中率、数据库读 QPS 和缓存失效瞬间的 P99 |
| Redis 原子操作与限流 | 秒杀入口限流、活动放行，进一步实现预扣与对账 | 重放重复请求和超时请求，检查配额、库存及回补 |
| MySQL 索引与事务 | 百万订单的执行计划、组合索引、锁竞争、隔离级别 | 对比扫描行数和 P99，复现阻塞与死锁，验证库存守恒 |
| 异步流程 | 订单待支付、超时关单、模拟支付回调、事务 Outbox | 并发触发支付和关单，重放消息并核对库存和订单状态 |
| 高可用 | Redis 主从切换、MySQL 高可用拓扑、入口冗余 | 注入故障并记录恢复时间、请求失败数和已提交订单完整性 |
