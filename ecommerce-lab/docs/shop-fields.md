# 商城领域字段字典

本表对应六个服务的 24 张商城业务表，共 212 个字段，按 MySQL 8.4 最终结构列示。原实验接口另见[旧模型](domain-model.md)。业务规则和来源见[商城运行说明](shop.md)。

接口采用小驼峰，数据库采用下划线命名。所有金额均以人民币分存储，时间均为 UTC Unix 毫秒。UUID 用标准小写文本。非空仅表示数据库约束，服务端自动生成的字段不应由客户端提交。H2 的报价快照为 TEXT。

订单地址快照包含 addressId、customerId、recipient、phone、countryCode、province、city、district、street、postalCode、isDefault 和 createdAt。报价快照的 Java 定义见 [Sale.Quote](../order-service/src/main/java/lab/ecommerce/order/domain/sales/Sale.java)。

## customer-service

### 顾客 · [`customer`](../customer-service/src/main/resources/db/migration/V1__customers.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `customer_id` | CHAR(36) | 否 | 顾客标识 |
| `email` | VARCHAR(254) | 否 | 登录邮箱，去首尾空格并转小写，唯一 |
| `display_name` | VARCHAR(80) | 否 | 展示昵称 |
| `member_level` | VARCHAR(16) | 否 | 会员级别，初始 STANDARD |
| `status` | VARCHAR(16) | 否 | 账户状态，ACTIVE 才能建立或使用会话 |
| `locale` | VARCHAR(16) | 否 | 语言区域，默认 zh-CN |
| `password_hash` | CHAR(64) | 否 | PBKDF2-HMAC-SHA256 派生结果，600000 次，十六进制 |
| `salt` | CHAR(32) | 否 | 每人独立随机 16 字节盐的十六进制 |
| `created_at` | BIGINT | 否 | 注册时间 |
| `updated_at` | BIGINT | 否 | 最后变更时间 |

### 登录会话 · [`customer_session`](../customer-service/src/main/resources/db/migration/V1__customers.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `token_hash` | CHAR(64) | 否 | 随机令牌的 SHA-256 摘要，原令牌只在签发时返回 |
| `customer_id` | CHAR(36) | 否 | 顾客标识 |
| `created_at` | BIGINT | 否 | 会话签发时间 |
| `expires_at` | BIGINT | 否 | 失效时间，默认 24 小时 |

### 收货地址 · [`delivery_address`](../customer-service/src/main/resources/db/migration/V1__customers.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `address_id` | CHAR(36) | 否 | 地址标识 |
| `customer_id` | CHAR(36) | 否 | 地址所属顾客 |
| `recipient` | VARCHAR(80) | 否 | 收件人 |
| `phone` | VARCHAR(20) | 否 | 7–15 位数字，可带前导加号 |
| `country_code` | CHAR(2) | 否 | 国家代码，当前仅 CN |
| `province` | VARCHAR(80) | 否 | 省份或直辖市 |
| `city` | VARCHAR(80) | 否 | 城市 |
| `district` | VARCHAR(80) | 否 | 区县 |
| `street` | VARCHAR(240) | 否 | 街道和门牌号 |
| `postal_code` | VARCHAR(16) | 否 | 邮编，未填写时为空串 |
| `is_default` | BOOLEAN | 否 | 默认地址标记，同一顾客至多一条默认记录 |
| `created_at` | BIGINT | 否 | 创建时间 |

### 站内通知 · [`inbox_message`](../customer-service/src/main/resources/db/migration/V2__inbox.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `message_id` | CHAR(36) | 否 | 消息标识 |
| `customer_id` | CHAR(36) | 否 | 收件顾客 |
| `order_id` | CHAR(36) | 否 | 所属订单 |
| `event_version` | BIGINT | 否 | 订单事件版本，与订单号联合去重 |
| `event_type` | VARCHAR(24) | 否 | 触发消息的订单状态 |
| `subject` | VARCHAR(80) | 否 | 通知标题 |
| `occurred_at` | BIGINT | 否 | 业务事件发生时间 |
| `created_at` | BIGINT | 否 | 消息入库时间 |
| `read_at` | BIGINT | 是 | 首次已读时间 |

