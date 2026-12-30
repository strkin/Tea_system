/**
 * 统一支付工具
 *
 * 当前后端不接入真实支付系统，仅启用模拟支付通道（MockPaymentGateway），创建支付单返回 mock === true：
 *  1. POST /api/pay/orders  { bizType: 'BOOKING', bizId, channel: 'JSAPI' }
 *                       或 { bizType: 'RECHARGE', amount, channel: 'JSAPI' }
 *  2. 模拟单（mock === true，当前全部）：POST /api/pay/orders/{payNo}/mock-pay（body {}）完成支付
 *  3. 真实单（mock === false，真实支付预留分支）：wx.requestPayment(payParams)
 *       后端接入真实 PaymentGateway 后，只要支付单返回 mock === false 且 payParams 非空，本分支即自动生效
 *       成功后轮询 GET /api/pay/orders/{payNo}（每 1.5 秒一次、最多 10 次）直到 status === 'SUCCESS'
 *       轮询耗尽仍非终态 → PENDING（“支付结果确认中，请稍后在订单中查看”）
 *       用户取消支付 → CANCELLED
 *
 * unifiedPay 始终 resolve 结构化结果，不向页面抛异常：
 *  { status: 'SUCCESS' | 'PENDING' | 'CANCELLED' | 'FAILED', payNo, order, message, code }
 */
const api = require('./request');
const config = require('./config');

function sleep(ms) {
  return new Promise(function (resolve) {
    setTimeout(resolve, ms);
  });
}

let cachedConfig = null;

/**
 * 读取 /api/pay/config（登录前判断模式用），force=true 时强制刷新缓存
 * 后端返回示例：{ mode, mock, payMode, loginMode, appId, channels, currency, notifyConfigured }
 * 注意：登录模式（loginMode）与支付模式（payMode / mock）相互独立：
 *  - loginMode === 'MOCK'  → 登录使用本地稳定设备码 wx_mock_code
 *  - loginMode === 'WECHAT' → 登录使用 wx.login() 的 code
 *  - 支付是否模拟由创建支付单后返回的 order.mock 决定，与这里无关
 * 旧版后端只返回 { mode, mock } 时：loginMode 回退为 mock ? 'MOCK' : 'WECHAT'。
 */
function getPayConfig(force) {
  if (cachedConfig && !force) return Promise.resolve(cachedConfig);
  return api.get('/api/pay/config', null, { silent: true }).then(function (data) {
    const cfg = data || {};
    const payMode = cfg.payMode || cfg.mode || 'MOCK';
    const payMock = typeof cfg.mock === 'boolean' ? cfg.mock : payMode === 'MOCK';
    const loginMode = cfg.loginMode || (payMock ? 'MOCK' : 'WECHAT');
    cachedConfig = {
      mode: payMode,
      payMode: payMode,
      loginMode: loginMode,
      mock: payMock, // 兼容字段：表示支付是否模拟
      payMock: payMock,
      loginMock: loginMode === 'MOCK',
      appId: cfg.appId || ''
    };
    return cachedConfig;
  });
}

function getOrder(payNo) {
  return api.get('/api/pay/orders/' + encodeURIComponent(payNo), null, { silent: true });
}

/** 调起微信支付；resolve 表示用户支付成功，reject { cancelled, message } */
function requestPayment(params) {
  return new Promise(function (resolve, reject) {
    if (!params || !params.timeStamp || !params.nonceStr || !params.package || !params.paySign) {
      reject({ cancelled: false, message: '支付参数不完整，无法调起微信支付' });
      return;
    }
    if (typeof wx.requestPayment !== 'function') {
      reject({ cancelled: false, message: '当前环境不支持微信支付' });
      return;
    }
    wx.requestPayment({
      timeStamp: String(params.timeStamp),
      nonceStr: params.nonceStr,
      package: params.package,
      signType: params.signType || 'RSA',
      paySign: params.paySign,
      success: function () {
        resolve();
      },
      fail: function (err) {
        const errMsg = (err && err.errMsg) || '';
        const cancelled = /cancel/i.test(errMsg);
        reject({
          cancelled: cancelled,
          message: cancelled ? '已取消支付' : '微信支付失败' + (errMsg ? '：' + errMsg : ''),
          raw: err
        });
      }
    });
  });
}

/**
 * 轮询支付单，每 interval 毫秒查一次，最多 maxTimes 次。
 * 返回 { status: 'SUCCESS' | 'FAILED' | 'PENDING', payNo, order, message }
 */
