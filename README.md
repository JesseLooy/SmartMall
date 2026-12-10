# SmartMall

SmartMall 是一个 Java 21、Spring Boot 3.5.16 的模块化单体。页面、用户、领券、秒杀、订单、支付宝接入、AI 选品和诊断探针共用一个进程和一个端口。启动入口是 `org.smartmall.SmartMallApplication`，默认商城首页为 `http://127.0.0.1:9000/`。

## 构建和启动

在包含本文件和 `pom.xml` 的目录用 PowerShell 执行以下命令。测试会启动临时 HTTP 服务并使用 H2，可以独立于业务中间件运行。

```powershell
.\mvnw.cmd clean verify
```

实际运行需要 MySQL、Redis 和支持定时消息的 RocketMQ 5.x Broker。RocketMQ 使用 `seckill-order-topic`、`seckill-stock-topic` 和 `coupon-claim-topic`。生产者和消费者从同一套环境变量读取 ACL 凭据。使用原数据库和原 Redis 时，继续使用原商城的 Base64 编码 JWT 签名密钥，现有用户代码和库存键都可以沿用。新建库的初始化方法见下表。

| 用途 | 启动前配置 |
| --- | --- |
| 商城 | `JWT_SECRET`（Base64 编码，解码后至少 32 字节）、`MYSQL_URL`、`MYSQL_USER`、`MYSQL_PASSWORD` |
| Redis 与 MQ | `REDIS_HOST`、`REDIS_PORT`、`REDIS_DATABASE`、`REDIS_PASSWORD`、`ROCKETMQ_NAME_SERVER`。启用 MQ ACL 时设置 `ROCKETMQ_ACCESS_KEY`、`ROCKETMQ_SECRET_KEY` |
| 支付宝网页支付 | `ALIPAY_APP_ID`、`ALIPAY_SELLER_ID`、`ALIPAY_PRIVATE_KEY`、`ALIPAY_PUBLIC_KEY`、`ALIPAY_GATEWAY_URL`、`ALIPAY_NOTIFY_URL`、`ALIPAY_RETURN_URL`。默认网关指向沙箱，异步通知 URL 指向服务可被支付宝访问的 `/pay/notify` |
| AI 商品筛选 | `PG_URL`、`PG_USER`、`PG_PASSWORD`、`OLLAMA_URL`、`OLLAMA_MODEL`、`EMBEDDING_MODEL`。默认模型是 `qwen3:14b` 和 `nomic-embed-text`，向量列为 768 维 |
| 诊断与监控 | `ADMIN_PASSWORD`、`OPERATOR_PASSWORD`、`USER_PASSWORD` 对应诊断账号 admin、operator、customer。设置 `PROBE_TOKEN` 后可调用采集与索引接口。Prometheus 查询地址由 `PROMETHEUS_URL` 指定 |
| 监听与诊断存储 | `PORT`、`BIND_ADDRESS` 控制对外监听。诊断审计默认写入 `./data/ai` 的 H2 文件，也可用 `AI_DB_URL`、`AI_DB_USER`、`AI_DB_PASSWORD` 指向原审计库 |

配置好环境变量后运行应用。

```powershell
java -jar .\target\smartmall-1.0.0.jar
```

## 数据与入口

