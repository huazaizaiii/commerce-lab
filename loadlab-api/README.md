# LoadLab 本地压测引擎

Go 1.22+，仅用标准库。进入本目录运行 `go run .`，测试用 `go test -race ./...`。控制接口绑定 127.0.0.1:8790，模拟服务绑定 127.0.0.1:8791。启动前确保端口空闲。

只允许 HTTP 本机回环目标 localhost 或 127.0.0.1，默认端口 8080、8081、8082、8083、18083、8791。其他本地测试端口可用 `LOADLAB_PORTS=9001,9002 go run .`。不跟随重定向。仅用于获授权的测试环境，POST、PUT、DELETE 会写入、覆盖或删除记录。

## 调用示例

```sh
curl -H 'X-Loadlab: 1' -H 'Content-Type: application/json' -d '{"Target":"http://127.0.0.1:8791/recovery","Method":"GET","Workers":50,"Rate":500,"Seconds":30,"Limit":0,"Timeout":3000,"Range":100}' http://127.0.0.1:8790/api/start
curl http://127.0.0.1:8790/api/status
curl -X POST -H 'X-Loadlab: 1' http://127.0.0.1:8790/api/stop
```

一次一个任务。Workers 1–1000，Rate 为非负整数，0 表示不限速，正数按每 10 ms 分配额度，无固定 RPS 上限，慢响应会限制实际吞吐量。Seconds 1–3600 秒，Limit 0–10000000 次（0 表示只限时），先到先停发，等待在途请求完成。Timeout 10–30000 ms，Range 1–100000000。支持 GET、DELETE、POST 和 PUT，后两者传入 Body 字符串形式的 JSON 模板。URL 路径、查询参数及 Body 支持 {{seq}} 从 1 递增、{{id}} 在 1 到 Range 循环。

按读完响应体的时间计数，2xx 为成功。网络错误、超时、非 2xx 为失败。手动停止会取消在途请求，因停止取消的不计入完成数。延迟包含失败，用毫秒整数直方图计算最近秩分位数，最高桶为超时值。只保留最近一次任务在内存中。模拟 /ok 延迟约 40 ms，/recovery 按系统时间每 15 秒有约 3 秒返回 503。压测机和目标共享本机资源，结果不代表生产容量。

## 批量请求体

POST /api/preview 与 /api/start 接收相同配置和 X-Loadlab 请求头。预览仅生成最多 3 个请求体，不访问目标。POST 和 PUT 的 Body 支持以下额外占位符。

- {{index}} 可用于 URL 和请求体，从 Start 开始按请求序号递增，默认 1。{{seq}} 始终从 1 开始。
- {{rand:1:5}} 生成闭区间整数，边界可在 0 到 1000000000 内设置。
- "{{product}}" 从内置中文商品名中选取。
- Seed 为随机种子，范围 0 到 2147483647。每条请求独立生成，固定模板和参数可复现。

每次发送一个请求体。无自动补写或回滚，接口超时后可能已经写入数据库。

## Docker 部署

启动 Docker Desktop，在 loadlab-api 目录运行 `./deploy.sh`。脚本使用本机 Go 1.22+ 和 Node.js 22.12+ 编译 Linux 后端与静态前端，再由 Docker Compose 构建并启动两个容器。打开 http://127.0.0.1:5178/ 。更新代码后再次运行脚本。报告在内存中，重建前请导出。

若已有 commerce-lab_default 网络，脚本自动加载 commerce.yaml。目标仍填写 127.0.0.1 或 localhost，8081、8082、8083/18083 分别直连商品、订单、库存容器，绕过宿主机端口映射。8791 保留给引擎内置模拟服务。其他允许的端口通过 host.docker.internal 连接宿主机。没有电商网络时所有非模拟目标均通过宿主机访问。

查看状态用 `docker compose ps`，暂停和恢复已有容器用 `docker compose stop` 和 `docker compose start`。Web 和 API 仅发布到宿主机回环地址，接入相同网络的其他容器也可访问 API，请仅在可信开发环境中部署。