## catalog-service

### 商品 SPU · [`shop_product`](../catalog-service/src/main/resources/db/migration/V4__shop.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `product_id` | CHAR(36) | 否 | 商品标识 |
| `spu_code` | VARCHAR(48) | 否 | 唯一业务编码 |
| `title` | VARCHAR(160) | 否 | 商品名称 |
| `description` | VARCHAR(2000) | 否 | 商品描述 |
| `brand` | VARCHAR(80) | 否 | 品牌显示名称 |
| `category` | VARCHAR(120) | 否 | 类目名称或路径 |
| `image_url` | VARCHAR(500) | 否 | HTTPS 主图地址，可留空串 |
| `status` | VARCHAR(16) | 否 | DRAFT、ACTIVE、ARCHIVED |
| `version` | BIGINT | 否 | 修改状态的乐观锁，从 0 开始 |
| `created_at` | BIGINT | 否 | 创建时间 |
| `updated_at` | BIGINT | 否 | 最后变更时间 |

### 可售规格 SKU · [`shop_sku`](../catalog-service/src/main/resources/db/migration/V4__shop.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `sku_id` | CHAR(36) | 否 | 规格标识，库存和订单引用 |
| `product_id` | CHAR(36) | 否 | 所属商品 |
| `sku_code` | VARCHAR(48) | 否 | 全局唯一规格编码 |
| `variant` | VARCHAR(160) | 否 | 规格描述，同一 SPU 内唯一 |
| `barcode` | VARCHAR(48) | 是 | 商品条码，按字符串保留前导零 |
| `weight_grams` | INT | 否 | 单件重量，克 |
| `currency` | CHAR(3) | 否 | 币种代码 CNY |
| `list_price_cents` | BIGINT | 否 | 单件标价 |
| `unit_price_cents` | BIGINT | 否 | 单件基础售价，正数且不高于标价 |
| `active` | BOOLEAN | 否 | 是否可售，还需检查所属商品状态 |
| `version` | BIGINT | 否 | 调价和启停的乐观锁 |
| `created_at` | BIGINT | 否 | 创建时间 |
| `updated_at` | BIGINT | 否 | 最后变更时间 |

### 限时促销 · [`sku_campaign`](../catalog-service/src/main/resources/db/migration/V5__campaign.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `campaign_id` | CHAR(36) | 否 | 活动标识 |
| `sku_id` | CHAR(36) | 否 | 参与规格 |
| `campaign_code` | VARCHAR(48) | 否 | 活动唯一编码 |
| `title` | VARCHAR(100) | 否 | 活动名称 |
| `promo_price_cents` | BIGINT | 否 | 单件促销价，低于基础价时生效 |
| `starts_at` | BIGINT | 否 | 开始时间，含 |
| `ends_at` | BIGINT | 否 | 结束时间，不含 |
| `created_at` | BIGINT | 否 | 创建时间 |
| `cancelled_at` | BIGINT | 是 | 撤销时间，撤销后不再参与核价 |

## inventory-service

### 分仓库存 · [`sku_stock`](../inventory-service/src/main/resources/db/migration/V4__stock_ledger.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `sku_id` | CHAR(36) | 否 | 规格标识，与仓库编码联合主键 |
| `warehouse_code` | VARCHAR(48) | 否 | 仓库编码，默认 MAIN |
| `available` | INT | 否 | 可售件数，已排除预占 |
| `reserved` | INT | 否 | 预占及已确认待出库件数 |
| `reorder_point` | INT | 否 | 补货预警阈值 |
| `version` | BIGINT | 否 | 库存变动版本 |
| `updated_at` | BIGINT | 否 | 最后变更时间 |

### 预占单 · [`stock_reservation`](../inventory-service/src/main/resources/db/migration/V4__stock_ledger.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `order_id` | CHAR(36) | 否 | 订单标识，一单一份预占 |
| `warehouse_code` | VARCHAR(48) | 否 | 本单仓库 |
| `state` | VARCHAR(16) | 否 | HELD、CONFIRMED、RELEASED、SHIPPED、RETURNED |
| `expires_at` | BIGINT | 否 | 支付截止时间，订单协调器驱动超时释放 |
| `created_at` | BIGINT | 否 | 预占时间 |
| `updated_at` | BIGINT | 否 | 最后状态变更时间 |

