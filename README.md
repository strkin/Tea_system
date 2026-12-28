# 共享茶室包厢计时收费系统

基于 Spring Boot 3 + MyBatis-Plus + MySQL 8 + Redis + Vue 3 + Element Plus + ECharts 的前后端分离项目，按《共享茶室包厢计时收费系统 需求文档》实现，覆盖“订厢 → 核销 → 计时计费 → 续时/换厢 → 结算 → 储值/存茶 → 通知 → 统计”的核心业务闭环。

## 目录结构

```
tea-room-system/
├── backend/                             # Spring Boot 后端
│   ├── src/main/java/com/tearoom/
│   │   ├── common/                      # 统一返回、异常、鉴权拦截器、时间工具、Jackson 配置
│   │   ├── entity/ mapper/              # 16 张业务表对应的实体与 Mapper
│   │   ├── service/                     # 计费引擎、订厢、计时/续时/换厢/结算、储值、存茶、统计、Redis占位锁、通知与定时任务
│   │   └── controller/                  # REST 接口
│   ├── src/main/resources/
│   │   ├── schema.sql / data.sql        # 建表脚本与演示数据（启动时自动执行，幂等）
│   │   ├── static/                      # 前端打包产物（由 frontend 构建生成）
│   │   └── application.yml              # 数据库、Redis 配置（支持环境变量覆盖）
│   └── src/test/.../BillingServiceTest  # 计费引擎单元测试（4 条，全部通过）
├── frontend/                            # Vue 3 + Vite 源码
│   └── src/views/{Login,Admin,Customer}.vue + components/{BillDialog,NotificationBell}.vue
└── tools/redis/                         # 本地 Redis for Windows（不入库，见 .gitignore）
```

## 快速启动

1. **启动 MySQL 8**：默认连接 `localhost:3306`，账号 `root`、密码 `123456`（可用环境变量 `DB_USERNAME`、`DB_PASSWORD`、`DB_NAME` 覆盖），数据库 `tea_room` 会自动建表并写入演示数据；若库不存在请先执行 `CREATE DATABASE tea_room DEFAULT CHARSET utf8mb4;`。
2. **启动 Redis**（占位锁与通知流程依赖）：

```bash
cd tea-room-system/tools/redis
redis-server.exe --port 6379 --save "" --appendonly no
```

   若 `tools/redis` 不存在（例如刚克隆仓库），请自行安装 Redis 5+ 并启动在 `localhost:6379`（可用 `REDIS_HOST`、`REDIS_PORT` 覆盖）。Windows 可使用便携版 Redis-x64-5.0.14.1。

3. **启动后端**（内置前端页面，需先执行 `mvn -DskipTests package` 或使用本地已构建的 jar）：

```bash
cd tea-room-system/backend
java -jar target/tea-room-backend-1.0.0.jar
```

4. 浏览器访问 <http://localhost:8080>。

### 演示账号（密码均为 `123456`）

| 角色 | 账号 | 说明 |
| --- | --- | --- |
| 店长 | `manager` | 可维护包厢、价格规则、会员充值、查看统计、触发提醒检查 |
| 店员 | `clerk` | 核销、续时、换厢、结算、存茶登记 |
| 顾客 | `13800000001`（张小明，九折，储值 500 + 赠送 50） | 手机端订厢、支付、核销、续时、结账、查账单与存茶 |
| 顾客 | `13800000002`（李小红，无折扣、无余额） | 用于演示余额不足通知 / 在线支付 |

### 从源码重新构建（可选）

```bash
# 后端（单元测试 + 打包）
cd tea-room-system/backend
mvn test
mvn -DskipTests package

# 前端（打包产物直接输出到 backend/src/main/resources/static）
cd ../frontend
npm install
npm run build
```

## 已实现的功能范围

