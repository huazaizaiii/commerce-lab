# Ecommerce Web

商品、订单、库存分别有列表、按 ID 查询、详情、新建、编辑和删除。三个页签通过同源代理访问独立部署的 [Commerce Lab 后端](../ecommerce-lab/README.md)。

商品支持 SKU 和销售状态。订单手动填写下单时的商品名和成交价，金额输入单位为元，接口使用分。库存的可用量不包含预留量，编辑时自动提交版本号。如果遇到并发冲突，请重新打开编辑窗口获取最新值。详见[字段与规则](../ecommerce-lab/docs/domain-model.md)。

## 列表与总数

三个管理页并行请求 `/page` 和 `/count`。列表只依赖 `items` 和 `hasNext`。总数返回前可以前后翻页和导出当前页，末页、跳转和全部导出需要总数。统计请求失败或超过 10 秒时可单独重试。换页、排序和调整页大小复用总数，重新查询、改变筛选、刷新和写入后重新统计。按 ID 查询直接使用详情接口。

## 本机运行

在平级的 `ecommerce-lab/` 目录先构建三个服务：

```sh
mvn -pl catalog-service,order-service,inventory-service -am package
```

在三个终端中分别启动对应的 JAR，命令均从 `ecommerce-lab/` 执行：

```sh
java -jar catalog-service/target/catalog-service.jar
java -jar order-service/target/order-service.jar
java -jar inventory-service/target/inventory-service.jar
```

用 Node.js 22.12 或更新版本，在 `ecommerce-web/` 中启动前端：

```sh
npm ci
npm run dev
```

访问 [管理台](http://127.0.0.1:5173)。开发代理默认访问 8081、8082、8083，可用 `CATALOG_API_URL`、`ORDERS_API_URL`、`INVENTORY_API_URL` 覆盖。

## Docker Compose

先在 `ecommerce-lab/` 启动后端：

```sh
docker compose up -d --build
```

再在本项目的 `ecommerce-web/` 启动前端：

```sh
docker compose up -d --build
```

两个 Compose 项目独立管理容器。前端默认加入后端的 `commerce-lab_default` 网络，通过三个服务名访问 API。如果后端使用了不同的 Compose 项目名，可设置 `COMMERCE_API_NETWORK` 指向实际网络。

访问 [容器版管理台](http://127.0.0.1:5173)。

## 接口与操作

| 页签 | 列表、创建 | 详情、修改、删除 |
|---|---|---|
| 商品 | `GET /products`、`POST /products` | `GET`、`PUT`、`DELETE /products/{id}` |
| 订单 | `GET /orders`、`POST /orders` | `GET`、`PUT`、`DELETE /orders/{id}` |
| 库存 | `GET /inventory`、`POST /inventory` | `GET`、`PUT`、`DELETE /inventory/{productId}` |

- 列表使用服务端分页，可按 ID 直接查询。点击表格里的 ID 打开详情。
- 页面用元输入和显示商品价格，接口仍以整数分保存。库存修改会携带编辑时读取的库存量；期间库存发生变化，接口返回 409，重新打开编辑即可读取最新值。
- 商品、订单和库存维护各自的数据。删除商品只影响商品服务。通过幂等实验接口创建的订单受保护，编辑和删除返回 409，保证实验重放结果仍可读取。管理台新建的普通订单支持编辑和删除。
- 这些页面用于本机实验。Compose 只在本机回环地址暴露管理台和服务端口。

## 经营概览和列表

首页展示近 7、14 或 30 个自然日的订单指标，含今天，按浏览器所在时区与前一个等长周期比较。金额和客单价只计入有成交价的订单，销量是下单件数。订单金额不代表实收。经营概览每个模块只取 100 条，图表及环比可能不完整。

列表支持状态筛选、按列排序、分页和 CSV 导出。默认每页 20 条，可切换 10、20、50、100 条，支持首页、末页及输入页码跳转。纯数字或 # 加数字按 ID 查询服务，其他关键词在数据库中匹配。导出默认为当前页，可选择筛选后的全部结果，金额单位为元。

开发服务器地址加上 `?demo` 可单独体验示例数据，刷新后重置。生产构建不包含演示数据。
