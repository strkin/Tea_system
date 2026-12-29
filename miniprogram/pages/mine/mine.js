/**
 * 我的 / 充值中心
 *  - 会员信息（昵称、手机号、等级折扣、储值余额、赠送余额、信用状态）
 *  - 充值档位卡片（来自 /api/members/recharge-packages，失败时使用与后端一致的默认档位）+ 自定义金额
 *      自定义金额校验：1 ~ 20000，最多两位小数（输入时自动过滤非法字符并限制位数）
 *  - 统一支付：bizType=RECHARGE、amount、channel=JSAPI
 *  - 支付成功后刷新会员余额与余额流水；展示流水列表；退出登录
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');
const pay = require('../../utils/pay');
const tabbar = require('../../utils/tabbar');

// 与后端 WalletService.rechargePackages 保持一致的兜底档位（仅在接口失败时展示）
const FALLBACK_PACKAGES = [
  { amount: 200, gift: 20, tag: '' },
  { amount: 500, gift: 50, tag: '热门' },
  { amount: 1000, gift: 120, tag: '超值' },
  { amount: 2000, gift: 300, tag: '尊享' }
];

const MIN_AMOUNT = 1;
const MAX_AMOUNT = 20000;

function buildPkgVM(p, i) {
  const amount = Number(p.amount) || 0;
  const gift = Number(p.gift) || 0;
  return {
    index: i,
    amount: amount,
    amountText: format.trimNum(amount, 2),
    amountMoney: format.money(amount),
    giftText: format.money(gift),
    hasGift: gift > 0,
    tag: p.tag || ''
  };
}

/**
 * 清洗自定义金额输入：只保留数字与第一个小数点；整数最多 5 位、小数最多 2 位；去掉多余前导 0
 * 例："0012.345" → "12.34"；"." → "0."；"20000.00" 保持不变
 */
function sanitizeAmountInput(raw) {
  let v = String(raw === undefined || raw === null ? '' : raw);
  v = v.replace(/[^\d.]/g, '');
  const firstDot = v.indexOf('.');
  if (firstDot >= 0) {
    v = v.slice(0, firstDot + 1) + v.slice(firstDot + 1).replace(/\./g, '');
  }
  let intPart = firstDot >= 0 ? v.slice(0, firstDot) : v;
  let decPart = firstDot >= 0 ? v.slice(firstDot + 1) : '';
  intPart = intPart.replace(/^0+(?=\d)/, '');
  if (intPart.length > 5) intPart = intPart.slice(0, 5);
  decPart = decPart.slice(0, 2);
  if (firstDot >= 0) {
    if (!intPart) intPart = '0';
    return intPart + '.' + decPart;
  }
  return intPart;
}

/** 校验自定义金额文本：1 ~ 20000，最多两位小数 */
function validateAmountText(text) {
  if (!text) return { ok: false, error: '', amount: 0 };
  if (/\.$/.test(text)) return { ok: false, error: '', amount: 0 }; // 还在输入小数部分
  if (!/^\d{1,5}(\.\d{1,2})?$/.test(text)) {
    return { ok: false, error: '金额格式不正确，最多保留两位小数', amount: 0 };
  }
  const amount = Number(text);
  if (!isFinite(amount)) return { ok: false, error: '请输入正确的充值金额', amount: 0 };
  if (amount < MIN_AMOUNT) return { ok: false, error: '单笔充值金额不能低于 1 元', amount: 0 };
  if (amount > MAX_AMOUNT) return { ok: false, error: '单笔充值金额不能超过 20000 元', amount: 0 };
  return { ok: true, error: '', amount: Math.round(amount * 100) / 100 };
}

function buildTxnVM(t) {
  const type = Number(t.txnType);
  const amount = Number(t.amount) || 0;
  const gift = Number(t.giftAmount) || 0;
  const out = type === 3; // 消费为扣减
  let principalText = (out ? '-¥' : '+¥') + format.money(amount);
  if (type === 2 && amount === 0) principalText = '';
  const giftText = gift > 0 ? (out ? '-赠 ¥' : '+赠 ¥') + format.money(gift) : '';
  return {
    id: t.id,
    type: type,
    typeName: format.txnTypeName(type),
    typeClass: format.txnTypeClass(type),
    principalText: principalText,
    hasPrincipal: !!principalText,
    giftText: giftText,
    hasGift: !!giftText,
    remark: t.remark || format.txnTypeName(type),
    timeText: t.createdAt ? String(t.createdAt).slice(0, 16) : '',
    afterText: '本金 ¥' + format.money(t.principalAfter) + ' · 赠送 ¥' + format.money(t.giftAfter)
  };
}