### 预占明细 · [`reservation_item`](../inventory-service/src/main/resources/db/migration/V4__stock_ledger.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `order_id` | CHAR(36) | 否 | 预占单标识 |
| `sku_id` | CHAR(36) | 否 | 预占规格，与订单号联合主键 |
| `quantity` | INT | 否 | 预占件数 |

### 库存流水 · [`stock_movement`](../inventory-service/src/main/resources/db/migration/V4__stock_ledger.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `movement_id` | CHAR(36) | 否 | 流水标识 |
| `reference_id` | VARCHAR(64) | 否 | 订单号或调账请求标识 |
| `sku_id` | CHAR(36) | 否 | 变动规格 |
| `warehouse_code` | VARCHAR(48) | 否 | 变动仓库 |
| `action_type` | VARCHAR(16) | 否 | ADJUST、HOLD、RELEASE、SHIP、RETURN |
| `available_delta` | INT | 否 | 可售量增减 |
| `reserved_delta` | INT | 否 | 预占量增减 |
| `reason` | VARCHAR(160) | 否 | 变动原因 |
| `created_at` | BIGINT | 否 | 记账时间 |

### 库存调整 · [`stock_adjustment`](../inventory-service/src/main/resources/db/migration/V5__stock_adjustment.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `request_id` | VARCHAR(64) | 否 | 幂等请求键 |
| `sku_id` | CHAR(36) | 否 | 调整规格 |
| `warehouse_code` | VARCHAR(48) | 否 | 调整仓库 |
| `delta` | INT | 否 | 有符号的可售库存变化量 |
| `reorder_point` | INT | 否 | 本次指定的补货阈值 |
| `reason` | VARCHAR(160) | 否 | 调整原因 |
| `created_at` | BIGINT | 否 | 提交时间 |

## order-service

### 购物车行 · [`cart_item`](../order-service/src/main/resources/db/migration/V4__sales.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `customer_id` | CHAR(36) | 否 | 所属顾客 |
| `sku_id` | CHAR(36) | 否 | 规格标识，与顾客联合主键 |
| `quantity` | INT | 否 | 购买件数 1–99 |
| `selected` | BOOLEAN | 否 | 本次结账是否勾选 |
| `revision` | CHAR(36) | 否 | 每次修改生成 UUID，保护下单后新修改的行 |
| `updated_at` | BIGINT | 否 | 最后编辑时间 |

### 结账报价 · [`checkout_quote`](../order-service/src/main/resources/db/migration/V4__sales.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `quote_id` | CHAR(36) | 否 | 报价标识，一次性提交 |
| `customer_id` | CHAR(36) | 否 | 所属顾客 |
| `snapshot` | MEDIUMTEXT | 否 | 服务端报价 JSON，含收件地址、逐行快照、费用、仓库和购物车来源 |
| `created_at` | BIGINT | 否 | 生成时间 |
| `expires_at` | BIGINT | 否 | 失效时间，默认 5 分钟 |

### 销售订单 · [`sales_order`](../order-service/src/main/resources/db/migration/V4__sales.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `order_id` | CHAR(36) | 否 | 订单标识 |
| `customer_id` | CHAR(36) | 否 | 顾客标识，从会话获取 |
| `quote_id` | CHAR(36) | 否 | 已核验的报价标识，唯一 |
| `request_id` | VARCHAR(64) | 否 | 与顾客标识联合去重的下单键 |
| `warehouse_code` | VARCHAR(48) | 否 | 履约仓库 |
| `address_snapshot` | TEXT | 否 | 下单时的收件地址 JSON |
| `currency` | CHAR(3) | 否 | 币种代码 CNY |
| `subtotal_cents` | BIGINT | 否 | 标价乘数量的合计 |
| `discount_cents` | BIGINT | 否 | 标价与实际售价差额合计 |
| `freight_cents` | BIGINT | 否 | 运费 |
| `total_cents` | BIGINT | 否 | 应付金额，标价合计减优惠加运费 |
| `status` | VARCHAR(24) | 否 | 见交易流程文档 |
| `note` | VARCHAR(240) | 否 | 买家备注，最多 240 字符 |
| `carrier` | VARCHAR(48) | 是 | 承运商代码 |
| `tracking_number` | VARCHAR(48) | 是 | 运单号 |
| `expires_at` | BIGINT | 否 | 付款截止时间 |
| `created_at` | BIGINT | 否 | 下单时间 |
| `updated_at` | BIGINT | 否 | 最后状态变更时间 |
| `version` | BIGINT | 否 | 状态机的乐观锁与事件序号 |
| `retry_at` | BIGINT | 是 | 下一次执行、租约到期或支付截止时间 |
| `attempts` | INT | 否 | 当前步骤已尝试次数 |
| `last_error` | VARCHAR(120) | 是 | 最近一次失败的步骤摘要 |

