# Commerce Lab · 后端服务

[项目首页](../README.md) · [服务与端口](#服务与端口) · [交易代码导读](#交易代码导读) · [订单故障恢复](#订单故障恢复) · [运行与验证](#运行与验证) · [实验接口](#实验接口) · [监控范围](#监控范围)

本目录的 [Maven 工程](pom.xml)包含六个 Spring Boot 服务、三个公共库和一个单体对照应用。商城使用 `/v2`，原商品、订单和库存实验保留在同名服务内，读写各自的表。下文命令从 `ecommerce-lab/` 执行。

## 服务与端口

[![商城请求路径、服务间依赖和各自的逻辑库](docs/diagrams/shop-architecture.svg)](docs/diagrams/shop-architecture.svg)

端口链接打开本机 Swagger UI。各服务的 OpenAPI JSON 位于 `/v3/api-docs`。下表使用 Compose 默认端口，演示脚本会动态分配端口。

| 模块 | Swagger | 关键入口 | 数据库 |
|---|---:|---|---|
| [catalog-service](catalog-service/src/main/java/lab/ecommerce/catalog/shop) | [8081](http://127.0.0.1:8081/swagger-ui.html) | 商品检索、规格报价、上下架、限时促销 | [`ec_catalog`](docs/shop-fields.md#catalog-service) |
| [order-service](order-service/src/main/java/lab/ecommerce/order/shop) | [8082](http://127.0.0.1:8082/swagger-ui.html) | 购物车、核价、下单、状态推进、售后、评价 | [`ec_order`](docs/shop-fields.md#order-service) |
| [inventory-service](inventory-service/src/main/java/lab/ecommerce/inventory/shop) | [8083](http://127.0.0.1:8083/swagger-ui.html) | 库存调整、预占、确认、释放、出库与回补 | [`ec_inventory`](docs/shop-fields.md#inventory-service) |
| [customer-service](customer-service/src/main/java/lab/ecommerce/customer) | [8084](http://127.0.0.1:8084/swagger-ui.html) | 注册、会话、顾客资料、收货地址、通知收件箱 | [`ec_customer`](docs/shop-fields.md#customer-service) |
| [payment-service](payment-service/src/main/java/lab/ecommerce/payment) | [8085](http://127.0.0.1:8085/swagger-ui.html) | 模拟支付、退款、流水查询、逐笔对账 | [`ec_payment`](docs/shop-fields.md#payment-service) |
| [fulfillment-service](fulfillment-service/src/main/java/lab/ecommerce/fulfillment) | [8086](http://127.0.0.1:8086/swagger-ui.html) | 创建履约单、登记运单、确认签收 | [`ec_fulfillment`](docs/shop-fields.md#fulfillment-service) |

**身份与访问范围**由 [Platform](commerce-core/src/main/java/lab/ecommerce/platform/Platform.java) 按路由划分。服务间的数据格式定义在 [Contracts](commerce-core/src/main/java/lab/ecommerce/platform/Contracts.java)，调用超时和错误映射见 [Peers](commerce-core/src/main/java/lab/ecommerce/platform/Peers.java)。

| 路径前缀 | 调用方 | 身份依据 |
|---|---|---|
| `/v2/shop/`、`/v2/auth/` | 访客 | 公开商品、已发布评价、注册与登录 |
| `/v2/me/` | 已登录买家 | `Authorization: Bearer <token>`，服务端根据会话识别顾客 |
| `/v2/admin/` | 运营人员 | `X-Admin-Key`，用于本地受信任环境 |
| `/v2/internal/` | 业务服务 | `X-Service-Key`，由后端发送，Nginx 不对外转发 |

## 交易代码导读

买家通过 `POST /v2/me/orders` 提交报价编号和幂等键。订单服务按顾客和幂等键识别重复请求，同一份报价只能生成一笔订单。

| 交易环节 | 代码入口 | 关键行为 |
|---|---|---|
| 结账报价 | [Checkout](order-service/src/main/java/lab/ecommerce/order/shop/Checkout.java) | 核验[地址归属](customer-service/src/main/java/lab/ecommerce/customer/AddressBook.java)和[商品价格](catalog-service/src/main/java/lab/ecommerce/catalog/shop/StoreCatalog.java)，计算折扣与运费。报价 5 分钟内有效。 |
| 订单落库 | [OrdersApi](order-service/src/main/java/lab/ecommerce/order/shop/OrdersApi.java) · [SalesLedger](order-service/src/main/java/lab/ecommerce/order/shop/SalesLedger.java) | 复核报价并去重，订单、明细和首条事件在同一事务中提交。 |
| 库存预占 | [StockApi](inventory-service/src/main/java/lab/ecommerce/inventory/shop/StockApi.java) · [StockReservation](inventory-service/src/main/java/lab/ecommerce/inventory/domain/StockReservation.java) | 按 SKU 排序后批量预占。任一行缺货则整笔回滚。 |
| 支付履约 | [PaymentApi](payment-service/src/main/java/lab/ecommerce/payment/PaymentApi.java) · [FulfillmentApi](fulfillment-service/src/main/java/lab/ecommerce/fulfillment/FulfillmentApi.java) | 收款后确认预占并创建履约单。登记运单后核销已占库存。 |
| 签收之后 | [Sale](order-service/src/main/java/lab/ecommerce/order/domain/sales/Sale.java) · [Reviews](order-service/src/main/java/lab/ecommerce/order/shop/Reviews.java) | 评价需审核。退货商品经确认可再次销售，先回补库存再退款。 |
| 站内通知 | [OrderNotifications](order-service/src/main/java/lab/ecommerce/order/shop/OrderNotifications.java) · [Inbox](customer-service/src/main/java/lab/ecommerce/customer/Inbox.java) | 后台投递订单事件，收件箱按订单号和事件版本去重。 |

## 订单故障恢复

[编排式 Saga](../README.md#saga-交易编排) 由 [OrderCoordinator](order-service/src/main/java/lab/ecommerce/order/shop/OrderCoordinator.java) 推进。每次状态变化由 [SalesLedger](order-service/src/main/java/lab/ecommerce/order/shop/SalesLedger.java) 在同一事务内更新 `sales_order` 并追加 `sales_event`。服务间 HTTP 调用在订单库事务之外执行。

1. **防止并发冲突**　状态更新同时校验原状态和版本号。付款和关单竞争同一个版本，只有未过期的待支付订单才能进入 `CHARGING`。
2. **恢复未完成步骤**　协调器默认每轮结束 3 秒后扫描到期订单，领取 30 秒的处理权。进程中断后，其他工作线程可以在处理权到期后接手。下游调用失败时，重试间隔从 2 秒逐步增加到最多 5 分钟。
3. **处理重复请求**　若下游已经提交而订单状态尚未更新，恢复后可能重复调用。[支付服务](payment-service/src/main/java/lab/ecommerce/payment/PaymentApi.java)按订单号识别重复收款，按售后单号识别重复退款。

**排查长时间未推进的订单**　先通过 `GET /v2/admin/orders/{id}` 查看当前状态和事件历史，再检查订单库中该订单的 `retry_at`、`attempts` 和 `last_error`。按下表核对下游单据和服务日志。修复依赖后，协调器会从当前步骤重试。

| 当前状态 | 核对内容 |
|---|---|
| `CHARGING` | 按订单号查询支付流水，确认模拟支付配置和服务连通性。 |
| `CONFIRMING`、`ALLOCATING` | 依次检查库存预占是否已确认、履约单是否已创建。 |
| `CANCELLING` | 检查库存释放流水。释放成功后订单才能转为已取消。 |
| `RESTOCKING`、`REFUNDING` | 核对退货回补流水，再按售后单号查询退款结果。 |

[状态机与恢复机制](docs/shop.md#一致性与恢复) · [接口与请求示例](docs/shop.md#主要接口) · [24 张业务表的字段字典](docs/shop-fields.md)

## 运行与验证

### 临时商城

准备 JDK 21+、Maven 3.9+、Python 3.9+ 和 Node.js 22.12+，执行 `./scripts/start_shop.sh`。终端会显示商城地址和临时运营密钥文件的位置。默认入口为 [本地商城](http://127.0.0.1:25173/shop)。停止后清空临时数据库。

### Docker Compose

使用 Docker Compose 和 Python 3。升级已有环境前先备份数据库和 `.env`。初始化脚本保留已有密码，补齐六个逻辑库、各自的账号及两把访问密钥。服务启动时由 Flyway 执行迁移。

```sh
docker compose -f compose.lab.yaml up -d --wait inventory-mysql
python3 scripts/setup_mysql.py
COMMERCE_MOCK_ENABLED=true docker compose up -d --build
(cd ../ecommerce-web && docker compose up -d --build)
```

打开 [商城](http://127.0.0.1:5173/shop)。全新 MySQL 库没有示例商品，先用 `.env` 的 `COMMERCE_ADMIN_KEY` 进入运营页，上架商品并为主仓增加库存。上述命令显式启用了模拟支付，默认配置关闭此功能。两把密钥都应留在本机，切勿提交到仓库。

- **数据库**　六个库共用 `inventory-mysql:3306` 和持久化卷。需要保留数据时不要使用 `docker compose down -v`。从旧 H2 升级时需自行迁移有效业务数据，初始化脚本不复制实验商品或订单。
- **端口**　如同时启用占用 8084 的库存实验网关，将 `CUSTOMER_PORT=18084` 写入 `.env`。更改宿主机映射后请使用实际端口打开 Swagger。
- **按需启动**　完成数据库初始化后，`docker compose up -d --build inventory-service` 可单独运行库存实验接口。商城调账还要调用商品服务校验 SKU。

[运费、支付时限与服务地址配置](docs/shop.md#mysql-84-持久化运行) · [上线前的限制](docs/shop.md#上线边界)

### 构建与回归

```sh
mvn package
python3 scripts/verify_shop.py
python3 scripts/verify_paging.py
```

[商城测试](scripts/verify_shop.py)启动六个临时 H2 应用，覆盖重复提交、并发抢购、支付服务停启和整单退货。[分页测试](scripts/verify_paging.py)验证原三服务的列表接口。如本机已有 `mysql:8.4` 镜像，可执行 `python3 scripts/verify_shop_mysql.py`，在一次性 MySQL 容器上复用商城测试。

<details>
<summary><strong>只运行原三服务的 JAR</strong></summary>

在三个终端分别执行以下命令。默认使用 MySQL，在宿主机运行时先按[本机端口配置](docs/learning-map.md#单独运行-mysql-和-redis)开放数据库回环端口。使用 H2 对照时为每条命令追加 `--spring.profiles.active=h2`，数据保存在当前目录的 `data/` 下。

```sh
java -jar catalog-service/target/catalog-service.jar
java -jar order-service/target/order-service.jar
java -jar inventory-service/target/inventory-service.jar
```

也可用 `mvn -pl inventory-service -am package` 只构建库存服务及其依赖。完整的商城流程需要六个服务。

</details>

## 实验接口

原管理台位于 [Web 首页](http://127.0.0.1:5173/)。下列三个资源保留列表、详情、新建、修改和删除能力，适合分别验证缓存、并发控制和故障切换。实验订单不会自动预占库存或发起支付。

| 服务 | 实验路径 | 实验表 |
|---|---|---|
| 商品 | `/products`、`/lab/products` | `products` |
| 订单 | `/orders`、`/lab/orders` | `orders`、`order_requests` |
| 库存 | `/inventory`、`/inventory/{productId}/deductions` | `stock`、`stock_deductions` |

### 用 Swagger 调用

打开上方服务表中对应的 Swagger 链接，展开接口并选择 **Try it out**。请在隔离测试环境执行。

1. 在商品服务调用 `POST /products`，提交 `{"name":"Coffee Beans","priceCents":3900}`，记录返回的商品 ID。
2. 在库存服务调用 `POST /inventory`，提交 `{"productId":1,"quantity":20}`，将 1 替换为实际 ID。再向 `POST /inventory/{productId}/deductions` 提交 `{"quantity":2}`，剩余可用量应为 18。相同幂等键和参数只扣一次，省略幂等键则每次成功请求都会扣减。
3. 在订单服务调用 `POST /orders`，提交 `{"userId":1,"productId":1,"quantity":2}`，同样替换商品 ID。状态应为 `PENDING`。需要在同库事务中下单和扣库存时，可使用[单体对照应用](monolith-baseline/README.md)。

### 分页和总数

三类资源都使用 `keyword` 和 `state` 过滤。以商品为例，列表和精确总数分两次查询，并发写入时两者可能短暂不一致。

| 请求 | 响应示例 | 行为 |
|---|---|---|
| `GET /products/page?page=1&size=20` | `{"items":[],"hasNext":false}` | 多取一条判断是否有下一页，支持 `sort` 与 `ascending`。 |
| `GET /products/count` | `{"total":0}` | 单独查询总数，替代旧版 `page.total`。 |

### 缓存与主备实验

三个实验服务将 HTTP、应用用例、领域模型和 JDBC 适配器分开。默认走数据库，普通写入与回读分别自动提交，并发修改可能影响回读结果。带幂等键的库存扣减和订单幂等实验使用事务。

| 配置或模块 | 作用 |
|---|---|
| [api-baseline](api-baseline) | 为实验接口注入默认 20 ms 延迟并采集请求指标。等待期间占用请求线程。设置 `LAB_API_DELAY_MS=0` 可关闭延迟。 |
| [detail-cache](detail-cache/README.md) · [缓存配置](compose.detail.yaml) | 为实验详情接口提供本地缓存、Redis、回源保护和失效重放。 |
| [HAProxy 配置](compose.ha.yaml) | 增加商品、订单、库存的备用 JVM 和主备入口。直连端口不会使用网关。 |

保持默认延迟、启动独立测试库和前端后，可运行 `node scripts/verify_web.mjs http://127.0.0.1:5173` 验证管理台的表单和请求。脚本会创建、修改并删除测试数据。

[实验架构图](docs/architecture.svg) · [架构与代码导读](docs/detail-architecture.md) · [商品详情读取](docs/product-detail-flow.md) · [主备与恢复手册](docs/detail-ha.md)

[旧模型与迁移](docs/domain-model.md) · [数据库对照实验](docs/database-experiments.md) · [实验报告汇总](scripts/detail-pairs/RESULTS.md) · [复现步骤](scripts/detail-pairs/README.md)

## 监控范围

六个服务通过 Spring Boot Actuator 和 Micrometer 导出指标，默认管理端口为 `9081–9086`。Compose 不将这些管理端口发布到宿主机，临时演示关闭管理端口。

[Sherlock IO](../sherlock-io/README.md) 默认采集商品、订单、库存三组实验接口。先启动数据库、Redis 和业务服务，再执行以下命令，打开 [本地监控看板](http://127.0.0.1:9090/)。

```sh
docker compose -f compose.lab.yaml up -d --wait inventory-mysql redis
(cd ../sherlock-io && docker compose up -d --build)
```
