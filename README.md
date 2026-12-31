<h1 align="center">Commerce Lab</h1>

<p align="center"><strong>自营电商平台与性能实验室</strong>　·　React　/　Spring Boot　/　MySQL</p>

<p align="center">
  <a href="#系统架构">系统架构</a> ·
  <a href="#节点职责">节点职责</a> ·
  <a href="#交易流程">交易流程</a> ·
  <a href="#saga-交易编排">Saga 交易编排</a> ·
  <a href="#快速启动">快速启动</a> ·
  <a href="#性能实验">性能实验</a> ·
  <a href="#构建与测试">构建与测试</a>
</p>

## 系统架构

浏览器通过同源代理访问顾客、订单、商品和库存四个服务。**订单服务**协调交易，调用支付服务收款或退款，调用履约服务发货和签收。订单状态变更后，后台任务将通知送到顾客的站内信。

[![商城架构图。Web 代理连接四个服务，订单服务调用其他五个服务，库存调整时向商品服务校验 SKU。每个服务下方标有对应的逻辑库。](ecommerce-lab/docs/diagrams/shop-architecture.svg)](ecommerce-lab/docs/diagrams/shop-architecture.svg)

[放大架构图](ecommerce-lab/docs/diagrams/shop-architecture.svg) · [后端与接口](ecommerce-lab/README.md) · [前端与代理](ecommerce-web/README.md) · [领域字段字典](ecommerce-lab/docs/shop-fields.md)

## 节点职责

### 入口与数据

| 节点 | 负责什么 |
|---|---|
| [买家商城](ecommerce-web/src/shop/Shop.jsx) | 浏览商品、选择规格、管理购物车和地址，提交订单、确认收货、申请退货，查看通知。 |
| [运营工作台](ecommerce-web/src/shop/Operations.jsx) | 上下架商品、设置限时价、调整主仓库存，录入运单，验收退货并审核评价。 |
| [Vite](ecommerce-web/vite.config.js) · [Nginx](ecommerce-web/nginx.conf) | 开发环境用 Vite，容器环境用 Nginx。按 `/api/<路由名>` 选择后端，去掉代理前缀后转发。 |
| [commerce-core](ecommerce-lab/commerce-core/src/main/java/lab/ecommerce/platform) | 六个应用共用的 Java 库，定义服务间的数据格式、身份校验、HTTP 超时与错误映射。 |
| [MySQL](ecommerce-lab/scripts/setup_mysql.py) · [Flyway](ecommerce-lab/docs/shop-fields.md) | Compose 共用一个 MySQL 实例。每个服务有独立的逻辑库、账号和迁移记录，只写自己的数据。 |

### 六个业务服务

点击服务名查看实现，点击库名查看表结构。端口为 Compose 默认值，临时演示会为服务分配随机端口。

