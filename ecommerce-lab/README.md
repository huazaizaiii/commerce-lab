# Commerce Lab 电商实验室

[三服务压测对照总表](scripts/detail-pairs/RESULTS.md) · [商品](catalog-service/performance-test/README.md) · [订单](order-service/performance-test/README.md) · [库存](inventory-service/performance-test/README.md) · [复现步骤](scripts/detail-pairs/README.md)

商品、订单和库存分别打包成独立的 Spring Boot 应用。每个服务都有独立的 MySQL 数据库、账号和 Swagger UI。三个服务和单体压测基线都在项目根目录，由根 `pom.xml` 聚合。

| 模块 | Swagger UI | 接口 |
|---|---|---|
| `catalog-service` 商品服务 | [8081](http://127.0.0.1:8081/swagger-ui.html) | `POST /products`、`GET /products`、`GET /products/{id}` |
| `order-service` 订单服务 | [8082](http://127.0.0.1:8082/swagger-ui.html) | `POST /orders`、`GET /orders?userId=1`、`GET /orders/{id}` |
| `inventory-service` 库存服务 | [8083](http://127.0.0.1:8083/swagger-ui.html) | `POST /inventory`、`GET /inventory/{productId}`、`POST /inventory/{productId}/deductions`、`GET /health/ready` |

三个服务的 OpenAPI JSON 均在各自端口的 `/v3/api-docs`。

并发扣减、Redis 缓存、MySQL 双实例实验和逐接口知识点见[接口与知识体系](docs/learning-map.md)。

React 管理台在与本项目平级的 [ecommerce-web](../ecommerce-web/README.md) 中独立构建和部署，对接商品、订单、库存 API。

## 架构与代码入口

![Commerce Lab 项目架构](docs/architecture.svg)

[系统架构与模块边界](docs/detail-architecture.md) · [跟一次商品详情 GET](docs/product-detail-flow.md) · [detail-cache 逐文件使用手册](detail-cache/README.md)

三个服务按领域独立部署。每个服务把 HTTP 读写入口和应用用例分开，领域对象只依赖 Java。应用层使用仓储接口和详情读写接口。JDBC 适配器保留在各服务中，缓存及失效补偿集中在 [detail-cache](detail-cache)，[api-baseline](api-baseline) 负责延迟与请求指标。

## 分页和总数

商品、订单、库存分别以 `/products`、`/orders`、`/inventory` 为前缀。分页和总数使用相同的 `keyword`、`state` 筛选条件。

|请求示例|响应|用途|
|---|---|---|
|`GET /products/page?page=1&size=20`|`{"items":[],"hasNext":false}`|只查当前页，多读取一条判断下一页。支持 sort、ascending。|
|`GET /products/count`|`{"total":0}`|单独执行精确计数。|

旧版客户端需要从 `/count` 读取原先的 `page.total`。两次读取各自执行，并发写入期间结果可能存在短暂差异。完成 Maven 打包后，可运行 `python3 scripts/verify_paging.py` 在独立 H2 内存库中检查三个服务的分页及筛选。

## 无缓存压测基线

默认 Compose 下，管理台的商品、订单和库存 CRUD 直接访问数据库。可通过 [detail 配置](compose.detail.yaml)开启三个服务的详情缓存与回源保护，另可启用 [HAProxy 主备切换](compose.ha.yaml)。详见[启动、验证与高可用边界](docs/detail-ha.md)。默认基线的普通写入和回读分别自动提交，并发修改时回读可能看到其他请求的结果。保留 SKU 唯一约束、库存版本检查和实验订单保护。带幂等键的库存扣减与订单幂等实验仍使用事务，单体模块不变。

三个服务共用 `api-baseline`。每次业务请求（含 `/lab/**` 和扣减）在进入控制器前睡眠 20 ms，占用请求线程，不占用数据库连接。健康检查、监控、Swagger 不加延迟。测无延迟容量时设置 `LAB_API_DELAY_MS=0` 并重启服务。默认 Compose 可用 `LAB_API_DELAY_MS=0 docker compose up -d --build`。

管理台通过代理分别访问 `/products`、`/orders` 和 `/inventory`。概览与列表用 `?limit=100` 获取数组。启动使用独立测试库的三个服务与平级 ecommerce-web 后，在默认延迟下运行 `node scripts/verify_web.mjs http://127.0.0.1:5173`。脚本使用前端实际表单和请求函数，会创建、修改并删除测试数据。

## 服务内部结构

单体基线保留原结构。

详见[架构分析、字段语义和升级验证](docs/domain-model.md)。三个资源均支持集合 GET、POST 和按 ID 的 GET、PUT、DELETE。

Redis 查库次数与 MySQL 创建幂等的成对接口见[数据库对照实验](docs/database-experiments.md)。

## 默认数据库 MySQL 8.4

在项目根目录首次准备本地数据库。数据库容器由实验环境管理，业务数据与实验库隔离。

```sh
docker compose -f compose.lab.yaml up -d --wait inventory-mysql
python3 scripts/setup_mysql.py
```

初始化脚本在本机 `.env` 生成并保留各库密码，重复执行不会重置密码。请妥善保存此文件。三个业务服务启动时分别用 Flyway 建表。默认仅通过 Docker 网络连接 `inventory-mysql:3306`。直接运行本机 JAR 时，先按[本机端口配置](docs/learning-map.md#单独运行-mysql-和-redis)开放回环端口，或使用下文的 H2 模式。三个库共享同一个 MySQL 实例及其持久化卷，勿对实验环境执行带 -v 的 down 命令。

| 服务 | 库名与用户名 | 业务表 |
|---|---|---|
| 商品 | ec_catalog | products |
| 订单 | ec_order | orders、order_requests |
| 库存 | ec_inventory | stock、stock_deductions |

如需从原 H2 部署升级，请先备份并单独迁移业务数据。初始化脚本仅创建库和账号。单体基线和独立实验环境有自己的数据配置。

## 本机运行

需要 Java 21 或以上和 Maven 3.9。在本目录打包：

```sh
mvn package
```

每条命令在一个终端运行，工作目录均为项目根目录：

```sh
java -jar catalog-service/target/catalog-service.jar
java -jar order-service/target/order-service.jar
java -jar inventory-service/target/inventory-service.jar
```

也可以只打包指定模块，例如 `mvn -pl inventory-service -am package`。默认使用 MySQL。仅在需要 H2 对照时给 JAR 添加 `--spring.profiles.active=h2`，数据文件位于当前目录的 `data/`。

## Docker Compose

在本目录启动全部服务：

```sh
docker compose up -d --build
```

只部署一个服务时，在命令末尾加服务名，例如 `docker compose up -d --build inventory-service`。本机可在 .env 设置 INVENTORY_PORT 更改库存映射端口，默认使用 8083。容器内部端口仍为 8083。

## 用 Swagger 调用

在对应页面展开接口，点击 **Try it out**，填入示例参数，再点击 **Execute**。

1. 在商品服务调用 `POST /products`，请求体为 `{"name":"Coffee Beans","priceCents":3900}`，记下返回的 `id`。金额以分为单位。
2. 在库存服务调用 `POST /inventory`，请求体为 `{"productId":1,"quantity":20}`，将 `1` 换成上一步返回的商品 ID。然后调用 `POST /inventory/{productId}/deductions`，请求体为 `{"quantity":2}`，再查询库存，结果应为 18。不填幂等键时，每次成功请求都会扣减；带相同 `Idempotency-Key` 和请求参数重试只扣减一次。
3. 在订单服务调用 `POST /orders`，请求体为 `{"userId":1,"productId":1,"quantity":2}`，同样填入实际商品 ID。用返回的订单 ID 调用 `GET /orders/{id}`，状态应为 `PENDING`。

当前三个服务的基础接口可以独立演示。订单只保存待处理记录，商品校验、库存预占和支付属于后续的跨服务流程。要练习已经实现的事务下单和并发扣减，可以使用[单体压测基线](monolith-baseline/README.md)。

## API 监控

三个业务服务内置 Spring Boot Actuator 和 Micrometer，通过独立的 9081、9082、9083 管理端口提供 Prometheus 指标。Docker 中无需映射这些端口。启动业务服务后，在平级目录执行以下命令：

```sh
cd ../sherlock-io
docker compose up -d --build
```

打开 [Sherlock IO 看板](http://127.0.0.1:9090/)。采集范围、指标计算和测试步骤见[监控说明](../sherlock-io/README.md)。
