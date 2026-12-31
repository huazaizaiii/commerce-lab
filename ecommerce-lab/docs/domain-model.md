# 三个服务的领域模型与迁移

本文仅描述原来的实验接口。新版商城请读[交易流程](shop.md)和[字段字典](shop-fields.md)。两套接口互不修改对方的商品、库存或订单。

## 从哪里读代码

三个服务分别定义仓储接口，可独立构建和部署。下面以库存编辑为例。

1. `api/InventoryWriteApi` 解析请求并检查并发条件，`InventoryErrors` 把冲突映射为 HTTP 409。
2. `domain/StockAdjustment` 校验仓库编码和非负数量。`service/InventoryCommands` 在详情模式下把修改与失效事件一同提交，随后通过仓储回读，期间其他请求可能修改同一行。
3. `service/port/InventoryRepository` 定义应用需要的操作。`infrastructure/JdbcInventoryRepository` 通过单条带条件的 UPDATE 比较旧值并递增版本。受影响行数为零时，服务区分库存不存在和编辑冲突。
4. `domain/StockLevel` 计算总量和预警。API 只负责把结果映射为 JSON。数据库没有额外存储可推导的总量。

单体基线保留用于对照。应用层依然使用 Spring 事务和异常，领域层无 Spring、HTTP、JDBC 依赖。

## 字段和约定

字段参考 [Schema.org Product](https://schema.org/Product)、[Shopify LineItem](https://shopify.dev/docs/api/admin-graphql/latest/objects/LineItem) 和 [Shopify 库存管理](https://shopify.dev/docs/apps/build/orders-fulfillment/inventory-management-apps/manage-quantities-states)。下面是实验室的简化规则。

| 资源 | 写入 | 读出和约束 |
|---|---|---|
| 商品 | name、priceCents、sku、brand、category、description、status | 一个商品对应一个 SKU，统一大写，唯一索引防并发重复。创建省略 SKU 时自动生成。状态 DRAFT、ACTIVE、ARCHIVED，默认 ACTIVE。Redis 详情键前缀为 commerce:v3:products。 |
| 订单 | userId、productId、quantity、productName、unitPriceCents、note | 单商品待处理订单。totalCents 为成交单价乘数量，未定价返回 null。金额使用人民币分。幂等实验按用户和键去重，并比较规范化后的全部输入。 |
| 库存 | productId、quantity、warehouseCode、reservedQuantity、reorderPoint | 每商品一条库存，仓库默认 MAIN。quantity 是可用量，onHand 是可用量加预留量。可用量小于等于补货点时 lowStock 为真。人工盘点需分别录入两个数量。 |

商品、订单返回 createdAt 和 updatedAt，库存返回 updatedAt。时间为 Unix 毫秒。订单 PUT 全量替换，省略快照字段会清空它们。商品资料和库存扩展字段在旧版 PUT 省略时沿用原值。订单快照由管理端手填，仅用于实验。真实结算需要服务端核价。商品状态未联动下单，未实现支付、自动预占或同一商品多仓分配。

## 验证并发冲突

创建库存后读取当前 quantity 和 version，假设分别为 10 和 0。扣减 1 件，再提交以下 PUT 恢复数量。

```json
{"quantity":10,"expectedQuantity":9,"expectedVersion":1,"reservedQuantity":3,"reorderPoint":10}
```

此时 version 为 2，在库 13 件，触发补货。旧窗口提交 expectedQuantity 为 10、expectedVersion 为 0 的修改会返回 409。原来的数量比较会放行这次过期写入。仅修改数量时兼容省略版本的旧客户端，此时仍存在这个风险。删除重建会重置版本。

## 升级和回归

每个服务使用独立数据库。首次启动前备份已有数据，确认连接的是对应业务库。Flyway 对旧库从版本 0 接管，V1 兼容已有表，V2 新增字段与索引。三个业务服务默认启用 mysql profile。旧商品按 SKU-加商品 ID 补编码。旧记录未知的时间和成交价保持空值。回退到旧程序前需恢复升级前备份。

以下测试写入实验数据，使用独立测试库。第一个脚本需要商品服务开启 Redis，第二个可指向库存集群入口。

```sh
python3 scripts/compare_learning_apis.py --catalog-port 8081 --order-port 8082
python3 scripts/verify_inventory.py --port 8083
```
