# 共享茶室包厢计时收费系统

基于 Spring Boot 3 + MyBatis-Plus + MySQL 8 + Redis + Vue 3 + Element Plus + ECharts 的前后端分离项目，并配套**原生微信小程序**与**统一支付层**（预留真实支付扩展接口，当前仅模拟支付、不接入真实支付系统），按《共享茶室包厢计时收费系统 需求文档》实现，覆盖“订厢 → 核销 → 计时计费 → 续时/换厢 → 结算 → 储值/优惠券/存茶 → 通知 → 统计”的完整业务闭环。

## 核心：计时收费

本项目的重点与差异化在于**按时间计费**，所有页面与接口围绕“看得见、算得清、对得上”的计时收费展开：

- **计时起点**：到店核销开台才开始计时（`t_usage_session.billing_start_time`），未到店不计费；按分钟累计，不足 1 分钟按 1 分钟计，跨闲时/忙时、工作日/周末自动按时间轴分段。
- **双计价方式**：下单时同时给出“分时价”（各时段每小时单价折算到分钟、逐段累加）与“包段价”（一口价含固定包段时长，超出按 30 分钟阶梯加收），自动标注“更省”并默认选中，可手动切换；起步价 / 最低消费按较高值兜底，会员折扣自动计入。
- **实时预估**：`GET /api/sessions/{id}/estimate?at=` 复用退厢结算同一套计费引擎，返回已用时长、计费分钟数、超时分钟数、分段明细、原价 / 会员优惠 / 预计应付；顾客端“正在计时”卡片秒级跳动已用时长、每 5 秒刷新预估费用，运营台“在用计时”实时展示计时中包厢的当前预估与合计，退厢结算弹窗在选定离场时间后即时给出预估。
- **使用中调整**：续时（30 分钟为单位、校验后续预订冲突）、换厢（已用费用与分钟数结转到新包厢继续计时）、临时离场 / 返回（计时继续）；超时部分按包段阶梯价加收。
- **退厢结算**：生成带分段明细（分时 / 包段 / 阶梯 / 起步补差 / 换厢结转）的账单，会员折扣、优惠券、店长人工减免依次抵扣，订厢预付款自动抵扣、多退少补；实时预估与退厢结算复用同一套计费引擎（`BillingService`），口径一致，`BillingServiceTest` 覆盖关键计费规则。

## 目录结构

```
tea-room-system/
├── backend/                             # Spring Boot 后端
│   ├── src/main/java/com/tearoom/
│   │   ├── common/                      # 统一返回、异常、鉴权拦截器、时间工具、Jackson 配置
│   │   ├── config/                      # WechatProperties（微信登录配置）、SmsProperties（验证码配置），全部读取环境变量
│   │   ├── entity/ mapper/              # 29 张业务表对应的实体与 Mapper
│   │   ├── pay/                         # 支付通道扩展接口 PaymentGateway + 默认模拟实现 MockPaymentGateway（真实支付预留接入点）
│   │   ├── service/                     # 计费、订厢、结算、储值、存茶、统计、通知、操作日志、统一支付（PaymentService/PaymentSuccessService）、微信登录（WechatAuthService）
│   │   └── controller/                  # REST 接口
│   ├── src/main/resources/
│   │   ├── schema.sql / data.sql        # 建表脚本与演示数据（启动时自动执行，幂等）
│   │   ├── static/                      # 前端打包产物（由 frontend 构建生成）
│   │   └── application.yml              # 数据库、Redis 配置（支持环境变量覆盖）
│   └── src/test/.../BillingServiceTest、MockPaymentGatewayTest  # 计费引擎 4 条 + 模拟支付通道契约 3 条单元测试
├── frontend/                            # Vue 3 + Vite 源码
│   └── src/views/{Login,Admin,Customer,Messages}.vue + components/{BillDialog,NotificationBell,DateTimeRange,DateTimeField,BookingStepper}.vue
├── miniprogram/                         # 原生微信小程序（无需 npm 构建）：登录绑定、双价订厢、支付、订单、消息、存茶、充值
├── scripts/concurrency_test.py          # 并发订厢验证脚本（50 线程同时抢同一时段，验证只成功 1 单）
├── scripts/seed_demo_data.py            # 可选：为演示环境注入更丰富的历史订单/账单/储值/存茶/优惠券/客服会话
├── scripts/seed_demo_data_more.py       # 可选：为新增包厢（6~10）与会员（11~30）补充历史预订、储值、存茶、优惠券与会话
├── docs/微信小程序与支付接入说明.md       # 微信小程序导入、统一支付接口（模拟支付）与真实支付扩展指南
├── docs/reference/                      # 调研工具清单、可参考论文清单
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
5. **微信小程序**：用微信开发者工具导入 `miniprogram/` 目录，默认后端地址 `http://localhost:8080`（详见 `docs/微信小程序与支付接入说明.md`）。**支付不接入真实支付系统**：统一走模拟支付通道（创建支付单 → `mock-pay` 即时成功 → 幂等履约，流程与真实支付一致），并通过 `PaymentGateway` 接口预留真实支付扩展点（新增实现类 + `PAYMENT_PROVIDER` 切换即可接入）；小程序登录默认模拟（稳定设备码），配置 `WECHAT_APP_ID`、`WECHAT_APP_SECRET` 后启用真实微信登录，`WECHAT_MOCK_ENABLED=false` 关闭登录模拟。

