/**
 * 小程序全局配置
 *
 * baseUrl 默认指向本地后端 http://localhost:8080：
 *  - 微信开发者工具本地调试：project.config.json 已设置 "urlCheck": false，
 *    并在「详情 → 本地设置」中勾选“不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书”即可访问。
 *  - 真机调试 / 体验版 / 正式发布：必须改成已在微信公众平台「开发管理 → 开发设置 → 服务器域名」
 *    中配置过的、已完成 ICP 备案的 HTTPS 域名（例如 https://tea.example.com），
 *    否则真机会拦截 http 及未备案域名请求。
 *  - 真机同样依赖 /api/pay/config 返回的 mode：mock 模式不会调起真实微信支付，正式收款需配置真实商户参数。
 */
const baseUrl = 'http://localhost:8080';

module.exports = {
  // 后端服务地址（末尾不要带 /）
  baseUrl: baseUrl,
  // 本地存储 key
  storageKeys: {
    token: 'tea_token',
    user: 'tea_user',
    mockCode: 'wx_mock_code'
  },
  // 网络请求超时（毫秒）
  requestTimeout: 20000,
  // 统一支付
  pay: {
    channel: 'JSAPI',
    pollInterval: 1500, // 支付结果轮询间隔
    pollMaxTimes: 10 // 最多轮询次数
  },
  // 客服对话轮询间隔（毫秒）
  chatPollInterval: 4000,
  // 消息中心列表静默轮询间隔（毫秒）
  messagePollInterval: 5000,
  // 订厢规则
  booking: {
    stepMinutes: 30, // 时间最小刻度
    maxAdvanceDays: 30 // 可选日期范围：今天起 30 天内
  }
};