| 服务名称 | 端口 | 核心职责 | 数据归属 |
|---|---:|---|---|
| [顾客](ecommerce-lab/customer-service/src/main/java/lab/ecommerce/customer) | 8084 | 管理账号和会话，核验地址归属，接收订单通知并去重。 | [`ec_customer`](ecommerce-lab/docs/shop-fields.md#customer-service) |
| [商品](ecommerce-lab/catalog-service/src/main/java/lab/ecommerce/catalog/shop) | 8081 | 管理商品（SPU）和规格（SKU），按上架状态和促销规则报价。 | [`ec_catalog`](ecommerce-lab/docs/shop-fields.md#catalog-service) |
| [订单](ecommerce-lab/order-service/src/main/java/lab/ecommerce/order/shop) | 8082 | 管理购物车与结账，保存订单快照，协调交易、售后和评价。 | [`ec_order`](ecommerce-lab/docs/shop-fields.md#order-service) |
| [库存](ecommerce-lab/inventory-service/src/main/java/lab/ecommerce/inventory/shop) | 8083 | 分仓预占、释放和扣减库存，记录流水，调账前向商品服务核验 SKU。 | [`ec_inventory`](ecommerce-lab/docs/shop-fields.md#inventory-service) |
| [支付](ecommerce-lab/payment-service/src/main/java/lab/ecommerce/payment) | 8085 | 处理模拟收款和退款，防止重复收款或超额退款，逐笔对账。 | [`ec_payment`](ecommerce-lab/docs/shop-fields.md#payment-service) |
| [履约](ecommerce-lab/fulfillment-service/src/main/java/lab/ecommerce/fulfillment) | 8086 | 根据订单行和地址快照生成履约单，登记运单与发货、签收时间。 | [`ec_fulfillment`](ecommerce-lab/docs/shop-fields.md#fulfillment-service) |

## 交易流程

**买家一次购买 2 件，什么时候扣库存？** 假设主仓原有 10 件，期间没有其他库存变动。可售量在预占时减少，实物量在发货出库时减少。

| 步骤 | 节点之间发生了什么 | 可售 | 已占 | 在库 |
|---|---|---:|---:|---:|
| 确认报价 | 订单服务核验地址，向商品服务取价，再按优惠后的金额计算运费。 | 10 | 0 | 10 |
| 提交订单 | 订单服务复核报价，库存服务一次预占所有订单行。 | 8 | 2 | 10 |
| 模拟付款 | 支付服务记账，库存服务确认预占，履约服务建单。 | 8 | 2 | 10 |
| 发货出库 | 履约服务记录运单，库存服务核销已占数量。 | 8 | 0 | 8 |
| 确认收货 | 履约服务确认签收，订单完成，买家可以评价。 | 8 | 0 | 8 |
| 整单退货 | 运营确认退货商品可再次销售，库存服务回补 2 件，支付服务退款。 | 10 | 0 | 10 |

## Saga 交易编排

**支付服务暂时不可用，要把预占的 2 件商品放回去吗？** 这取决于订单是否已经开始付款。付款请求可能已成功记账，只是响应丢失。此时释放库存会让其他买家买走已付款的商品。

商城采用**编排式 Saga**。每个服务在自己的数据库里提交本地事务。[订单协调器](ecommerce-lab/order-service/src/main/java/lab/ecommerce/order/shop/OrderCoordinator.java)读取已保存的订单状态，决定继续下一步、重试当前操作，还是发起补偿。

| 场景 | 订单与库存如何处理 |
|---|---|
| 多件商品中有一件缺货 | 库存服务回滚整笔预占，订单进入 `REJECTED`。其他商品也不会被占用。 |
| 付款前取消或超时 | 订单进入 `CANCELLING`，释放预占后转为 `CANCELLED`。可售量恢复到 10 件。 |
| 付款中断或响应丢失 | 保持 `CHARGING`，保留 2 件预占。按原订单号重试，支付服务识别已记账的请求。 |
| 收款成功，履约服务暂时离线 | 订单停在 `ALLOCATING`，恢复后重试创建履约单。成功后进入 `PAID`，无需再次扣款。 |

[站内信任务](ecommerce-lab/order-service/src/main/java/lab/ecommerce/order/shop/OrderNotifications.java)独立投递订单通知。顾客收件箱按订单号和事件版本去重，通知延迟不会阻塞交易。

[完整状态图](ecommerce-lab/docs/shop.md#一致性与恢复) · [故障恢复与排查](ecommerce-lab/README.md#订单故障恢复) · [接口清单](ecommerce-lab/docs/shop.md#主要接口) · [可执行的交易示例](ecommerce-lab/scripts/verify_shop.py)

> **适用范围**　当前支持境内配送、人民币计价、单仓单运单和整单退货。支付和退款使用模拟渠道，物流由运营人员录入。接入真实渠道前请阅读[上线边界](ecommerce-lab/docs/shop.md#上线边界)。

## 快速启动

准备 **JDK 21+、Maven 3.9+、Python 3.9+、Node.js 22.12+**。在仓库根目录执行以下命令，脚本会构建服务、准备六件样例商品并启动前端。

```sh
./ecommerce-lab/scripts/start_shop.sh
```

打开[本地商城](http://127.0.0.1:25173/shop)。端口被占用时，以终端显示的地址为准。

1. **买家下单**　注册后选择商品规格，加入购物车，填写地址并确认报价。在「我的订单」中模拟付款。
2. **运营发货**　进入「运营」，从终端提示的临时文件复制运营密钥，找到待发货订单并填写承运商代码和运单号。
3. **买家签收**　返回「我的订单」确认收货。展开详情可评价商品，也可以申请整单退货。

> **演示环境**使用临时 H2 数据库和模拟支付。按 `Ctrl+C` 停止后，演示数据与密钥一并清除。需要保留数据时，请按 [MySQL 部署说明](ecommerce-lab/docs/shop.md#mysql-84-持久化运行)启动。

## 性能实验

同一个仓库也保留了三服务实验环境。商城与实验使用不同的业务表，方便单独验证缓存、并发扣减和主备切换。

| 入口 | 接口 | 创建订单后的行为 |
|---|---|---|
| 商城 `/shop` | `/v2/…` | 服务端核价、预占库存，继续处理支付与履约。 |
| [实验管理台](ecommerce-web/README.md#实验管理台) `/` | `/products`、`/orders`、`/inventory` | 只保存一条待处理订单，库存扣减需单独调用。 |

| 实验节点 | 用途 |
|---|---|
| [LoadLab Web](loadlab-web/README.md) · [Go 压测引擎](loadlab-api/README.md) | 在控制台配置并发和速率，由引擎向授权的本地目标发压，记录状态码和延迟分位数。 |
| [Sherlock IO](sherlock-io/README.md) | 采集商品、订单、库存三个服务的 Actuator 指标，使用 SQLite 保存最近 24 小时的样本。 |
| [detail-cache](ecommerce-lab/detail-cache/README.md) | 选配 Caffeine 本地缓存与 Redis 共享缓存，合并同键请求，限制回源并重放失效事件。 |
| [HAProxy](ecommerce-lab/deploy/detail-haproxy.cfg) | 为商品、订单、库存三个入口探测主备实例，主实例不可用时将新请求切到备用实例。 |
| [api-baseline](ecommerce-lab/api-baseline) · [单体基线](ecommerce-lab/monolith-baseline/README.md) | 前者为实验接口注入可控延迟并采集指标，后者用于对照单库事务下单和并发扣减。 |

<details>
<summary><strong>部署和请求路径</strong>　查看缓存读写、失效重放与主备切换</summary>

[![三个实验服务的部署图，包括可选的 Redis 和 HAProxy](ecommerce-lab/docs/diagrams/architecture.svg)](ecommerce-lab/docs/diagrams/architecture.svg)

默认配置直接访问数据库。实验接口默认增加 20 ms 延迟，比较缓存前后性能时可设置 `LAB_API_DELAY_MS=0`。使用隔离的 Redis DB 2，按[运行与恢复手册](ecommerce-lab/docs/detail-ha.md)启用附加组件。

- **[详情读取](ecommerce-lab/docs/diagrams/flow.svg)**　同一 JVM 内合并同键请求，跨实例通过 Redis 租约和二次检查减少重复查询。回源许可耗尽时返回 503。[逐步跟读 GET](ecommerce-lab/docs/product-detail-flow.md)
- **[写入与失效](ecommerce-lab/docs/diagrams/write-flow.svg)**　业务写入与失效事件在同一事务提交，失败的通知由后台重放。其他实例短时间内仍可能读到旧值。[查看实现](ecommerce-lab/detail-cache/src/main/java/lab/ecommerce/detail/TransactionalWrites.java)
- **[主备切换](ecommerce-lab/docs/diagrams/ha-flow.svg)**　经 `18091 / 18092 / 18093` 访问网关。连续两次探测失败后摘除，连续两次成功后恢复。直连端口绕过网关，网关不会自动重放写请求。[部署边界](ecommerce-lab/docs/detail-architecture.md#部署视图)

</details>

<details>
<summary><strong>历史实验结果</strong>　128 个请求同时读取冷门商品，需要查几次数据库？</summary>

在五轮冷键实验中，加入 Redis 租约和二次检查后，累计查库从 **212 次降至 5 次**。以下是 macOS 单机、模拟数据、真实 HTTP 和 MySQL / Redis 的历史只读实验，不能用来推算商城的生产容量。

| 商品详情实验 | 控制条件 | 实测变化 |
|---|---|---|
| [增加进程内缓存](ecommerce-lab/catalog-service/performance-test/D8-vs-D9.md) | 1,000 个热点商品，64 并发，预热后各测 3 秒 | 成功 QPS 18,110 → 46,813，P95 6 → 2 ms |
| [增加同键互斥](ecommerce-lab/catalog-service/performance-test/D5-vs-D6.md) | 5 轮，每轮 128 个请求同时读一个冷键 | 累计查库 212 → 5 次 |
| [主进程退出](ecommerce-lab/catalog-service/performance-test/failover.md) | 两个 JVM，目标 1,000 RPS，每组 9 秒 | 失败请求 6,000 / 8,950 → 50 / 9,000 |

最后一组使用[自编 Go 代理](ecommerce-lab/scripts/detail-pairs/switch.go)，每种配置只测一次。当前 HAProxy 的切换性能需要单独测量。

从仓库根目录离线校验 378 条历史记录，不会重新发压。

```sh
(cd ecommerce-lab/scripts/detail-pairs && python3 validate.py && python3 integrity.py)
```

[三服务实验总表](ecommerce-lab/scripts/detail-pairs/RESULTS.md) · [实验方法与复现步骤](ecommerce-lab/scripts/detail-pairs/README.md)

</details>

## 构建与测试

从仓库根目录执行。两组商城集成测试使用独立的临时数据库和随机回环端口，覆盖身份隔离、过期报价、并发下单、故障恢复与退货退款。

```sh
(cd ecommerce-lab && mvn package)
(cd ecommerce-web && npm ci && npm run build)
python3 ecommerce-lab/scripts/verify_shop.py
```

**如何验证 Saga 恢复？** [回归脚本](ecommerce-lab/scripts/verify_shop.py)会主动停止临时支付服务，发起模拟付款并检查订单停在 `CHARGING`。随后脚本重启支付服务，等待订单自动推进到 `PAID`，再核对付款金额、预占库存和履约明细。

可选的 [MySQL 集成测试](ecommerce-lab/scripts/verify_shop_mysql.py)需要 Docker 及本机已有的 `mysql:8.4` 镜像。

```sh
python3 ecommerce-lab/scripts/verify_shop_mysql.py
```

<details>
<summary><strong>实验工具构建与专项验证</strong></summary>

使用 Go 1.22+、Node.js 24，从仓库根目录执行。

```sh
(cd loadlab-api && go test -race ./...)
(cd loadlab-web && npm ci && npm run build)
(cd sherlock-io && npm ci && npm test)
```

| 验证脚本 | 检查目标 |
|---|---|
| [verify_paging.py](ecommerce-lab/scripts/verify_paging.py) | 三服务分页、筛选与总数 |
| [verify_detail.py](ecommerce-lab/scripts/verify_detail.py) | 冷键并发、Redis 不可用与恢复 |
| [verify_detail_gateway.py](ecommerce-lab/scripts/verify_detail_gateway.py) | 三个入口的主备路由与回切 |
| [verify_detail_recovery.py](ecommerce-lab/scripts/verify_detail_recovery.py) | 跨进程缓存失效、重启后重放 Outbox |

</details>

---

仅对获授权的隔离环境发压。提交性能结果时请附运行配置、负载、原始样本、错误率和延迟分位数。仓库暂未指定开源许可证。

[提交问题](https://github.com/huazaizaiii/commerce-lab/issues) · [维护者](https://github.com/huazaizaiii) · [返回系统架构](#系统架构)
