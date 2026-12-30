# 共享茶室 · 原生微信小程序客户端

原生 WXML / WXSS / JS / JSON 实现，**不依赖 uni-app、不使用 npm 构建、不引入组件库或图片资源**。后端为同仓库 `backend/`（Spring Boot，默认 `http://localhost:8080`）。

## 一、如何运行

1. 打开微信开发者工具 → 导入项目 → 目录选择本文件夹 `tea-room-system/miniprogram`。
2. AppID：`project.config.json` 中默认是占位 `"touristappid"`（游客模式 / 测试号也可运行）；正式发布请替换为已备案的小程序 AppID。`project.private.config.json` 未提交，可自行在本地生成。
3. 本地联调：`project.config.json` 已设置 `"urlCheck": false`；如仍提示域名不合法，在开发者工具「详情 → 本地设置」勾选“不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书”。`utils/config.js` 的 `baseUrl` 默认为 `http://localhost:8080`。
4. 真机 / 体验版 / 正式版：必须把 `utils/config.js` 的 `baseUrl` 改成**已 ICP 备案的 HTTPS 域名**，并在小程序管理后台「开发管理 → 设置 → 服务器域名 → request 合法域名」中加入该域名；`http` 或未配置域名会被真机拦截。
5. 登录与支付模式由后端 `GET /api/pay/config` 返回，且**两者相互独立**：`loginMode` 为 `MOCK` / `WECHAT` 决定登录取 code 的方式（本地稳定设备码 / `wx.login()`）；`payMode` 当前固定为 `MOCK`——**后端不接入真实支付系统，统一走模拟支付通道（MockPaymentGateway）**，创建支付单返回的 `order.mock` 恒为 `true`，客户端调用 `mock-pay` 完成支付。`order.mock === false` 且返回 `payParams` 时走 `wx.requestPayment` 的分支已作为真实支付预留协议保留，后端接入真实 `PaymentGateway` 后无需修改小程序即可生效。真实微信登录需另行配置后端 `WECHAT_APP_ID` / `WECHAT_APP_SECRET` 与正式小程序 AppID。

## 二、目录结构

```
miniprogram/
├── app.js / app.json / app.wxss          # 全局入口、页面与 tabBar 注册、全局样式
├── project.config.json                    # 开发者工具配置（urlCheck:false、appid 占位）
├── sitemap.json
├── README.md
├── utils/
│   ├── config.js                          # baseUrl、轮询间隔等配置
│   ├── request.js                         # wx.request 封装：Promise / token / code!=0 toast / 401 跳登录 / silent
│   ├── auth.js                            # 登录态、页面守卫、模拟设备码 wx_mock_code
│   ├── format.js                          # 金额两位小数、日期时间、字典与时长格式化
│   ├── pay.js                             # 统一支付：创建支付单 → mock-pay（当前模拟）或 wx.requestPayment（真实支付预留）→ 轮询查单
│   └── tabbar.js                          # 底部导航“消息”未读角标
└── pages/
    ├── login/login                        # 微信一键登录 + 首次绑定 + 手机号密码登录 + 注册会员
    ├── index/index                        # 首页 / 会员概览 / 入口卡片 / 未读角标（tab）
    ├── booking/booking                    # 选日期与起止时间、查询可订、选包厢、双价报价、下单并支付（tab）
    ├── orders/orders                      # 订单列表、去支付、取消预订、入场码（tab）
    ├── messages/messages                  # 聊天会话 + 系统通知会话、联系客服、全部已读（tab）
    ├── chat/chat                          # 客服对话、气泡、发送、4 秒轮询
    ├── notify/notify                      # 系统通知会话详情（打开即已读）
    ├── mine/mine                          # 会员信息、充值档位/自定义金额、统一支付、余额流水、退出登录（tab）
    └── tea/tea                            # 我的存茶列表（罐号、茶名、品类、剩余克数、状态、到期/临期提示）
```

tabBar（纯文字，无图片）顺序：首页 / 订厢 / 订单 / 消息 / 我的。存茶、对话、通知详情为普通页面，通过导航进入。

## 三、关键实现说明