| 模块 | 完成情况 |
| --- | --- |
| 登录与权限 | 员工账号 / 会员手机号登录，Token 鉴权，店长 / 店员 / 顾客三类角色；顾客数据按本人隔离，价格与包厢维护仅店长可改 |
| 包厢管理 | 包厢档案增改、启用/维护状态、实时占用状态卡片；按星期类型与闲时/忙时配置分时单价、包段价、阶梯加收、起步价、最低消费 |
| 订厢与核销 | 可订包厢查询（按 30 分钟槽位）、试算、创建订厢单、在线支付（模拟）/ 余额支付、按距离开场时间分档退款、取消释放时段、核销开台 |
| 占位锁（Redis） | 下单、续时、换厢前按包厢加 Redis 分布式锁（`SET NX EX` + Lua 校验释放，多包厢按编号排序加锁），冲突时提示稍后重试；`t_booking_slot` 唯一约束仍作最终兜底 |
| 计时与计费 | 时间轴切分逐段计价、跨零点连续计时、包段优先抵扣 + 阶梯加收、起步价与最低消费取高、会员折扣、逐行账单明细、订厢预付款抵扣（多退少补） |
| 续时与换厢 | 计算最多可续时长与冲突时刻、续时冲突拦截、续时时段占位；换厢冲突检测、原包厢释放、已消费时长与费用结转、多次换厢累计 |
| 会员与储值 | 会员档案、充值本金 + 赠送金额（有效期）、消费先扣赠送再扣本金、余额不足拦截并通知、充值 / 消费 / 退款流水 |
| 存茶台账 | 寄存登记、自动罐号、剩余量自动扣减、按克取用（超量拦截）、取用流水、临期 / 过期提醒 |
| 消息通知 | 站内消息：订厢成功、支付成功、取消退款、开台、续时、换厢、结算完成；定时任务自动生成开场提醒（开场前 30 分钟）、释放提醒（释放前 15 分钟，顾客与店员）、超时占用提醒（自动标记超时并通知）、存茶临期/过期提醒（30 天内每日一次）、储值余额不足提醒；顶栏消息铃铛支持未读数、查看、单条/全部已读 |
| 定时任务 | Spring Task：`@Scheduled` 每 60 秒执行一轮通知检查；运营台提供“立即检查提醒”按钮（接口 `POST /api/notifications/run-tasks`）便于演示；存茶/提醒均按业务去重键避免重复通知 |
| 营业统计 | 营收、订单数、客单价、储值消耗、复购率、每日营收、包厢利用率、分时段热度，ECharts 图表 |
| 验收关键场景 | 分时计费、包段阶梯、起步价、并发防重、续时冲突、换厢结转、跨零点、储值扣减、存茶扣减、Redis 加锁/释放、各类型通知生成与已读均已实测 |

## 仍未完成或简化处理的部分

- **在线支付**：为模拟支付成功，不接真实微信/支付宝通道；退款为记录金额并退回储值（储值支付时）或仅记账（在线支付时）。
- **短信 / 公众号通知**：通知渠道目前仅站内消息（`t_notification` 表），短信、微信模板消息未接入，但消息生成逻辑与渠道无关，后续可在 `NotificationService` 中按渠道分发。
- **未实现或未完全实现的增强项**：优惠券核销、店长人工减免、改约、迟到爽约自动处理、临时离场、多门店、操作日志写入、存茶续存/取回/报损与盘点、智能门锁联动。相关表结构或字段已预留。

## 关键接口（节选）

- `POST /api/auth/login` 登录
- `GET /api/rooms`、`POST/PUT /api/rooms`、`GET /api/rooms/{id}/price`、`POST /api/rooms/{id}/rules`、`PUT /api/rooms/{id}/package` 包厢与价格
- `GET /api/bookings/available`、`POST /api/bookings/quote`、`POST /api/bookings`、`POST /api/bookings/{id}/pay`、`POST /api/bookings/{id}/cancel`
- `POST /api/sessions/checkin`、`GET /api/sessions/active`、`GET /api/sessions/{id}/extend-info`、`POST /api/sessions/{id}/extend`、`POST /api/sessions/{id}/change-room`、`POST /api/sessions/{id}/checkout`
- `GET /api/bills`、`GET /api/bills/{id}`
- `GET/POST /api/tea`、`POST /api/tea/{id}/consume`、`GET /api/tea/{id}/usages`、`GET /api/tea/reminders`
- `POST /api/members/{id}/recharge`、`GET /api/members/me`
- `GET /api/stats/overview?from=&to=`
- `GET /api/notifications`、`GET /api/notifications/unread-count`、`POST /api/notifications/{id}/read`、`POST /api/notifications/read-all`、`POST /api/notifications/run-tasks`（员工触发一轮检查）

## 数据库表

共 16 张表：`t_member`、`t_staff`、`t_room`、`t_price_rule`、`t_package_rule`、`t_booking`、`t_booking_slot`、`t_usage_session`、`t_session_event`、`t_bill`、`t_billing_segment`、`t_wallet_transaction`、`t_tea_storage`、`t_tea_usage`、`t_operation_log`、`t_notification`。字段与需求文档 7.1 节的数据表设计一致，其中 `t_usage_session` 为支持换厢结转补充了 `billing_start_time`、`transfer_minutes`、`transfer_amount` 三个字段，`t_booking` 补充了 `use_package`、`paid_amount`、`pay_method`、`refund_amount` 字段。
