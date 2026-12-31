# 自营商城运行与交易设计

商城使用 `/v2`。原有 `/products`、`/orders`、`/inventory` 及 `/lab` 保持实验语义。旧数据缺少可核验的顾客、实付金额和预占凭证，启动时不会自动复制到商城。商城新表、约束和数据类型详见[六服务字段字典](shop-fields.md)。

## 五分钟体验

需要 JDK 21+、Maven 3.9+、Python 3.9+ 和 Node 22.12+。在仓库根目录启动。

```sh
./ecommerce-lab/scripts/start_shop.sh
```

脚本构建服务，必要时安装锁定的前端依赖，生成临时 H2 数据、随机密钥和六个商品。默认打开地址为 [本地商城](http://127.0.0.1:25173/shop)。如该端口被占用，使用终端打印的地址。也可指定 `SHOP_PORT=25174`。仅用于本机测试，请使用虚构数据。按 Ctrl+C 停止进程，临时目录及数据会清空。

1. 买家在“登录 / 注册”中注册。密码长度为 12 至 128 位。加购两个规格，在购物车新增中国境内地址，确认报价并提交。
2. 在“我的订单”模拟付款。订单进入待发货后，切换至“运营”，从终端提示的临时文件复制随机运营密钥。该文件仅当前系统用户可读写，停止演示后清除。展开订单，填写承运商代码及运单号，确认发货。
3. 返回“我的订单”确认收货。展开详情可提交评价，进入运营页可审核。点击昵称可查看站内通知。整单退货时，运营人员需要确认实物已收回且可二次销售，随后系统回补库存并退款。
4. 浏览器仅在页面内存中保存用户令牌和运营密钥。刷新后需重新登录。离开运营页面会清除该页面的密钥。开发环境关闭后所有会话失效。

## 服务和代码

| 应用 | 默认端口 | 数据库 | 主要职责 |
|---|---|---|---|
| [catalog-service](../catalog-service/src/main/java/lab/ecommerce/catalog/shop) | 8081 | ec_catalog | SPU、SKU、发布、调价、限时活动、关键词检索 |
| [order-service](../order-service/src/main/java/lab/ecommerce/order/shop) | 8082 | ec_order | 购物车、报价、销售订单、状态协调、售后、已购评价、通知发件箱 |
| [inventory-service](../inventory-service/src/main/java/lab/ecommerce/inventory/shop) | 8083 | ec_inventory | 分仓余额、库存调整、预占、库存流水 |
| [customer-service](../customer-service/src/main/java/lab/ecommerce/customer) | 8084 | ec_customer | 账户、会话、顾客资料、收货地址、站内信 |
| [payment-service](../payment-service/src/main/java/lab/ecommerce/payment) | 8085 | ec_payment | 模拟收款、退款、逐笔对账 |
| [fulfillment-service](../fulfillment-service/src/main/java/lab/ecommerce/fulfillment) | 8086 | ec_fulfillment | 履约单、包裹发运、签收 |
| [commerce-core](../commerce-core/src/main/java/lab/ecommerce/platform) | 库 | 无 | 服务间传输契约、身份检查、HTTP 超时、错误映射 |

每个 JVM 使用独立的库账号和 Flyway 版本历史。服务只在自己的库中开启事务。跨服务调用使用 HTTP，连接超时 2 秒，读超时 5 秒。管理端口默认 9081 至 9086，临时演示关闭管理端口。各服务的 OpenAPI 位于 `/v3/api-docs`，交互文档位于 `/swagger-ui.html`。

## 字段设计依据

不同平台对状态、精度、标识和业务边界有各自的定义。以下为本项目采用的映射，具体字段以迁移脚本为准。

- [Schema.org Product](https://schema.org/Product) 和 [commercetools 商品与变体](https://docs.commercetools.com/commerce/product-catalog-overview) 提供商品、品牌、描述、商品编码和变体的参考。SPU 保存公共信息，SKU 保存具体销售规格、条码、克重和人民币分价。品牌、类目和规格在本版为文本。
- [Schema.org PostalAddress](https://schema.org/PostalAddress) 作为国家、行政区、街道和邮编的参考，另加收件人和电话。订单与履约分别保存快照。
- [Shopify 库存状态](https://shopify.dev/docs/apps/build/inventory-management-apps/manage-quantities-states) 提供按地点区分库存的参考。本版把已预占和已确认未出库数量合计到 reserved，用预占单状态细分。
- [Shopify LineItem](https://shopify.dev/docs/api/admin-graphql/latest/objects/LineItem) 和 [Fulfillment](https://shopify.dev/docs/api/admin-graphql/latest/objects/Fulfillment) 用于区分订单行的价格快照、数量、折扣和交付信息。
- [Stripe PaymentIntent](https://docs.stripe.com/api/payment_intents/object) 和 [Refund](https://docs.stripe.com/api/refunds/object) 作为渠道标识、金额、币种和退款关联的参考。没有向 Stripe 或其他第三方发送交易。

## MySQL 8.4 持久化运行

以下命令从仓库根目录开始。升级已有实验环境前请备份各库及原 `.env`，检查 Compose 项目、端口和卷。启动应用会执行数据库迁移。全新 MySQL 商城无样例数据，可在运营页先上架，再调整主仓库存。

```sh
cd ecommerce-lab
docker compose -f compose.lab.yaml up -d --wait inventory-mysql
python3 scripts/setup_mysql.py
COMMERCE_MOCK_ENABLED=true docker compose up -d --build
cd ../ecommerce-web
docker compose up -d --build
```

使用 [商城入口](http://127.0.0.1:5173/shop)。初始化脚本会保留已有密码并补齐三个新库、账号和两把不同的随机密钥。运营使用 `ecommerce-lab/.env` 中的 `COMMERCE_ADMIN_KEY`，服务之间使用 `COMMERCE_SERVICE_KEY`。两把密钥都至少 32 个字符，禁止提交仓库或打入前端包。模拟支付默认关闭，只有本地测试才应启用。配置在再次执行 Compose 时仍须传入，或保存在本机的 `.env`。

| 配置 | 含义 |
|---|---|
| COMMERCE_MOCK_ENABLED | 订单和支付服务同时开启才能模拟支付和退款 |
| COMMERCE_PAYMENT_TTL_SECONDS | 默认 900 秒，允许 2 至 86400 秒 |
| COMMERCE_FREIGHT_CENTS | 每单运费，默认 0 |
| COMMERCE_FREIGHT_FREE_ABOVE | 按优惠后商品金额判断包邮，单位分，达到阈值即包邮 |
| CUSTOMER_PORT、INVENTORY_PORT、PAYMENT_PORT、FULFILLMENT_PORT | Compose 宿主机端口。库存实验网关占用 8084 时可用 CUSTOMER_PORT=18084 |
| COMMERCE_CATALOG_URL、COMMERCE_CUSTOMER_URL、COMMERCE_INVENTORY_URL、COMMERCE_PAYMENT_URL、COMMERCE_FULFILLMENT_URL | 独立进程的服务地址。Compose 使用 Docker 服务名，单机默认回环地址 |

## 主要接口

所有下列路径都以 `/v2` 开头。买家请求使用 `Authorization: Bearer <token>`，运营请求使用 `X-Admin-Key`。内部接口使用 `X-Service-Key`，不向买家开放。运营密钥只用于受信任的本地操作人员。

| 服务 | 接口 | 用途 |
|---|---|---|
| customer | POST /auth/register、/auth/login、/me/logout | 注册、登录、注销当前会话 |
| customer | GET /me/profile、GET/POST /me/addresses、DELETE /me/addresses/{id} | 顾客及地址管理 |
| customer | GET /me/inbox、PUT /me/inbox/{id}/read | 最近 100 条通知、标为已读 |
| catalog | POST /admin/products、PUT /admin/products/{id}/status、PUT /admin/skus/{id} | 多规格上架、状态修改、调价与启停，更新须携带版本 |
| catalog | GET /shop/products?q=&page=0、GET /shop/products/{id}、POST /shop/skus | 商品、搜索、按规格批量核价 |
| catalog | POST /admin/campaigns、GET /admin/campaigns?skuId=、DELETE /admin/campaigns/{id} | 限时价，时间窗左闭右开，不允许同一规格的活动重叠 |
| inventory | POST /admin/stock、GET /admin/stock/{sku}?warehouse=MAIN、GET /admin/stock/{sku}/movements | 按 SKU 和仓库增减库存、查看余额及最近 100 笔流水 |
| order | GET /me/cart、PUT/DELETE /me/cart/{sku} | 设置件数与勾选状态、移除 |
| order | POST /me/quotes、POST /me/orders、GET /me/orders、GET /me/orders/{id} | 试算、提交、列表、明细与历史 |
| order | POST /me/orders/{id}/cancel、/mock-pay、/receive、/returns | 取消、模拟付款、收货、申请整单退货 |
| order | GET /admin/orders、GET /admin/orders/{id}、POST /admin/orders/{id}/ship、/inspection | 查看、发货、退货验收 |
| order | POST /me/orders/{id}/reviews/{sku}、PUT /admin/reviews/{id}、GET /shop/reviews/{product} | 已购评价、审核、匿名展示 |
| fulfillment | GET /admin/fulfillments/{order} | 查履约行、收件快照、运单 |
| payment | GET /admin/payments/{order}、GET /admin/payments/{order}/refunds、POST /admin/reconciliations | 交易流水、退款、提交单条渠道账单进行比对 |

库存调整和订单提交要求 `Idempotency-Key`，由 8–64 个小写字母、数字或短横线组成。相同标识与不同参数冲突返回 409。订单双重防重依赖顾客和请求标识联合唯一、报价标识唯一。提交的返回值可能是处理中或缺货拒绝，客户端要检查 `order.status` 并按订单号刷新。收款、发货和退款各有自己的业务唯一键。

直接购买时提交 `{"addressId":"…","items":[{"skuId":"…","quantity":2}]}` 到报价接口。省略 items 则按勾选的购物车行报价。用返回的 quoteId 提交 `{"quoteId":"…","note":"…"}`。报价五分钟内有效，提交前复核地址归属、可售状态、单价、促销、购物车行版本、运费。客户端传入的价格和用户 ID 不参与结算。完整调用样例见[可执行回归脚本](../scripts/verify_shop.py)。

## 一致性与恢复

```mermaid
flowchart TD
    RESERVING -->|缺货| REJECTED
    RESERVING --> PENDING_PAYMENT
    PENDING_PAYMENT -->|取消或超时| CANCELLING --> CANCELLED
    PENDING_PAYMENT --> CHARGING --> CONFIRMING --> ALLOCATING --> PAID
    PAID --> DISPATCHING --> DEDUCTING --> SHIPPED
    DISPATCHING -->|运单冲突| PAID
    SHIPPED --> RECEIVING --> COMPLETED
    COMPLETED --> RETURN_REQUESTED
    RETURN_REQUESTED -->|拒绝| COMPLETED
    RETURN_REQUESTED -->|已验收可售| RESTOCKING --> REFUNDING --> REFUNDED
```

- [订单领域模型](../order-service/src/main/java/lab/ecommerce/order/domain/sales/Sale.java)约束合法转换。更新用原状态和版本进行比较。过期关单与支付竞争同一版本，只有进入 CHARGING 的订单才能请求扣款。超时释放由订单侧发起，库存侧不会独立释放仍在支付中的预占。
- [协调器](../order-service/src/main/java/lab/ecommerce/order/shop/OrderCoordinator.java)按持久化状态逐步推进。[本地事务](../order-service/src/main/java/lab/ecommerce/order/shop/SalesLedger.java)同时写入新状态和历史，再由下一步发起 HTTP 调用。工作者领取 30 秒租约。故障后按 2 秒至 5 分钟退避。跨服务操作可能重复投递，依赖业务键去重。持续失败时查看订单的 attempts、lastError 和各服务日志，修复下游后自动重试。
- [库存事务](../inventory-service/src/main/java/lab/ecommerce/inventory/shop/StockApi.java)按 SKU 排序并在同一事务内预占多行。预占将可售转入已占，付款只确认，出库只减已占。取消恢复可售，签收后整单退货经确认可售才回补。失败不留下半笔预占。
- [通知发件箱](../order-service/src/main/java/lab/ecommerce/order/shop/OrderNotifications.java)扫描 sales_event，顾客收件箱按订单与事件版本去重。通知失败不回滚订单。商城事件和 detail-cache 的失效事件互相独立。设计参考 [Saga](https://docs.aws.amazon.com/zh_cn/prescriptive-guidance/latest/cloud-design-patterns/saga.html) 与 [事务发件箱](https://docs.aws.amazon.com/zh_cn/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html)。

## 验证

从 `ecommerce-lab` 执行。H2 与 MySQL 两组集成验证使用随机回环端口，临时测试库会在结束时清理。MySQL 验证依赖本机预先存在的 `mysql:8.4` 镜像。前端构建需先在 ecommerce-web 中安装依赖。

```sh
mvn package
python3 scripts/verify_shop.py
python3 scripts/verify_shop_mysql.py
python3 scripts/verify_paging.py
(cd ../ecommerce-web && npm run build)
```

测试包含跨用户隔离、失效会话、促销时间窗、旧报价拒绝、多 SKU 回滚、重复请求、并发抢库存、超时释放、停启支付服务、逐笔对账、发货、签收、退货退款、已购评价和消息投递。

## 上线边界

当前交付适合自营实物电商的开发和集成验证。仅支持中国境内、人民币、单订单单仓单运单、整单退货。各仓可独立存货，结账默认选择 MAIN。尚未接真实收款退款渠道、物流商、短信、税务开票或多商家分账。当前不会自动导入旧商品和库存。

不得把现有实验接口、Swagger、管理端口和运营密钥直接开放到公网。生产部署前需隔离实验路由和库，接入组织身份与角色授权、密钥管理、加密传输、敏感字段保护和保留策略、登录风控、限流与操作审计。实际支付还需要渠道签名校验、主动查单、延迟回调处理和真实账单对账。需另行验证备份恢复、容量、重试积压告警及高可用。Compose 默认六个逻辑库仍共享同一 MySQL 实例。