### 演示账号（密码均为 `123456`）

> 为保障实际使用安全，生产构建的登录页不再公开展示演示账号快捷入口与初始密码（仅本地开发 `npm run dev` 可见）；员工管理页也不再展示初始密码提示。以下账号用于验收演示与技术核对。

| 角色 | 账号 | 说明 |
| --- | --- | --- |
| 店长 | `manager` | 可维护包厢、价格规则、会员充值、发券、店长减免、查看统计与操作日志、触发提醒检查 |
| 店员（10 名） | `clerk`（店员小周）、`clerk02` ~ `clerk10`（店员小吴、小郑、小冯、小陈、小蒋、小沈、小韩、小杨、小朱） | 核销、续时、改约、换厢、结算、存茶登记与取用/盘点，也可发起同事会话 |
| 客服（3 名） | `kefu`（客服小林）、`kefu02`（客服小苏）、`kefu03`（客服小顾） | 登录后直接进入消息中心：接待顾客咨询、查看并回复顾客会话、联系顾客与同事，姓名后显示联系电话；顾客端“在线客服（电话）”取启用中的客服手机号 |
| 顾客 | `13800000001`（张小明，九折，储值 500 + 赠送 50） | 手机端订厢、支付、改约、核销、续时、结账、**自助充值**、**自助寄存茶叶**、查账单/优惠券/存茶/消息会话、**联系客服（文字咨询）** |
| 顾客 | `13800000002`（李小红，无折扣、无余额） | 用于演示余额不足通知 / 在线支付 |
| 更多会员 | `13800000003` ~ `13800000030`（共 28 位，密码均 `123456`，如王思远、陈雨桐、刘子豪、赵梦琪、孙浩然、周诗涵、吴俊杰、郑雅雯、林子涵、徐嘉豪、袁佳宁等） | 基础演示数据已内置，覆盖九折/原价会员、储值余额与赠送金额、存茶、优惠券与客服会话；`13800000009`（吴俊杰）爽约 3 次被限制预订至 `2027-01-05 20:00`，可演示店长“解除限制”；`13800000029`（董皓轩）爽约 2 次，用于演示接近爽约上限 |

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
| 登录与权限 | 员工账号 / 会员手机号登录，Token 鉴权，员工分为**店长 / 店员 / 客服**三类（`STORE_MANAGER` / `CLERK` / `CUSTOMER_SERVICE`），顾客为独立角色；顾客数据按本人隔离，价格、包厢、发券、店长减免、日志查询、员工管理按角色限制；客服账号登录后直达消息中心 |
| 账号安全与密码管理 | 密码使用 **PBKDF2WithHmacSHA256 + 随机盐 + 12 万次迭代**存储，旧版静态盐 SHA-256 账号在登录成功后自动升级为 PBKDF2；登录会话保存于 **Redis（默认 7 天有效期、每次访问自动续期）**，后端重启不会掉线，退出登录、修改密码、重置密码即时失效；同一账号连续登录失败 5 次临时锁定 15 分钟（可用 `AUTH_TOKEN_TTL_DAYS`、`AUTH_LOGIN_MAX_FAILURES`、`AUTH_LOGIN_LOCK_MINUTES` 环境变量调整）；已登录员工与顾客可自助**修改密码**（校验原密码，成功后注销该账号全部旧会话并保持当前设备登录）；店长可在员工管理中为其他员工**重置密码**（同时解除登录锁定）；运营台与消息中心顶栏、顾客端顶栏均提供修改密码/改密入口；生产构建登录页与员工管理页不再展示演示账号、初始密码 |
| 注册与找回密码（网页端） | 顾客可在网页登录页与小程序登录页**自助注册**（手机号 + 短信验证码 + 昵称选填 + 密码），注册成功自动登录（小程序同时自动绑定当前微信，之后可一键登录）；网页登录页顶部为“登录 / 注册 / 找回密码”三个按钮，按钮下方不再放置冗余文字链接；点击“找回密码”进入独立页面 `/forgot-password`，通过注册手机号验证码设置新密码，重置成功后返回登录页并自动预填手机号，旧登录 token 失效。验证码存 Redis（5 分钟有效、60 秒重发限制、连续输错 5 次作废、一次性使用）；新会员默认 1 级、无折扣、零余额；员工账号仍由店长在员工管理中创建，不走公开注册。小程序登录页暂不提供找回密码入口 |
| 员工管理（仅店长） | “员工管理”标签页展示全部员工（登录账号、姓名、类别标签、手机号、状态；内置 1 名店长、10 名店员、3 名客服，共 14 个员工账号），可**新增员工**（类别可选店员 / 客服 / 店长，初始密码默认 123456；新增客服须填写手机号并显示在姓名后）、**启用 / 停用**（不能停用自己，停用后无法登录）与**重置员工密码**（重置后该员工旧登录会话全部失效并解除登录锁定；不能重置自己）；新增、启停与重置密码写入操作日志 |
| 包厢管理 | 包厢档案增改、启用/维护状态、实时占用状态卡片（每 3 秒自动刷新，页面不可见时暂停）；按星期类型与闲时/忙时配置分时单价、包段价、阶梯加收、起步价、最低消费 |
| 营业时间与店铺休息 | 店铺营业时间为**每日 08:00–22:00**：新订厢、改约、报价、可订查询仅允许当天 08:00–22:00 内时段（不可跨天），前端日期/时间选择器限定 08:00–22:00 并默认带出最近可订时段（小程序时间选择同步限制）。**店长可在运营台顶部点击“店铺休息”**（可填休息原因）让整个店铺进入休息状态，顶部显示“店铺休息中”标记与提示；休息期间暂停新预订、改约、可订查询与核销开台（已有订单与在用计时不受影响），顾客端顶部显示休息横幅并拦截预订操作；店长点击“恢复营业”即可恢复；状态存于 `t_store_status`，切换写入操作日志 |
| 消息内容审核（公序良俗） | 所有聊天消息（顾客 ↔ 客服、同事会话）发送前经 `ContentAuditService` 审核：文本归一化（全角转半角、转小写、去除空格/符号，防止“傻 逼 / 傻*逼”等绕过）后匹配 8 类敏感词库与正则（辱骂侮辱、色情低俗、暴力威胁、赌博毒品、违规广告、封建迷信、歧视言论、违法违规）；命中后**拒绝发送**（业务码 `422`，消息不落库、会话摘要不变），返回警告文案“消息未发送：内容包含「XX」类不当信息，违背公序良俗，请文明发言。”并写入 `t_message_audit` 拦截记录。顾客端/员工端消息中心收到 422 时弹出 **“消息审核警告”** 弹窗并在输入框上方保留黄色警告条与草稿（便于修改后重发），编辑草稿或切换会话自动清除；店长在运营台“统计报表”页可查看 **消息审核记录**（分页展示时间、发送人及身份、违规类别、命中词、消息原文、处理结果），接口 `GET /api/audit/messages` 仅店长可访问 |
| 列表条件查询 | 运营台「订厢单」支持按关键词（单号 / 顾客 / 手机号 / 包厢 / 入场码）、状态（待支付 / 已支付 / 已核销 / 已完成 / 已取消 / 已爽约）、包厢与时间组合筛选；「账单记录」支持按关键词（账单号 / 订厢单号 / 顾客 / 手机号 / 包厢）、支付方式（在线支付 / 储值余额）与时间组合筛选。**时间条件统一为“先选择具体某一天，再像订包厢一样选择开始/结束时间段”**（08:00–22:00、30 分钟粒度）：未选日期时时间不可选；选中日期后默认带出当天 08:00–22:00，可按需缩小时段；订厢单按使用开始时间过滤，账单按结算时间过滤；筛选即时生效并与分页联动（条件变化自动回到第 1 页，显示“筛选结果 X / 全部 Y”），支持一键“重置”，无结果时给出空态提示 |
| 列表分页 | 运营台「订厢单」（10 条/页）「账单记录」「会员档案」「存茶记录」「操作日志」（最多加载最近 200 条）「员工账号」与顾客端「我的订厢单」「我的账单」「我的存茶」「优惠券」「储值流水」「取用流水」、消息中心会话列表（8 条/页）均支持分页（`components/AppPager.vue` + `utils/usePager.js`）：显示总条数、每页条数切换、页码、上一页/下一页与跳页；数据变化导致页码越界时自动回到最后一页；移动端（≤640px）自动收起为紧凑的上一页/页码/下一页 |
| 自助选茶与店内茶叶存量 | 顾客端新增“选茶”标签页：实时展示店内自营茶品列表与**店内库存（克 / 约可售份数 / 充足·紧张·已售罄）**；选择茶品与份数后下单（1~10 份，余额支付或在线支付演示），下单采用 `UPDATE ... WHERE stock_grams >= ?` **原子扣减库存**防并发超卖，库存不足时给出剩余克数与份数提示；若顾客有在用包厢，订单自动关联包厢并标注“送至包厢”，否则“到店自取”；可在“我的选茶订单”查看状态（待出茶/已出茶/已取消）并取消待出茶订单（退回库存，余额支付退回储值本金）。员工端“店内茶品”标签页可查看/新增/编辑/上下架茶品、入库、盘点、报损、查看每种茶品库存流水，处理自助选茶订单（出茶/取消，带状态筛选与分页）；库存与订单变化均发站内通知并记操作日志。初始内置 9 种茶品（西湖龙井、碧螺春、正山小种、金骏眉、安溪铁观音、武夷肉桂、云南普洱、白毫银针、茉莉花茶，含库存紧张与售罄示例） |
| 智能推荐（个性化推荐） | 顾客端“订包厢”页展示 **为你推荐**（`GET /api/recommendations/rooms`）：基于会员历史订厢（已支付/已核销/已完成，最多 30 条）与包厢/场景特征（类型、容量、设备标签、具体包厢、价格档位 + 时段、工作日/周末、时长档、是否包段），内部采用两层注意力权重打分（场景偏好向量 + 候选包厢历史契合度 + 近 30 天人气先验）输出 Top3、匹配度（55~99%）、推荐理由与标签。**顾客界面统一使用通俗表述**：“为你推荐”“你常订的包厢”“根据你近期的预订记录统计”等，不展示“注意力机制/权重/模型/算法”等技术词。点击推荐卡直接按当前时段弹出预订弹窗（分时/包段双价），查询可订包厢后在可选包厢卡片上标记“为你推荐”；无历史新会员自动走“人气 + 空间 + 价格”冷启动（新客精选）；纯 Java 实现，无额外机器学习依赖 |
| 订厢、改约与核销 | 可订包厢查询（30 分钟槽位）、试算（**同时给出分时价与包段价，标出“更省”并默认选中更省的一种**，顾客端与管理台新建订厢一致，可手动切换）、创建订厢单、在线支付（模拟）/余额支付；**改约**（换时段/换包厢，重新计价、多退少补，金额增加需补差支付）、按距离开场时间分档退款、取消释放时段、核销开台；**待支付超时自动取消并释放时段**（默认 15 分钟，可配置）；**迟到爽约**由定时任务自动标记、释放时段并累计会员爽约次数 |
| 占位锁（Redis） | 下单、续时、改约、换厢前按包厢加 Redis 分布式锁（`SET NX EX` + Lua 校验释放，多包厢按编号排序加锁）；`t_booking_slot` 唯一约束继续兜底 |
| 计时与计费 | 时间轴切分逐段计价、跨零点连续计时、包段优先抵扣 + 阶梯加收、起步价与最低消费取高、会员折扣、逐行账单明细、订厢预付款抵扣（多退少补） |
| 续时、换厢与临时离场 | 可续时长建议与冲突拦截、续时占位；换厢冲突检测、原厢释放、已消费时长与费用结转；**临时离场 / 返回**登记（默认离场期间连续计时，写入状态流水） |
| 会员、储值与优惠券 | 会员档案、充值本金 + 赠送金额（有效期）、先扣赠送再扣本金、余额不足拦截并通知；**顾客自助充值**（充值档位充 200 送 20 / 500 送 50 / 1000 送 120 / 2000 送 300 及自定义金额，赠送金额由服务端按档位计算，有效期 12 个月）；**优惠券**发放、列表、有效期校验、门槛校验、结算核销（满减 / 折扣），一券只能使用一次；**店长人工减免**（仅店长、需填写原因、不得超折后应付） |
| 存茶台账 | 寄存登记、自动罐号、剩余量自动扣减、按克取用（超量拦截）、取用流水、临期 / 过期提醒；**顾客可自助寄存茶叶**（在线填写茶名、品类、重量、寄存日期、保质期，提交后自动分配罐号并生成到期日与消息通知）；**续存、取回、报损、盘点**（盘点按账面与实盘差异生成调整流水，剩余量恒等于入库减累计取用/调整） |
| 消息通知与会话中心 | 站内消息：订厢成功、支付成功、取消退款、**改约成功**、开台、续时、换厢、结算完成、**爽约提醒**、**待支付超时自动取消**、**预订功能受限**、充值到账、储值余额不足、存茶登记、存茶临期/过期；定时任务：**待支付超时自动取消**、开场前 30 分钟提醒、释放前 15 分钟提醒（顾客+店员）、超时自动标记并提醒、存茶临期提醒、**迟到爽约自动处理与信用限制**；消息按业务对象聚合为**会话**（同一订厢单的订厢→支付→开台→续时→结算消息归为一个会话，存茶按罐、账户按会员），顶栏“消息”进入消息中心：桌面端左列表右详情、移动端列表→会话详情页（按日分隔的对话气泡、打开即已读、按会话类型提供“查看我的订厢单 / 查看我的存茶 / 去充值 / 前往运营台处理”等跳转）；运营台可“立即检查提醒” |
| 客服会话（顾客 ↔ 客服 / 员工 ↔ 员工） | 顾客端顶栏提供“联系客服”，消息中心空状态也有入口：进入自己专属的客服会话，可直接发文字消息，客服回复会出现在同一对话中（气泡区分“我”与“客服 · 姓名（电话）”），未读计入消息铃铛角标；**仅客服（`CUSTOMER_SERVICE`）**可在消息中心查看并回复顾客会话（显示顾客昵称与手机号、未读红点），**顾客发给客服的消息只有客服能看到**：店长/店员在会话列表、对话详情、未读角标和通讯录中都看不到顾客客服会话（直接访问返回 403）；**“＋ 发起会话”**：**客服与店员（及店长）之间可互相发起同事会话**（仅双方可见）；弹窗支持按**角色名（客服 / 店员 / 店长）、姓名、手机号**搜索同事；**仅客服**还能切换到“联系顾客”，按姓名/手机号搜索并主动联系顾客（进入该顾客的客服会话），店长/店员不能联系顾客；发送支持 Enter 发送 / Shift+Enter 换行，打开会话即已读，对话 4 秒、会话列表 5 秒自动刷新；**发出的消息显示已读/未读状态**（按对方已读游标计算：顾客会话看客服/顾客是否已读，同事会话看对方是否已读，对方打开会话后 4 秒内自动变“已读”；网页端与小程序均展示）；**客服登录后的消息中心只显示与顾客、同事的会话**，不展示系统运营通知（`/api/notifications/**` 对客服返回空，铃铛未读只计客服会话，客服点击“全部已读”不会影响其他人的运营通知）；越权访问他人会话返回 403。**所有客服姓名后统一显示联系电话**：顾客端与员工端消息气泡、员工“发起会话”通讯录、同事会话标题、员工管理列表均显示为 `客服姓名（手机号）`；顾客端客服会话标题/消息列表显示为 `在线客服（客服电话）`（取启用中的客服员工手机号）；新增客服时手机号为必填项 |
| 微信小程序与统一支付 | **原生微信小程序**（`miniprogram/`）：微信一键登录 + 首次绑定手机号密码、会员概览与未读角标、日期/时间独立选择订厢、分时/包段双价（更省默认选中）、统一支付、订单列表/取消、客服会话与通知、储值充值、我的存茶。**统一支付层（当前仅模拟支付，不接入真实支付系统）**：`PaymentGateway` 支付通道接口 + 默认 `MockPaymentGateway`（`payment.provider=mock`），统一支付单 `t_payment_order` 与退款单 `t_payment_refund`，支持订厢支付（BOOKING）/储值充值（RECHARGE）、JSAPI/NATIVE 渠道、取消订厢与改约退差退款、支付成功幂等履约（`PaymentSuccessService`）；**真实支付预留接口**：新增 `PaymentGateway` 实现（预下单/查单/关单/退款/前端调起参数/回调验签）并切换 `payment.provider` 即可接入，接口协议、`prepay_id/code_url` 字段与 `mock=false + payParams` 分支均已预留，详见 `docs/微信小程序与支付接入说明.md`。**顾客网页端订厢在线支付与自助充值也已统一进入支付单与模拟支付通道**（生成支付记录，取消订厢自动生成退款单）；运营台包厢状态刷新为每 3 秒一次，避免高频轮询拖垮服务 |
| 操作日志 | 包厢与价格规则变更、充值、发券、改约、取消、人工减免、结算、存茶续存/取回/报损/盘点等写入 `t_operation_log`；店长可在统计报表页查看最近 30 条、接口 `GET /api/logs` |
| 营业统计 | 营收、订单数、客单价、储值消耗、复购率、每日营收、包厢利用率、分时段热度，ECharts 图表 |
| 运营规则与会员信用 | 新增 `t_sys_config`，9 项规则可在“包厢与价格 → 运营规则”由店长修改并立即生效：待支付超时分钟数、全额/半额退款提前小时数、半额档退款比例、开场前提醒分钟、释放前提醒分钟、迟到保留分钟、爽约限制次数（0 为不限）、限制预订天数；会员累计爽约达到限制次数后自动禁止预订 N 天（`t_member.no_show_count`、`blacklist_until`），店长可“解除限制”并清零爽约次数；规则修改、自动取消、自动爽约与解除限制均写入操作日志 |
| 验收关键场景 | 分时计费、包段阶梯、起步价、并发防重（50 并发仅 1 单成功）、续时冲突、换厢结转、跨零点、储值扣减与退差、优惠券门槛与核销、店长减免权限、改约补差/退差、临时离场、爽约自动处理与信用限制/解除、待支付超时自动取消、运营规则配置生效（退款比例 30% 实测）、存茶续存/盘点/报损/取回、存茶扣减、Redis 加锁/释放、各类型通知与已读均已实测 |