Page({
  data: {
    // 会员信息
    memberReady: false,
    memberError: '',
    nickname: '茶友',
    phone: '',
    levelText: '',
    discountText: '—',
    principalText: '0.00',
    giftText: '0.00',
    giftExpireText: '',
    noShowText: '累计爽约 0 次',
    creditLimited: false,
    creditText: '守约正常',
    creditClass: 'tag-green',
    // 充值
    packages: [],
    selectedIndex: -1,
    customInput: '',
    amountError: '',
    canPay: false,
    payableText: '0.00',
    payBtnText: '立即充值',
    payingAmount: 0,
    paying: false,
    // 流水
    txns: [],
    txnLoading: true,
    txnError: ''
  },

  onLoad() {
    auth.ensureLogin();
  },

  onShow() {
    if (!auth.ensureLogin()) return;
    this.loadAll();
  },

  onPullDownRefresh() {
    const stop = function () {
      wx.stopPullDownRefresh();
    };
    if (!auth.isLoggedIn()) {
      stop();
      return;
    }
    this.loadAll().then(stop, stop);
  },

  loadAll() {
    return Promise.all([this.loadMember(), this.loadPackages(), this.loadTxns()]);
  },

  // ---------- 会员信息 ----------
  async loadMember() {
    try {
      const m = await api.get('/api/members/me', null, { silent: true });
      if (!m) throw { message: '会员信息为空' };
      auth.updateMember(m);
      this.applyMember(m);
    } catch (e) {
      if (e && e.code === 401) return;
      if (this.data.memberReady) return; // 已有数据时静默保留
      this.setData({ memberError: (e && e.message) || '会员信息加载失败，请稍后重试' });
    }
  },

  applyMember(m) {
    const limited = format.isFuture(m.blacklistUntil);
    const expireDay = m.giftExpireAt ? String(m.giftExpireAt).slice(0, 10) : '';
    this.setData({
      memberReady: true,
      memberError: '',
      nickname: m.nickname || '茶友',
      phone: m.phone || '',
      levelText: m.memberLevel !== undefined && m.memberLevel !== null ? m.memberLevel + ' 级会员' : '会员',
      discountText: format.discountText(m.discountRate),
      principalText: format.money(m.principalBalance),
      giftText: format.money(m.giftBalance),
      giftExpireText: expireDay ? '有效期至 ' + expireDay : '',
      noShowText: '累计爽约 ' + (Number(m.noShowCount) || 0) + ' 次',
      creditLimited: limited,
      creditText: limited ? '预订受限至 ' + String(m.blacklistUntil).slice(5, 16) : '守约正常',
      creditClass: limited ? 'tag-red' : 'tag-green'
    });
  },

  retryMember() {
    this.setData({ memberError: '' });
    this.loadMember();
  },

  // ---------- 充值档位 ----------
  async loadPackages() {
    let list = null;
    try {
      const d = await api.get('/api/members/recharge-packages', null, { silent: true });
      if (Array.isArray(d) && d.length) list = d;
    } catch (e) {
      if (e && e.code === 401) return;
    }
    if (!list) list = FALLBACK_PACKAGES;
    this.setData({ packages: list.map(buildPkgVM) });
  },

  onSelectPackage(e) {
    if (this.data.paying) return;
    const idx = Number(e.currentTarget.dataset.index);
    const pkg = this.data.packages[idx];
    if (!pkg) return;
    this.setData({
      selectedIndex: idx,
      customInput: '',
      amountError: '',
      canPay: true,
      payableText: pkg.amountMoney,
      payBtnText: '立即充值 ¥' + pkg.amountMoney,
      payingAmount: pkg.amount
    });
  },

  onCustomInput(e) {
    if (this.data.paying) return;
    const next = sanitizeAmountInput(e.detail.value);
    const v = validateAmountText(next);
    this.setData({
      selectedIndex: -1,
      customInput: next,
      amountError: v.error,
      canPay: v.ok,
      payableText: v.ok ? format.money(v.amount) : '0.00',
      payBtnText: v.ok ? '立即充值 ¥' + format.money(v.amount) : '立即充值',
      payingAmount: v.ok ? v.amount : 0
    });
  },

  // ---------- 发起充值支付 ----------
  async onRecharge() {
    if (this.data.paying) return;
    if (!this.data.canPay) {
      if (this.data.amountError) {
        wx.showToast({ title: this.data.amountError, icon: 'none' });
      } else {
        wx.showToast({ title: '请选择充值档位或输入充值金额', icon: 'none' });
      }
      return;
    }
    const amount = Number(this.data.payingAmount) || 0;
    if (amount < MIN_AMOUNT || amount > MAX_AMOUNT) {
      wx.showToast({ title: '单笔充值金额需在 1 ~ 20000 元之间', icon: 'none' });
      return;
    }
    this.setData({ paying: true });
    let result;
    try {
      result = await pay.unifiedPay({
        bizType: 'RECHARGE',
        amount: Math.round(amount * 100) / 100,
        channel: 'JSAPI'
      });
    } catch (e) {
      result = { status: 'FAILED', message: (e && e.message) || '发起支付失败' };
    }
    this.setData({ paying: false });
    if (result && result.code === 401) return;

    if (result.status === 'SUCCESS') {
      wx.showToast({ title: '充值成功', icon: 'success', duration: 1500 });
      // 清空本次选择，避免重复提交
      this.setData({
        selectedIndex: -1,
        customInput: '',
        amountError: '',
        canPay: false,
        payableText: '0.00',
        payBtnText: '立即充值',
        payingAmount: 0
      });
      await Promise.all([this.loadMember(), this.loadTxns()]);
      return;
    }
    if (result.status === 'PENDING') {
      wx.showModal({
        title: '支付结果确认中',
        content: '支付结果确认中，请稍后在余额与流水中查看。',
        showCancel: false,
        confirmText: '知道了',
        confirmColor: '#14524c'
      });
      await Promise.all([this.loadMember(), this.loadTxns()]);
      return;
    }
    if (result.status === 'CANCELLED') {
      wx.showToast({ title: '已取消支付', icon: 'none' });
      return;
    }
    wx.showModal({
      title: '支付未完成',
      content: result.message || '支付失败，请稍后重试',
      showCancel: false,
      confirmText: '知道了',
      confirmColor: '#14524c'
    });
  },

  // ---------- 余额流水 ----------
  async loadTxns() {
    if (!this.data.txns.length) this.setData({ txnLoading: true, txnError: '' });
    try {
      const list = await api.get('/api/members/me/transactions', null, { silent: true });
      const txns = (Array.isArray(list) ? list : []).map(buildTxnVM);
      this.setData({ txns: txns, txnLoading: false, txnError: '' });
    } catch (e) {
      if (e && e.code === 401) return;
      if (this.data.txns.length) {
        this.setData({ txnLoading: false });
        return;
      }
      this.setData({ txnLoading: false, txnError: (e && e.message) || '流水加载失败' });
    }
  },

  retryTxns() {
    this.setData({ txnLoading: true, txnError: '' });
    this.loadTxns();
  },

  // ---------- 退出登录 ----------
  onLogout() {
    if (this.data.paying) return;
    wx.showModal({
      title: '退出登录',
      content: '确认退出当前账号吗？',
      confirmText: '退出',
      confirmColor: '#d9534f',
      cancelText: '取消',
      success: (res) => {
        if (!res.confirm) return;
        this.doLogout();
      }
    });
  },

  async doLogout() {
    try {
      await api.post('/api/auth/logout', {}, { silent: true });
    } catch (e) {
      // 退出接口失败也清理本地登录态
    }
    auth.clearAuth();
    tabbar.setMessagesBadge(0);
    wx.reLaunch({ url: '/pages/login/login' });
  }
});