### 成交明细 · [`sales_line`](../order-service/src/main/resources/db/migration/V4__sales.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `order_id` | CHAR(36) | 否 | 所属订单 |
| `sku_id` | CHAR(36) | 否 | 成交规格，与订单号联合主键 |
| `product_id` | CHAR(36) | 否 | 商品标识 |
| `sku_code` | VARCHAR(48) | 否 | 规格编码快照 |
| `title` | VARCHAR(160) | 否 | 商品名称快照 |
| `variant` | VARCHAR(160) | 否 | 规格文本快照 |
| `image_url` | VARCHAR(500) | 否 | 主图快照 |
| `weight_grams` | INT | 否 | 单件重量快照，克 |
| `quantity` | INT | 否 | 成交件数 |
| `list_price_cents` | BIGINT | 否 | 单件标价快照 |
| `unit_price_cents` | BIGINT | 否 | 单件成交价，含已生效的限时价 |
| `discount_cents` | BIGINT | 否 | 行优惠总额 |
| `total_cents` | BIGINT | 否 | 成交价乘数量，不含整单运费 |
| `cart_revision` | CHAR(36) | 是 | 下单所用购物车行版本，直购为空 |
| `campaign_id` | CHAR(36) | 是 | 本次命中的促销标识 |

### 订单事件及通知发件箱 · [`sales_event`](../order-service/src/main/resources/db/migration/V4__sales.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `order_id` | CHAR(36) | 否 | 所属订单 |
| `version` | BIGINT | 否 | 状态变更序号，与订单号联合主键 |
| `status` | VARCHAR(24) | 否 | 目标订单状态 |
| `occurred_at` | BIGINT | 否 | 发生时间 |
| `notify_at` | BIGINT | 是 | 待投递时间或投递租约到期时间 |
| `notified_at` | BIGINT | 是 | 顾客服务确认接收的时间 |
| `delivery_attempts` | INT | 否 | 投递尝试次数 |

### 售后申请 · [`after_sale`](../order-service/src/main/resources/db/migration/V4__sales.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `case_id` | CHAR(36) | 否 | 售后单标识，同时用作退款幂等标识 |
| `order_id` | CHAR(36) | 否 | 关联订单，整单退货 |
| `reason` | VARCHAR(240) | 否 | 申请原因 |
| `refund_cents` | BIGINT | 否 | 审核对象的退款金额，当前为整单实付 |
| `status` | VARCHAR(24) | 否 | REQUESTED、REJECTED、ACCEPTED、REFUNDED |
| `decision` | VARCHAR(240) | 是 | 验收和审核意见 |
| `created_at` | BIGINT | 否 | 首次申请时间 |
| `updated_at` | BIGINT | 否 | 最后变更时间 |

### 已购评价 · [`product_review`](../order-service/src/main/resources/db/migration/V5__notifications_reviews.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `review_id` | CHAR(36) | 否 | 评价标识 |
| `order_id` | CHAR(36) | 否 | 所属订单 |
| `sku_id` | CHAR(36) | 否 | 规格标识，与订单标识联合去重 |
| `product_id` | CHAR(36) | 否 | 所属商品 |
| `rating` | INT | 否 | 评分 1–5 |
| `body` | VARCHAR(1000) | 否 | 评价正文 |
| `status` | VARCHAR(16) | 否 | PENDING、PUBLISHED、REJECTED |
| `created_at` | BIGINT | 否 | 提交时间 |
| `moderated_at` | BIGINT | 是 | 审核时间 |