function waitForResult(payNo) {
  const interval = config.pay.pollInterval;
  const maxTimes = config.pay.pollMaxTimes;
  let attempt = 0;
  let lastOrder = null;

  function next() {
    if (attempt >= maxTimes) {
      return Promise.resolve({ status: 'PENDING', payNo: payNo, order: lastOrder });
    }
    attempt += 1;
    return sleep(interval)
      .then(function () {
        return getOrder(payNo);
      })
      .then(function (order) {
        lastOrder = order || null;
        const status = order && order.status;
        if (status === 'SUCCESS') {
          return { status: 'SUCCESS', payNo: payNo, order: order };
        }
        if (status === 'CLOSED' || status === 'FAILED' || status === 'REFUNDED') {
          return {
            status: 'FAILED',
            payNo: payNo,
            order: order,
            message: '支付未成功，请稍后在订单中查看'
          };
        }
        return next();
      })
      .catch(function (e) {
        if (e && e.code === 401) {
          return { status: 'FAILED', payNo: payNo, message: '登录已过期，请重新登录', code: 401 };
        }
        // 网络抖动或服务端回调尚未落库：继续下一次轮询
        return next();
      });
  }

  return next();
}

/**
 * 统一支付入口
 * @param {Object} biz
 *   BOOKING：{ bizType: 'BOOKING', bizId, channel? }
 *   RECHARGE：{ bizType: 'RECHARGE', amount, channel? }
 */
function unifiedPay(biz) {
  const input = biz || {};
  const payload = {
    bizType: input.bizType,
    channel: input.channel || config.pay.channel
  };
  if (input.bizType === 'BOOKING') {
    payload.bizId = input.bizId;
  } else if (input.bizType === 'RECHARGE') {
    payload.amount = input.amount;
  } else {
    return Promise.resolve({ status: 'FAILED', message: '不支持的支付业务类型' });
  }

  return api
    .post('/api/pay/orders', payload, { silent: true })
    .catch(function (e) {
      return { __error: true, code: e && e.code, message: (e && e.message) || '创建支付单失败' };
    })
    .then(function (order) {
      if (order && order.__error) {
        return {
          status: 'FAILED',
          code: order.code,
          message: order.code === 401 ? '登录已过期，请重新登录' : order.message || '创建支付单失败'
        };
      }
      if (!order || !order.payNo) {
        return { status: 'FAILED', message: '创建支付单失败：未返回支付单号' };
      }
      const payNo = order.payNo;

      // 支付单已是终态
      if (order.status === 'SUCCESS') {
        return { status: 'SUCCESS', payNo: payNo, order: order };
      }
      if (order.status === 'CLOSED' || order.status === 'FAILED' || order.status === 'REFUNDED') {
        return { status: 'FAILED', payNo: payNo, order: order, message: '支付单状态异常，请稍后重试' };
      }

      // ---------- 模拟支付 ----------
      if (order.mock === true) {
        return api
          .post('/api/pay/orders/' + encodeURIComponent(payNo) + '/mock-pay', {}, { silent: true })
          .then(function (paid) {
            // mock-pay 返回更新后的支付单且已成功 → 直接成功
            if (paid && paid.status === 'SUCCESS') {
              return { status: 'SUCCESS', payNo: payNo, order: paid };
            }
            // mock-pay 返回其他状态或空数据：再查一次支付单确认
            return getOrder(payNo)
              .then(function (detail) {
                if (detail && detail.status === 'SUCCESS') {
                  return { status: 'SUCCESS', payNo: payNo, order: detail };
                }
                // mock-pay 已返回 code=0 但查询尚未同步：继续走轮询确认
                return waitForResult(payNo);
              })
              .catch(function () {
                // mock-pay 已成功（code=0），仅是查询支付单失败：按成功处理
                return { status: 'SUCCESS', payNo: payNo, order: paid || null };
              });
          })
          .catch(function (e) {
            return {
              status: 'FAILED',
              payNo: payNo,
              code: e && e.code,
              message: e && e.code === 401 ? '登录已过期，请重新登录' : (e && e.message) || '模拟支付失败'
            };
          });
      }

      // ---------- 真实支付（预留：后端接入真实 PaymentGateway 后返回 mock=false + payParams 时生效） ----------
      if (!order.payParams) {
        return { status: 'FAILED', payNo: payNo, message: '支付参数缺失，无法调起微信支付' };
      }
      return requestPayment(order.payParams).then(
        function () {
          return waitForResult(payNo).then(function (result) {
            if (result.status === 'PENDING') {
              result.message = '支付结果确认中，请稍后在订单中查看';
            }
            return result;
          });
        },
        function (err) {
          return {
            status: err && err.cancelled ? 'CANCELLED' : 'FAILED',
            payNo: payNo,
            message: (err && err.message) || '支付失败，请稍后重试'
          };
        }
      );
    });
}

module.exports = {
  getPayConfig: getPayConfig,
  unifiedPay: unifiedPay,
  waitForResult: waitForResult,
  getOrder: getOrder
};