## 并发验证（scripts/concurrency_test.py）

脚本用 50 个线程通过 `threading.Barrier` 对齐后同时对“同一包厢、同一时段”发起订厢请求，验证 Redis 占位锁（`SET NX EX` + Lua 释放）与 `t_booking_slot` 唯一约束的双层防护：

```bash
python scripts/concurrency_test.py --threads 50
```

实测结果（2026-12-28，本机前后端 + Redis）：测试时段 2027-01-27 10:00~11:00、包厢 #1，**总耗时 83 ms，成功 1 单，失败 49 单**——其中 48 单被占位锁拦截（“该包厢当前有其他订单正在处理，请稍后重试”），1 单被时段占用校验拦截（“该包厢在所选时段已被预订，可改选：竹影、松风”），该时段最终只有 1 条订厢记录，无重复占位；脚本结束自动取消测试订单释放时段。

## 演示数据增强（scripts/seed_demo_data.py，可选）

基础演示数据（`data.sql`）包含 14 个员工账号（店长 1、店员 10、客服 3）、30 位会员与 10 间包厢：A101 云溪、A102 竹影、A103 松风、B201 听雨、B202 观澜、C301 栖月、C302 闻香、C303 听泉、C304 观山、C305 揽云（均配置 5 条分时价格规则与 1 条包段规则）。如需在答辩/演示时展示更饱满的统计图表与业务列表，可在服务启动后依次执行：