## payment-service

### 支付单 · [`payment`](../payment-service/src/main/resources/db/migration/V1__payments.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `payment_id` | CHAR(36) | 否 | 支付单标识 |
| `order_id` | CHAR(36) | 否 | 所属订单，当前每单唯一成功支付 |
| `customer_id` | CHAR(36) | 否 | 付款顾客 |
| `channel` | VARCHAR(20) | 否 | 当前支持 MOCK |
| `transaction_id` | VARCHAR(80) | 否 | 渠道流水号，唯一 |
| `currency` | CHAR(3) | 否 | 币种代码 CNY |
| `amount_cents` | BIGINT | 否 | 实收金额 |
| `refunded_cents` | BIGINT | 否 | 累计成功退款金额，上限为实收 |
| `status` | VARCHAR(24) | 否 | SUCCEEDED、PARTIALLY_REFUNDED、REFUNDED |
| `paid_at` | BIGINT | 否 | 入账时间 |
| `updated_at` | BIGINT | 否 | 最后变更时间 |

### 退款单 · [`refund`](../payment-service/src/main/resources/db/migration/V1__payments.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `refund_id` | CHAR(36) | 否 | 退款标识，与售后单一致 |
| `payment_id` | CHAR(36) | 否 | 原支付单 |
| `transaction_id` | VARCHAR(80) | 否 | 退款交易号，唯一 |
| `currency` | CHAR(3) | 否 | 原支付币种 |
| `amount_cents` | BIGINT | 否 | 本次退款金额，正数 |
| `reason` | VARCHAR(240) | 否 | 退款原因 |
| `status` | VARCHAR(16) | 否 | 退款状态，模拟渠道成功为 SUCCEEDED |
| `created_at` | BIGINT | 否 | 退款申请时间 |
| `succeeded_at` | BIGINT | 否 | 退款成功时间 |

### 逐笔对账 · [`reconciliation`](../payment-service/src/main/resources/db/migration/V1__payments.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `reconciliation_id` | CHAR(36) | 否 | 本次核对标识 |
| `transaction_id` | VARCHAR(80) | 否 | 待核对渠道流水号 |
| `statement_cents` | BIGINT | 否 | 渠道账单净额，退款为负 |
| `recorded_cents` | BIGINT | 是 | 内部净额，未找到时为空 |
| `currency` | CHAR(3) | 否 | 币种代码 CNY |
| `outcome` | VARCHAR(20) | 否 | MATCHED、MISSING、DISCREPANCY |
| `checked_at` | BIGINT | 否 | 核对时间 |

## fulfillment-service

### 履约单 · [`fulfillment`](../fulfillment-service/src/main/resources/db/migration/V1__dispatch.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `fulfillment_id` | CHAR(36) | 否 | 履约标识 |
| `order_id` | CHAR(36) | 否 | 关联订单，本版一单一包裹 |
| `warehouse_code` | VARCHAR(48) | 否 | 发货仓库 |
| `address_snapshot` | TEXT | 否 | 订单收件地址 JSON |
| `status` | VARCHAR(16) | 否 | READY、SHIPPED、DELIVERED |
| `carrier` | VARCHAR(48) | 是 | 承运商编码 |
| `tracking_number` | VARCHAR(48) | 是 | 运单号，与承运商联合唯一 |
| `created_at` | BIGINT | 否 | 分配时间 |
| `shipped_at` | BIGINT | 是 | 发货时间 |
| `delivered_at` | BIGINT | 是 | 签收时间 |

### 履约行 · [`fulfillment_line`](../fulfillment-service/src/main/resources/db/migration/V1__dispatch.sql)

| 字段 | SQL 类型 | 允许 NULL | 含义与约束 |
|---|---|---|---|
| `fulfillment_id` | CHAR(36) | 否 | 所属履约单 |
| `sku_id` | CHAR(36) | 否 | 规格标识，与履约单联合主键 |
| `quantity` | INT | 否 | 待交付件数 |
