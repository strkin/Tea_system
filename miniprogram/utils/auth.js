/**
 * 登录态与本地设备码管理
 * 登录态：token + 精简用户信息保存在本地缓存；会员信息随 /api/members/me 刷新。
 */
const config = require('./config');

const KEYS = config.storageKeys;
let lastRedirectAt = 0;

function getToken() {
  try {
    return wx.getStorageSync(KEYS.token) || '';
  } catch (e) {
    return '';
  }
}

function isLoggedIn() {
  return !!getToken();
}

function getUser() {
  try {
    return wx.getStorageSync(KEYS.user) || null;
  } catch (e) {
    return null;
  }
}

/** 保存登录成功返回的数据（wx-login 与普通登录返回结构一致） */
function saveLogin(data) {
  const user = {
    name: data.name || '',
    role: data.role || '',
    userId: data.userId || null,
    memberId: data.memberId || null,
    member: data.member || null
  };
  try {
    wx.setStorageSync(KEYS.token, data.token);
    wx.setStorageSync(KEYS.user, user);
  } catch (e) {
    // 本地缓存失败不阻断本次登录，页面仍可使用 token
  }
  setGlobalMember(user.member);
  return user;
}

function updateMember(member) {
  if (!member) return;
  const user = getUser() || {};
  user.member = member;
  if (member.nickname) user.name = member.nickname;
  if (member.id) user.memberId = member.id;
  try {
    wx.setStorageSync(KEYS.user, user);
  } catch (e) {
    // ignore
  }
  setGlobalMember(member);
}

function setGlobalMember(member) {
  try {
    const app = typeof getApp === 'function' ? getApp() : null;
    if (app && app.globalData) app.globalData.member = member || null;
  } catch (e) {
    // App 尚未初始化时忽略
  }
}

function clearAuth() {
  try {
    wx.removeStorageSync(KEYS.token);
    wx.removeStorageSync(KEYS.user);
  } catch (e) {
    // ignore
  }
  setGlobalMember(null);
}

/** 跳转登录页（1.5 秒内只触发一次，避免 onLoad/onShow 或并发 401 重复 reLaunch） */
function redirectToLogin() {
  const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : [];
  const current = pages.length ? pages[pages.length - 1] : null;
  if (current && current.route === 'pages/login/login') return;
  const now = Date.now();
  if (now - lastRedirectAt < 1500) return;
  lastRedirectAt = now;
  wx.reLaunch({ url: '/pages/login/login' });
}

/** 页面守卫：已登录返回 true，否则跳转登录页并返回 false */
function ensureLogin() {
  if (isLoggedIn()) return true;
  redirectToLogin();
  return false;
}

/**
 * 模拟模式下的稳定设备码：
 * 本地生成并持久化，作为 /api/auth/wx-login 的 code，服务端据此派生固定 openid。
 */
function getMockCode() {
  let code = '';
  try {
    code = wx.getStorageSync(KEYS.mockCode) || '';
  } catch (e) {
    code = '';
  }
  if (!code) {
    code =
      'mock_' +
      Date.now().toString(36) +
      Math.random().toString(36).slice(2, 10) +
      Math.random().toString(36).slice(2, 6);
    try {
      wx.setStorageSync(KEYS.mockCode, code);
    } catch (e) {
      // 本次使用内存中的 code；下次进入会重新生成
    }
  }
  return code;
}

module.exports = {
  getToken: getToken,
  isLoggedIn: isLoggedIn,
  getUser: getUser,
  saveLogin: saveLogin,
  updateMember: updateMember,
  clearAuth: clearAuth,
  redirectToLogin: redirectToLogin,
  ensureLogin: ensureLogin,
  getMockCode: getMockCode
};