```bash
python scripts/seed_demo_data.py        # 第一批：前 5 间包厢 / 10 位会员的历史与在途数据
python scripts/seed_demo_data_more.py   # 第二批：新增 5 间包厢（6~10）与 20 位会员（11~30）的数据
```

脚本通过后端接口按真实计费引擎取价，并校验写入后的一致性。第一批向当前库追加：

- **历史已完成订厢** 99 单（2026-11-25 ~ 2026-12-30）：含各时段/工作日与周末分布、分时与包段两种计费方式、会员折扣、优惠券抵扣、店长减免、计时记录、账单与计费分段、时段占用与会话事件；
- **储值流水**：新会员（3~8、10）的充值记录与余额支付扣款前后余额保持一致，同时生成结账补差流水；
- **未来已支付预订** 8 单（今日、12-31、元旦及周末），**正在计时** 1 单（松风，周诗涵，演示核销开台与实时计时）；
- **存茶** 新增 9 罐：在存、临期（≤30 天）、已取回、报损、盘点调整（盘亏 5 克）各类型均有覆盖，并带取用流水；
- **优惠券** 13 张：未使用 8 张、已使用 3 张（关联历史账单）、已过期 2 张；
- **客服与同事会话**：李小红/王思远/陈雨桐/刘子豪/郑雅雯的客服咨询（含客服回复、已读/未读状态），以及客服↔店长、店长↔店员的同事会话。

