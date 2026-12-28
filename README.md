# 共享茶室包厢计时收费系统

基于 Spring Boot 3 + MyBatis-Plus + MySQL 8 + Vue 3 + Element Plus + ECharts 的前后端分离项目，按《共享茶室包厢计时收费系统 需求文档》实现，覆盖“订厢 → 核销 → 计时计费 → 续时/换厢 → 结算 → 储值/存茶 → 统计”的核心业务闭环。

## 目录结构

```
tea-room-system/
├── backend/                             # Spring Boot 后端（已打包 target/tea-room-backend-1.0.0.jar）
│   ├── src/main/java/com/tearoom/
│   │   ├── common/                      # 统一返回、异常、鉴权拦截器、时间工具、Jackson 配置
│   │   ├── entity/ mapper/              # 15 张业务表对应的实体与 Mapper
│   │   ├── service/                     # 计费引擎、订厢、计时/续时/换厢/结算、储值、存茶、统计
│   │   └── controller/                  # REST 接口
│   ├── src/main/resources/
│   │   ├── schema.sql / data.sql        # 建表脚本与演示数据（启动时自动执行，幂等）
│   │   ├── static/                      # 前端打包产物（已内置）
│   │   └── application.yml              # 数据库端口、账号密码
│   └── src/test/.../BillingServiceTest  # 计费引擎单元测试（4 条，全部通过）
└── frontend/                            # Vue 3 + Vite 源码
    └── src/views/{Login,Admin,Customer}.vue
```

## 快速启动

1. 启动本机 MySQL 8（本项目默认连接 `localhost:3306`，账号 `root`、密码 `123456`；数据库 `tea_room` 会自动创建表与演示数据，若库不存在请先执行 `CREATE DATABASE tea_room DEFAULT CHARSET utf8mb4;`）。
2. 启动后端（自带前端页面）：

```bash
cd tea-room-system/backend
java -jar target/tea-room-backend-1.0.0.jar
```

3. 浏览器访问 <http://localhost:8080>。

### 演示账号（密码均为 `123456`）

| 角色 | 账号 | 说明 |
| --- | --- | --- |
| 店长 | `manager` | 可维护包厢、价格规则、会员充值、查看统计 |
| 店员 | `clerk` | 核销、续时、换厢、结算、存茶登记 |
| 顾客 | `13800000001`（张小明，九折，储值 500 + 赠送 50） | 手机端订厢、支付、核销、续时、结账、查账单与存茶 |
| 顾客 | `13800000002`（李小红，无折扣、无余额） | 用于演示余额不足 / 在线支付 |

演示便捷入口：访问 `http://localhost:8080/auto.html?account=manager`（或 `clerk`、`13800000001`）会自动登录并跳到对应页面。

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
| 订厢与核销 | 可订包厢查询（按 30 分钟槽位）、试算、创建订厢单（唯一约束防并发重复）、在线支付（模拟）/ 余额支付、按距离开场时间分档退款、取消释放时段、核销开台 |
| 计时与计费 | 时间轴切分逐段计价、跨零点连续计时、包段优先抵扣 + 阶梯加收、起步价与最低消费取高、会员折扣、逐行账单明细、订厢预付款抵扣（多退少补） |
| 续时与换厢 | 计算最多可续时长与冲突时刻、续时冲突拦截、续时时段占位；换厢冲突检测、原包厢释放、已消费时长与费用结转、多次换厢累计 |
| 会员与储值 | 会员档案、充值本金 + 赠送金额（有效期）、消费先扣赠送再扣本金、余额不足拦截、充值 / 消费 / 退款流水、日终对账所需数据结构 |
| 存茶台账 | 寄存登记、自动罐号、剩余量自动扣减、按克取用（超量拦截）、取用流水、临期 / 过期提醒 |
| 营业统计 | 营收、订单数、客单价、储值消耗、复购率、每日营收、包厢利用率、分时段热度，ECharts 图表 |
| 验收关键场景 | 分时计费、包段阶梯、起步价、并发防重、续时冲突、换厢结转、跨零点、储值扣减、存茶扣减均已通过接口实测 |

## 与计划的差异及未完成项（按优先级说明）

- **Redis 占位锁**：本机未安装 Redis，本期以“JVM 并发锁思路 + 数据库唯一约束（`t_booking_slot.uk_room_slot`）”保证同一包厢同一时段不可重复预订，并发一致性由数据库兜底；Redis 接入可在 `BookingService` / `SessionService` 的占位逻辑处替换为分布式锁实现。
- **支付与通知**：在线支付为模拟成功（不接真实支付通道）；短信 / 公众号消息通知、开场提醒、超时自动检测定时任务未实现，续时与超时目前由管理端手动操作触发。
- **未实现或未完全实现的增强项**：优惠券核销、店长人工减免、改约、迟到爽约自动处理、临时离场、多门店、操作日志写入、存茶续存 / 取回 / 报损与盘点、智能门锁联动。相关表结构或字段已预留。
- **说明**：以上取舍符合“先保证核心闭环正确可演示”的原则，文档中标记为“必须”的核心需求均已实现；其余“重要 / 可选”需求按时间剩余情况保留扩展点。

## 关键接口（节选）

- `POST /api/auth/login` 登录
- `GET /api/rooms`、`POST/PUT /api/rooms`、`GET /api/rooms/{id}/price`、`POST /api/rooms/{id}/rules`、`PUT /api/rooms/{id}/package` 包厢与价格
- `GET /api/bookings/available`、`POST /api/bookings/quote`、`POST /api/bookings`、`POST /api/bookings/{id}/pay`、`POST /api/bookings/{id}/cancel`
- `POST /api/sessions/checkin`、`GET /api/sessions/active`、`GET /api/sessions/{id}/extend-info`、`POST /api/sessions/{id}/extend`、`POST /api/sessions/{id}/change-room`、`POST /api/sessions/{id}/checkout`
- `GET /api/bills`、`GET /api/bills/{id}`
- `GET/POST /api/tea`、`POST /api/tea/{id}/consume`、`GET /api/tea/{id}/usages`、`GET /api/tea/reminders`
- `POST /api/members/{id}/recharge`、`GET /api/members/me`
- `GET /api/stats/overview?from=&to=`

## 数据库表

共 15 张表：`t_member`、`t_staff`、`t_room`、`t_price_rule`、`t_package_rule`、`t_booking`、`t_booking_slot`、`t_usage_session`、`t_session_event`、`t_bill`、`t_billing_segment`、`t_wallet_transaction`、`t_tea_storage`、`t_tea_usage`、`t_operation_log`。字段与需求文档 7.1 节的数据表设计一致，其中 `t_usage_session` 为支持换厢结转补充了 `billing_start_time`、`transfer_minutes`、`transfer_amount` 三个字段，`t_booking` 补充了 `use_package`、`paid_amount`、`pay_method`、`refund_amount` 字段。