### 1. 登录（`pages/login`、`utils/auth.js`）
- **注册会员**：登录页“注册新账号”进入注册面板，手机号 → 获取验证码（`POST /api/auth/sms/send {phone, scene:'REGISTER'}`，演示环境返回 `devCode` 并自动填入）→ 昵称选填、设置密码/确认密码 → `POST /api/auth/register` 注册成功自动登录，并静默调用 `/api/auth/wx-login {code, phone, password}` 绑定当前微信，之后可一键登录。
- 登录页不提供“找回密码”入口（后端 `/api/auth/password/reset` 与 `RESET` 验证码能力仍保留，未在页面展示）。
- 页面 `onLoad` 先调用 `GET /api/pay/config`（`utils/pay.getPayConfig`），按 `loginMode` 决定取 code 的方式（与支付是否模拟无关；旧后端未返回 `loginMode` 时回退为 `mock ? 'MOCK' : 'WECHAT'`）。
- **微信一键登录**：`loginMode === 'MOCK'` 时用本地持久化的稳定设备码（storage key `wx_mock_code`，形如 `mock_xxx`）作为 `code`；`loginMode === 'WECHAT'` 时调用 `wx.login()` 取 code；然后 `POST /api/auth/wx-login { code }`。
- 返回 `needBind: true` 时切换到绑定面板（手机号 + 密码），提交时**重新取 code**（真实模式重新 `wx.login` 拿新 code；mock 模式为同一稳定设备码），再调用 `POST /api/auth/wx-login { code, phone, password }` 完成绑定并登录。
- 登录页右上角模式标签：登录与支付都为模拟显示“演示模式”，都为真实显示“微信模式”，一真一模拟显示“混合模式”，底部文案分别说明当前登录方式与支付方式。
- 备用入口：`POST /api/auth/login { account, password }`（仅顾客账号，非 CUSTOMER 角色会被拒绝进入）。
- 登录成功后保存 `token`（`tea_token`）与精简用户信息（`tea_user`），`wx.switchTab` 进入首页。所有页面 `onLoad/onShow` 通过 `auth.ensureLogin()` 守卫：无 token 时 `wx.reLaunch` 到登录页（1.5 秒内防重复跳转）。
- 退出登录：`POST /api/auth/logout` 后清理本地登录态并回到登录页。

### 2. 网络层（`utils/request.js`）
- `Authorization: Bearer <token>` 自动注入；统一解析 `{ code, message, data }`，`code === 0` 才 resolve `data`。
- 业务 `code !== 0`：默认 toast `message` 并 reject；`options.silent = true` 时不弹 toast（由页面展示内联错误）。
- 业务 `code === 401` 或 HTTP 401：清除登录态并跳转登录页；网络失败/超时给出中文提示。

### 3. 订厢与双价（`pages/booking`、`pages/orders`）
- 日期用 `picker mode="date"`，开始时间、结束时间各用独立的 `picker mode="time"`（不会合并同时弹出）。时间严格校验 30 分钟刻度（分钟必须为 00 或 30）、结束晚于开始、开始晚于当前时间，且仅支持当天内时段。
- 查询：`GET /api/bookings/available?start=&end=`；选中包厢后并行调用两次 `POST /api/bookings/quote`（`usePackage:false` 与 `true`）。
- 双价卡片同时展示分时价与包段价（包段报价失败或 `packageUsed=false` 时只展示分时价并说明“未配置包段价”）。**只有严格更便宜才标“更省”**，价格相同不标；默认选中更省的一种（价格相同默认分时），可点击卡片手动切换。金额一律两位小数，展示原价、会员优惠、分段明细、时长与应付。
- 提交：`POST /api/bookings` 创建订单后直接调用统一支付（`bizType: 'BOOKING'`，金额由服务端订单决定）。按支付结果提示：
  - `SUCCESS`：提示“支付成功”并展示入场码，跳转订单页；
  - `PENDING`：提示“支付结果确认中，请稍后在订单中查看”；
  - `CANCELLED`：提示已取消支付，订单保留在“我的订单”可继续支付；
  - `FAILED`：提示失败原因，订单保留在“我的订单”。
- 订单页：状态标签（0 待支付 / 1 已支付 / 2 已核销 / 3 已完成 / 4 已取消 / 5 已爽约）、入场码（已支付/已核销）、已支付订单“去支付”、待支付/已支付订单“取消预订”（确认弹窗后 `POST /api/bookings/{id}/cancel { reason: '顾客取消' }` 并提示退款金额）、下拉刷新与 `onShow` 刷新。

### 4. 统一支付（`utils/pay.js`）
- 创建支付单：`POST /api/pay/orders`，订厢 `{ bizType:'BOOKING', bizId, channel:'JSAPI' }`，充值 `{ bizType:'RECHARGE', amount, channel:'JSAPI' }`。
- 订单 `mock === true`（当前全部）：调用 `POST /api/pay/orders/{payNo}/mock-pay`（body `{}`），查询支付单确认成功。
- 订单 `mock === false`（真实支付预留分支，当前后端不会返回）：调用 `wx.requestPayment(payParams)`；成功后每 1.5 秒轮询 `GET /api/pay/orders/{payNo}`，最多 10 次，直到 `status === 'SUCCESS'`；`CLOSED / FAILED / REFUNDED` 视为失败；次数耗尽仍非终态返回 `PENDING`（提示“支付结果确认中，请稍后在订单中查看”）；用户取消返回 `CANCELLED`。网络抖动继续重试。
- 载入时的 `GET /api/pay/config` 仅用于登录方式判断（`loginMode`）；支付路径最终依据创建支付单后返回的 `order.mock`（当前固定为 `true`，模拟支付）。