第二批（`seed_demo_data_more.py`）向新包厢与新会员追加：
- **历史已完成订厢 104 单**（2026-12-08 ~ 2026-12-30）：覆盖 5 间新包厢各时段、周末与工作日、会员折扣、优惠券、店长减免、储值余额消费；
- **新会员储值**：15 位会员有充值、赠送与余额消费流水，7 位会员为纯在线支付；
- **新包厢未来预订 8 单** + **正在计时 1 单**（听泉，梁若曦）；
- **存茶 6 罐**（含临期、报损、盘点）与 **优惠券**（未使用 10、已使用 3、已过期 2）；
- **客服会话 3 个**（林子涵、马欣怡、许景行，含客服回复与未读）。

脚本幂等：历史订厢单号分别以 `BD`（第一批）/ `BE`（第二批）开头作为标记，重复执行会自动跳过；注入前请确认服务已启动且使用本仓库演示库。两批注入后全库数据规模约：**10 间包厢、30 位会员、220+ 订厢单、200+ 账单、16 罐存茶、28 张优惠券、12 个会话**。

## 仍未完成或简化处理的部分

- **支付（不接入真实支付，仅预留接口）**：按要求不接入微信支付、支付宝等任何真实支付系统，`/api/pay/**` 全部由 `MockPaymentGateway` 模拟通道处理（`mock-pay` 即时成功、退款即时成功，不产生真实资金流）；真实支付仅通过 `PaymentGateway` 接口预留扩展点（预下单/查单/关单/退款/前端调起参数/异步回调解析），接入时新增实现类并切换 `payment.provider` 即可，不改业务层、接口协议、数据库表与小程序调用方式，仓库中不包含任何真实支付商的签名/证书/回调验签代码。顾客网页端订厢在线支付（`POST /api/bookings/{id}/pay` `payMethod=ONLINE`）与自助充值（`POST /api/members/me/recharge`）已统一走 `PaymentService`/`PaymentGateway` 生成支付单与退款单（当前为模拟通道即时成功）；员工在运营台代客收款与网页端储值余额支付保持原有逻辑。自助选茶订单的在线支付目前仍为模拟支付逻辑，未纳入统一支付单。
- **即时通讯**：文字消息采用 1~5 秒轮询刷新，未引入 WebSocket 长连接；不支持语音/视频通话；图片、文件、快捷话术等富媒体消息未支持。
- **短信通道与站内通知**：验证码服务默认使用**演示模式**（`SMS_MOCK_ENABLED=true`）：不真正发短信，验证码通过接口 `devCode` 返回并自动填入页面，同时写入后端日志；接入阿里云/腾讯云等真实短信网关需实现 `SmsSender` 并关闭演示模式（关闭后当前代码会提示短信通道未配置，避免假发送）。站内通知仍仅支持 `t_notification`，短信、微信模板消息未接入。
- **多门店 / 加盟管控**：系统面向单店与小型连锁，未做多门店数据隔离与总部管控。
- **智能门锁 / 电控联动**：无硬件设备，未实现扫码开门与自动断电；已在接口需求中作预留。
- **优惠券自动到期提醒 / 批量发券**：优惠券到期在查询与核销时判断并置为已过期，未做独立的到期提醒任务与批量营销发券。