| 场景 | 操作和入口 |
| --- | --- |
| 空 MySQL 库 | 使用 `utf8mb4` 创建 `smartmall`，依次执行 `db/mysql/user.sql`、`product.sql`、`coupon.sql`、`seckill.sql`、`order.sql`、`probe.sql`。商品脚本含 140 件演示商品和同源图片。已有业务库请按缺失对象选择脚本，商品种子会更新同 ID 的记录 |
| 登录 | 页面 `/page/user/login`，接口 `POST /api/user/login`。已有用户沿用 BCrypt 密码；空库需先写入自己的用户记录。后续商城请求使用 `Authorization: Bearer <JWT>` |
| 领券 | `GET /api/coupon/list`、`POST /api/coupon/{couponId}/receive`。请求携带 `Idempotency-Key`。Lua 扣减库存、占用个人名额并写入 Stream，转发到 RocketMQ 后异步写入 MySQL。用 `GET /api/coupon/{couponId}/requests/{requestId}` 查询结果 |
| 秒杀与订单 | `GET /api/seckill/list` 和 `GET /api/seckill/sec-checkout?seckillProductId=…` 查询商品。下单时提交 `POST /api/seckill/{秒杀商品ID}`，返回已落库的订单 ID。订单页按 ID 查询，取消使用 `POST /api/order/{订单ID}/cancel` |
| 支付与活动管理 | `POST /api/payment/create` 携带 `orderId` 发起支付，`POST /pay/notify` 验签并确认支付结果。创建随机活动使用 `POST /api/seckill/create-random`，由诊断管理员通过 HTTP Basic 认证并携带从 `/evidence/api/csrf` 取得的令牌 |
| AI 选品 | 在 PostgreSQL 启用 pgvector，执行 `db/postgresql/catalog.sql` 和 `probe.sql`。配置 `PG_URL` 后，携带 `X-Probe-Token` 调用 `POST /internal/products/{id}/index` 生成商品向量。商城页面 `/page/user/customer-service` 会调用 `GET /ai/chat?msg=…`，也支持 `POST /ai/chat` 的 `{"msg":"…"}` |
| 诊断 | 工作台 `/evidence/index.html`，诊断接口在 `/evidence/ai/**`，原商城按订单号诊断的 `GET /ai/diagnosis?msg=…` 仍可用。工作台默认使用 demo 证据。设置 `APP_MODE=live` 并配置独立口令可读实际探针数据，观测数据通过 `/internal/observations` 录入；`LLM_ENABLED` 只控制该工作台的模型调用 |
| 指标 | `/actuator/health`、`/actuator/prometheus`。采集指标使用诊断 admin 账号的 HTTP Basic 认证，应用标签为 `application="smartmall"` |

领券转发需要 Redis 6.2 或更高版本。Redis Stream 的消费组在应用启动后创建，RocketMQ 需有普通主题 `coupon-claim-topic`。已有数据库先停掉旧版领券，再重新执行 `db/mysql/coupon.sql` 创建领取结果表并按历史已发券数量校正剩余库存。新代码从校正后的 MySQL 库存预热新的 Redis 键。

POST 返回 `PROCESSING` 表示 Redis 已预占。重复提交时复用同一个 `Idempotency-Key`。状态接口返回 `RECEIVED` 后才表示 MySQL 发券已提交。

已有 MySQL 库部署前，重新执行 `db/mysql/seckill.sql` 和 `db/mysql/order.sql`，创建回补记录表和预热待办表 `seckill_stock_preparation`，并增加支付表单字段。创建活动时，预扣库存和写入逐个商品的预热待办在同一个 MySQL 事务提交。后台重试待办，写入 Redis 库存和到期事件，再由转发任务发送 RocketMQ 延迟消息。

订单支付时限由 `mall.seckill.payment-timeout-minutes` 配置，默认 15 分钟。支付宝表单沿用订单的绝对截止时间。已发出表单的订单由支付宝查单或关单结果决定是否取消和归还库存。查单与关单在订单行锁之外执行，提交状态前重新加锁核对。后台超时取消使用 MySQL 8.0 的 `FOR UPDATE NOWAIT`。拿不到订单行锁或支付结果不确定时，由 RocketMQ 重投消息。旧订单可能发出过未设置绝对截止时间的表单，查不到对应交易时需要人工核对。


## 源码版本与验证边界

订单、优惠券、支付、页面和探针在两套展开目录中的源码一致。12 月 4 日压缩包内核对的 207 个源码、脚本、配置和页面文件均与内层目录一致。外层用户服务较新的差异是端口和一段未完成的练习代码。商品筛选采用 `ai/ai-service` 中较新的实现，补入 `ai-service` 独有的订单诊断，并保留 `evidence-ai` 的工作台、权限和评测。旧网关配置中转发到独立棋类服务的 `/game/**` 路由随原件归档。

`StorefrontMergeTest` 验证只读详情、领券、下单、签名表单、支付宝通知验签、重复通知、关单结果待确认、活动权限和库存回补。业务数据库使用 H2，Redis、RocketMQ 和支付宝查单关单使用测试替身，通知签名密钥由测试临时生成。`CatalogRecommendationTest` 使用测试数据验证商品推荐。支付宝沙箱回调、实际中间件和线上吞吐需要单独验证。