### 5. 充值（`pages/mine`）
- 档位来自 `GET /api/members/recharge-packages`（失败时展示与后端一致的默认档位：200/500/1000/2000）；点击档位即选中，或在自定义输入框输入金额（`type="digit"`，输入时自动过滤非数字、限制整数最多 5 位与小数最多 2 位）。
- 校验：1 ~ 20000 元、最多两位小数；不满足时内联提示并禁用按钮。
- 支付成功后重新拉取 `GET /api/members/me` 与 `GET /api/members/me/transactions`，刷新余额与流水；取消/失败/PENDING 均有明确提示。

### 6. 消息、客服与系统通知（`pages/messages`、`pages/chat`、`pages/notify`）
- 消息中心合并 `GET /api/chat/conversations` 与 `GET /api/notifications/conversations`，按最后时间倒序；展示未读数、时间摘要与类型标签；顶部“联系客服”调用 `POST /api/chat/service` 后进入对话页；“全部已读”调用 `POST /api/notifications/read-all` 与 `POST /api/chat/read-all`。
- 顾客端未读总数取 `GET /api/notifications/unread-count`（后端已合并系统通知 + 客服会话未读），首页 `onShow`/下拉刷新更新，并同步到底部导航“消息”角标；消息中心列表每 5 秒静默轮询，`onHide/onUnload` 清理定时器。
- 对话页：`GET /api/chat/conversations/{id}`，每 4 秒轮询一次，`onHide` 暂停、`onUnload` 清理定时器；发送 `POST /api/chat/conversations/{id}/messages { content }` 后在本地按 id 去重合并，轮询旧数据不会覆盖刚发送的消息。无 id 进入时先 `POST /api/chat/service` 获取自己的客服会话。
- 气泡：我 = 深绿右侧 + “我”；对方 = 白色左侧。客服标签：`detail.type === 'SERVICE' && senderType === 'STAFF'` 时显示 `客服 · ${senderName}（${senderPhone}）`，无电话省略括号；自己消息显示“我”。
- 通知详情：`GET /api/notifications/conversation?bizType=&bizId=`（打开即已读），按时间线展示标题、内容、时间与日期分隔；按 `bizType` 提供“查看我的订单 / 查看我的存茶 / 去充值”入口。

### 7. 存茶（`pages/tea`）
- `GET /api/tea`，展示罐号、茶名、品类、剩余克数（去尾零）、入库克数、在存进度、状态标签、寄存日期、到期日与临期/过期提示。
- 临期判断：`status === 1` 且（后端 `nearExpire === true` 或 `daysLeft <= 30`）；`daysLeft` 缺失时按 `expireDate` 前端兜底计算；`status !== 1` 显示“已取回 / 已报损”。

## 四、静态校验（可复现）

在仓库根目录执行（Node.js 可用）：

```powershell
$mp = "miniprogram"
# 1) 所有 .js 语法检查
Get-ChildItem -Path $mp -Recurse -Filter *.js | ForEach-Object { node.exe --check $_.FullName; if ($LASTEXITCODE -ne 0) { throw "syntax error: $($_.FullName)" } }
# 2) 所有 .json 解析校验
Get-ChildItem -Path $mp -Recurse -Filter *.json | ForEach-Object { Get-Content $_.FullName -Raw -Encoding UTF8 | ConvertFrom-Json | Out-Null }
```

另外建议在 Node 中检查 `app.json` 中每个页面的 `.js/.json/.wxml/.wxss` 四件套是否存在，以及 WXML 标签是否闭合（本次交付时已执行，见交付报告）。

## 五、已知限制

- 订厢页使用“单个日期 + 开始/结束时间”的选择方式，**仅支持当天内时段**，跨天（如 23:00 ~ 次日 01:00）需分开预订；未实现改约、优惠券、到店核销、续时/结账等网页端高级功能（后端接口存在，但不在本次小程序需求内）。
- 小程序端不提供存茶自助登记、取用、续存、取回操作，仅展示 `/api/tea` 列表；操作由门店在员工端完成。
- 系统通知详情页只读（后端无回复通知接口）。
- 支付不接入真实支付系统：全部走模拟支付（`mock-pay`）；真实支付仅在后端通过 `PaymentGateway` 接口预留，当前无真实商户参数/证书/回调，`wx.requestPayment` 分支仅作为预留协议保留。真实微信登录需要：正式 AppID + AppSecret、已备案 HTTPS 域名且配置 request 合法域名；本地模拟登录无需这些配置。`touristappid` 无法使用真实微信登录。
- 未使用图片资源：品牌 Logo、入口图标、头像均为文字 + CSS 渐变图形；tabBar 为纯文字。
- 未在微信开发者工具 / 真机中运行（本次仅做静态校验，未启动后端、未联调）；模拟器/真机首次导入时如遇基础库差异，请以开发者工具编译结果为准。