## 关键接口（节选）

- `POST /api/auth/login` 员工账号 / 会员手机号密码登录；`POST /api/auth/wx-login` 微信小程序登录与首次手机号绑定（`{code, phone?, password?}`，未绑定返回 `needBind:true`）；`POST /api/auth/sms/send` 发送验证码（`{phone, scene:"REGISTER"|"RESET"}`，演示模式返回 `devCode`）；`POST /api/auth/register` 会员注册（`{phone, code, password, nickname?}`，成功自动登录返回 token 与会员信息）；`POST /api/auth/password/reset` 找回密码（`{phone, code, newPassword}`，成功后旧 token 失效；网页独立找回密码页 `/forgot-password` 调用）；`POST /api/auth/change-password` 已登录用户修改密码（`{oldPassword, newPassword}`，返回新 token，旧会话全部失效）
- `GET /api/rooms`、`POST/PUT /api/rooms`、`GET /api/rooms/{id}/price`、`POST /api/rooms/{id}/rules`、`PUT /api/rooms/{id}/package` 包厢与价格
- `GET /api/bookings/available`、`POST /api/bookings/quote`、`POST /api/bookings`、`POST /api/bookings/{id}/pay`、`POST /api/bookings/{id}/reschedule`、`POST /api/bookings/{id}/cancel`
- `POST /api/sessions/checkin`、`GET /api/sessions/active`、`POST /api/sessions/{id}/leave`、`POST /api/sessions/{id}/return`、`GET /api/sessions/{id}/extend-info`、`POST /api/sessions/{id}/extend`、`POST /api/sessions/{id}/change-room`、`POST /api/sessions/{id}/checkout`（可带 `couponId`、`manualDiscount`、`adjustReason`）
- `GET /api/bills`、`GET /api/bills/{id}`
- `GET /api/coupons?memberId=`、`GET /api/coupons/me`、`POST /api/coupons`
- `GET/POST /api/tea`（POST 员工可为任意会员登记，顾客自助寄存仅能为本人）、`POST /api/tea/{id}/consume`、`GET /api/tea/{id}/usages`、`GET /api/tea/reminders`、`POST /api/tea/{id}/renew`、`POST /api/tea/{id}/take-back`、`POST /api/tea/{id}/loss`、`POST /api/tea/{id}/inventory`
- `POST /api/members/{id}/recharge`（员工充值）、`GET /api/members/recharge-packages`（充值档位）、`POST /api/members/me/recharge`（顾客自助充值）、`POST /api/members/{id}/reset-credit`（店长解除预订限制并清零爽约次数）、`GET /api/members/me`
- `GET /api/pay/config`（公开：当前支付通道 `mode/payMode/provider`、`mock`、可用渠道与小程序登录模式 `loginMode`）、`POST /api/pay/orders`（统一支付下单：`{bizType:"BOOKING",bizId,channel:"JSAPI"}` 或 `{bizType:"RECHARGE",amount,channel:"JSAPI"}`）、`GET /api/pay/orders/{payNo}`（查单；真实通道预留主动查单补单）、`POST /api/pay/orders/{payNo}/mock-pay`（模拟支付成功，仅模拟通道可用）、`POST /api/pay/orders/{payNo}/refund`（仅店长：退款 `{amount?,reason?}`）；真实支付异步回调地址为预留项，接入时新增并加入鉴权白名单
- `GET/PUT /api/config`（运营规则列表 / 修改，仅店长可改）
- `GET /api/store/status`（公开：店铺营业状态与营业时间 08:00–22:00）、`PUT /api/store/status`（仅店长：`{resting:true|false, reason?}` 切换店铺休息/恢复营业；休息期间新预订、改约、可订查询与开台返回业务提示）
- `GET /api/stats/overview?from=&to=`、`GET /api/logs?limit=30`（店长）
- `GET /api/recommendations/rooms?memberId=&startTime=&limit=`（注意力机制包厢推荐：顾客返回本人结果，员工可传 `memberId`；`startTime` 为意向到店时间用于场景注意力；`limit` 默认 3；返回 `profile` 画像、`attentionFocus` 历史注意力权重与 `items` 推荐列表（含 `match`、`reason`、`tags`、`factors`、`priceFrom`、`packagePrice`））
- `GET /api/notifications/conversations`（会话列表；客服角色返回空，只保留聊天会话）、`GET /api/notifications/conversation?bizType=&bizId=`（会话详情，打开即标已读）、`GET /api/notifications`、`GET /api/notifications/unread-count`（系统通知未读 + 客服会话未读；客服角色只计客服会话未读）、`POST /api/notifications/{id}/read`、`POST /api/notifications/read-all`、`POST /api/notifications/run-tasks`（员工触发一轮检查，返回待支付超时取消/开场提醒/释放提醒/超时/存茶临期/爽约数量）
- `GET /api/staff`、`POST /api/staff`、`PUT /api/staff/{id}/status`、`PUT /api/staff/{id}/password`（仅店长：员工列表 / 新增员工 / 启用停用 / 重置员工密码 `{password}`，重置后旧会话失效并解除登录锁定）
- `GET /api/chat/conversations`（会话列表，含未读数：客服返回全部顾客会话+自己参与的同事会话；店长/店员仅返回自己参与的同事会话）、`POST /api/chat/service`（顾客进入自己的客服会话，不存在则创建）、`POST /api/chat/conversations`（员工发起会话：`{type:"INTERNAL",staffId}` 发起同事会话（所有员工可用，含客服↔店员↔店长）；`{type:"SERVICE",memberId}` 联系顾客（仅客服，其他员工返回 403））、`GET /api/chat/conversations/{id}`（对话详情，打开即标已读；本人发出的消息返回 `read` 已读/未读标记；非客服访问顾客会话返回 403）、`POST /api/chat/conversations/{id}/messages`（发送文字消息；内容审核不通过时返回 `422` 与警告文案，消息不发送并写入 `t_message_audit`）、`POST /api/chat/read-all`、`GET /api/chat/contacts`（员工：返回其他员工列表（含角色、手机号，供按角色/姓名/手机号搜索）；客服额外返回顾客列表）
- `GET /api/audit/messages?limit=`（仅店长：最近被审核拦截的消息记录，`limit` 1~200 默认 50）
- `GET /api/store-tea/items`（店内茶品与库存，顾客仅见上架茶品，员工见全部，含 `servings`/`stockStatus`）、`POST /api/store-tea/items`、`PUT /api/store-tea/items/{id}`（员工：新增/编辑/上下架）、`POST /api/store-tea/items/{id}/stock-in`（入库 `{grams,remark}`）、`POST /api/store-tea/items/{id}/inventory`（盘点 `{actualGrams,remark}`）、`POST /api/store-tea/items/{id}/loss`（报损 `{grams,remark}`）、`GET /api/store-tea/items/{id}/logs`（库存流水）
- `POST /api/store-tea/orders`（仅顾客：自助选茶下单 `{itemId,qty,payMethod,remark}`，原子扣库存）、`GET /api/store-tea/orders`（顾客查本人、员工查全部）、`POST /api/store-tea/orders/{id}/serve`（员工出茶）、`POST /api/store-tea/orders/{id}/cancel`（取消待出茶订单并退回库存/退款）

