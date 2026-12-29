/**
 * 网络请求封装（wx.request + Promise）
 *  - 自动拼接 baseUrl，自动携带 Authorization: Bearer <token>
 *  - 后端统一返回 { code, message, data }：code === 0 才 resolve(data)
 *  - code !== 0：默认 toast 提示 message 并 reject({ code, message })
 *  - 401（HTTP 状态或业务 code）：清登录态并跳转登录页
 *  - options.silent = true 时不弹出错误 toast（页面自行展示错误状态）
 */
const config = require('./config');
const auth = require('./auth');

function showErrorToast(message) {
  const title = message ? String(message) : '请求失败';
  wx.showToast({ title: title, icon: 'none', duration: 2200 });
}

function makeError(code, message) {
  return { code: code, message: message };
}

function handleUnauthorized(message, silent) {
  auth.clearAuth();
  if (!silent) showErrorToast(message || '登录已过期，请重新登录');
  auth.redirectToLogin();
}

function buildUrl(url) {
  if (/^https?:\/\//i.test(url)) return url;
  return config.baseUrl + url;
}

/**
 * @param {Object} options { url, method, data, silent, timeout, header }
 * @returns {Promise<any>} resolve 后端 data 字段
 */
function request(options) {
  const opts = options || {};
  const silent = !!opts.silent;
  const method = opts.method || 'GET';
  const header = { 'Content-Type': 'application/json' };
  const token = auth.getToken();
  if (token) header.Authorization = 'Bearer ' + token;
  if (opts.header) {
    const keys = Object.keys(opts.header);
    for (let i = 0; i < keys.length; i++) header[keys[i]] = opts.header[keys[i]];
  }

  return new Promise(function (resolve, reject) {
    wx.request({
      url: buildUrl(opts.url),
      method: method,
      data: opts.data === undefined ? null : opts.data,
      header: header,
      timeout: opts.timeout || config.requestTimeout,
      success: function (res) {
        const statusCode = res ? res.statusCode : 0;
        const body = res ? res.data : null;

        // 1) 标准业务响应体 { code, message, data }
        if (body && typeof body === 'object' && !Array.isArray(body) && 'code' in body) {
          const code = Number(body.code);
          if (code === 0) {
            resolve(body.data);
            return;
          }
          const message = body.message || '请求失败';
          if (code === 401 || statusCode === 401) {
            handleUnauthorized(message, silent);
            reject(makeError(401, message));
            return;
          }
          if (!silent) showErrorToast(message);
          reject(makeError(code, message));
          return;
        }

        // 2) 非标准响应体
        if (statusCode === 401) {
          handleUnauthorized('登录已过期，请重新登录', silent);
          reject(makeError(401, '登录已过期，请重新登录'));
          return;
        }
        let message = '';
        if (body && typeof body === 'object' && body.message) message = body.message;
        if (!message) {
          if (statusCode === 404) message = '接口不存在（HTTP 404）';
          else if (statusCode === 403) message = '无权访问（HTTP 403）';
          else if (statusCode >= 500) message = '服务暂时不可用，请稍后重试';
          else message = '请求失败（HTTP ' + statusCode + '）';
        }
        if (!silent) showErrorToast(message);
        reject(makeError(statusCode || -1, message));
      },
      fail: function (err) {
        const errMsg = (err && err.errMsg) || '';
        let message = '网络异常，请检查网络后重试';
        if (/timeout/i.test(errMsg)) message = '请求超时，请稍后重试';
        else if (/domain list/i.test(errMsg)) message = '当前域名未在小程序后台配置，无法访问服务';
        if (!silent) showErrorToast(message);
        reject({ code: -1, message: message, network: true, raw: err });
      }
    });
  });
}

function cleanParams(data) {
  const out = {};
  if (!data || typeof data !== 'object') return out;
  const keys = Object.keys(data);
  for (let i = 0; i < keys.length; i++) {
    const v = data[keys[i]];
    if (v !== undefined && v !== null) out[keys[i]] = v;
  }
  return out;
}

/** GET 请求：data 会作为 query 参数 */
function get(url, data, options) {
  const opts = options || {};
  return request({
    url: url,
    method: 'GET',
    data: cleanParams(data),
    silent: opts.silent,
    timeout: opts.timeout
  });
}

/** POST 请求：默认发送 JSON 对象，空 body 使用 {} */
function post(url, data, options) {
  const opts = options || {};
  return request({
    url: url,
    method: 'POST',
    data: data === undefined || data === null ? {} : data,
    silent: opts.silent,
    timeout: opts.timeout
  });
}

module.exports = {
  request: request,
  get: get,
  post: post
};