## 数据库表

共 29 张表：`t_member`、`t_staff`、`t_room`、`t_price_rule`、`t_package_rule`、`t_booking`、`t_booking_slot`、`t_usage_session`、`t_session_event`、`t_bill`、`t_billing_segment`、`t_wallet_transaction`、`t_tea_storage`、`t_tea_usage`、`t_operation_log`、`t_notification`、`t_coupon`、`t_sys_config`、`t_chat_conversation`、`t_chat_message`、`t_chat_read`、`t_message_audit`、`t_tea_item`、`t_tea_stock_log`、`t_tea_order`、`t_member_openid`、`t_payment_order`、`t_payment_refund`、`t_store_status`（`t_store_status` 为店铺营业状态表（单行 id=1：is_open 1 营业 / 0 休息、休息原因、操作人与更新时间）；`t_chat_*` 三张为客服会话：会话、消息、已读游标；`t_tea_item` 为店内自营茶品与实时库存表（每份价格、每份克数、库存克数、上下架）；`t_tea_stock_log` 为店内茶叶库存流水（入库/售出/报损/盘点/取消退回）；`t_tea_order` 为自助选茶订单表（会员、茶品×份数、克数、金额、支付方式、去向包厢、状态待出茶/已出茶/已取消）；`t_message_audit` 为消息审核拦截记录表（发送人、会话、原文、违规类别、命中词、警告文案、时间）；`t_member_openid` 为会员微信小程序 openid 绑定表（openid 与 member_id 均唯一）；`t_payment_order` 为统一支付订单（支付单号唯一，记录业务类型/金额/渠道/状态/微信交易号/已付金额）；`t_payment_refund` 为支付退款记录（退款单号唯一，记录退款金额/状态/微信退款单号）；`t_chat_conversation.member_id` 唯一键保证每位会员一条客服会话，`staff_low_id + staff_high_id` 唯一键保证两位员工之间只有一条同事会话；`t_staff.role` 新增 `CUSTOMER_SERVICE` 客服类别，`data.sql` 以 `INSERT IGNORE` 追加演示客服账号 `kefu`；启动时 `schema.sql` 自动建表，旧库无需手工迁移；语音通话功能已移除，原 `t_chat_call`、`t_chat_signal` 两张表不再创建，旧库可执行 `DROP TABLE IF EXISTS t_chat_signal, t_chat_call;` 清理）。字段与需求文档 7.1 节的数据表设计一致，其中：`t_usage_session` 为支持换厢结转补充了 `billing_start_time`、`transfer_minutes`、`transfer_amount`；`t_booking` 补充了 `use_package`、`paid_amount`、`pay_method`、`refund_amount`；`t_bill` 补充了 `adjust_reason`、`adjust_by`；`t_notification` 补充了 `biz_type`、`biz_id`（会话归属对象，用于消息按订厢单/存茶罐/账户聚合，旧库需执行 `ALTER TABLE t_notification ADD COLUMN biz_type VARCHAR(20) NULL, ADD COLUMN biz_id BIGINT NULL, ADD KEY idx_notify_biz (biz_type, biz_id);`）；`t_member` 补充了 `no_show_count`、`blacklist_until`（旧库需执行 `ALTER TABLE t_member ADD COLUMN no_show_count INT NOT NULL DEFAULT 0, ADD COLUMN blacklist_until DATETIME NULL;`）；`t_sys_config` 为运营规则配置表，启动时自动建表并写入默认值（`INSERT IGNORE`，不会覆盖已修改的值）。

## 参考文档

- `docs/微信小程序与支付接入说明.md`：微信小程序导入与登录绑定流程、统一支付接口（模拟支付）、`PaymentGateway` 真实支付扩展指南、本地模拟联调步骤、已知限制
- `docs/reference/参考-调研分析工具清单.md`：文献检索入口清单与用法
- `docs/reference/参考-可供参考的论文清单.md`：检索整理的可参考论文（R1–R24 + 待核对线索），本轮的“运营规则可配置、待支付超时自动释放、爽约信用限制、并发测试”即对应其中 R7/R8/R9/R20 等条目
