/**
 * 首页 / 个人概览
 *  - 会员昵称、手机号、等级折扣、储值余额、赠送余额、信用状态
 *  - 入口卡片：订厢、我的订单、我的存茶、消息中心（未读角标）、充值 / 账户
 *  - onShow 与下拉刷新时刷新会员信息与未读角标
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');
const tabbar = require('../../utils/tabbar');

Page({
  data: {
    loading: true,
    error: '',
    nickname: '茶友',
    phone: '',
    levelText: '',
    discountText: '—',
    noShowText: '累计爽约 0 次',
    principalText: '0.00',
    giftText: '0.00',
    giftExpireText: '',
    creditText: '守约正常',
    creditClass: 'tag-green',
    creditLimited: false,
    unread: 0,
    entries: [
      {
        key: 'booking',
        icon: '订',
        title: '订包厢',
        desc: '选时段 · 看分时价与包段价',
        cls: 'ico-green',
        tab: true,
        url: '/pages/booking/booking',
        wide: false
      },
      {
        key: 'orders',
        icon: '单',
        title: '我的订单',
        desc: '去支付 · 入场码 · 取消预订',
        cls: 'ico-blue',
        tab: true,
        url: '/pages/orders/orders',
        wide: false
      },
      {
        key: 'tea',
        icon: '茶',
        title: '我的存茶',
        desc: '罐号 · 剩余克数 · 到期提醒',
        cls: 'ico-gold',
        tab: false,
        url: '/pages/tea/tea',
        wide: false
      },
      {
        key: 'messages',
        icon: '信',
        title: '消息中心',
        desc: '在线客服 · 订厢与账户通知',
        cls: 'ico-purple',
        tab: true,
        url: '/pages/messages/messages',
        wide: false
      },
      {
        key: 'mine',
        icon: '充',
        title: '充值 / 账户',
        desc: '储值充值 · 余额流水 · 退出登录',
        cls: 'ico-teal',
        tab: true,
        url: '/pages/mine/mine',
        wide: true
      }
    ]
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
    return Promise.all([this.loadMember(), this.loadUnread()]);
  },

  retryLoad() {
    this.setData({ loading: true, error: '' });
    this.loadAll();
  },

  async loadMember() {
    try {
      const m = await api.get('/api/members/me', null, { silent: true });
      if (!m) throw { message: '会员信息为空' };
      auth.updateMember(m);
      this.applyMember(m);
      this.setData({ loading: false, error: '' });
    } catch (e) {
      if (e && e.code === 401) return;
      if (this._hasMember) return; // 已有数据时静默保留旧数据
      this.setData({ loading: false, error: (e && e.message) || '加载失败，请检查网络后重试' });
    }
  },

  applyMember(m) {
    this._hasMember = true;
    const limited = format.isFuture(m.blacklistUntil);
    const expireDay = m.giftExpireAt ? String(m.giftExpireAt).slice(0, 10) : '';
    this.setData({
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

  async loadUnread() {
    try {
      const res = await api.get('/api/notifications/unread-count', null, { silent: true });
      const count = Number(res && res.count) || 0;
      this.setData({ unread: count });
      tabbar.setMessagesBadge(count);
    } catch (e) {
      // 未读角标获取失败不影响首页其余内容
    }
  },

  goMine() {
    wx.switchTab({ url: '/pages/mine/mine' });
  },

  onEntryTap(e) {
    const key = e.currentTarget.dataset.key;
    const entries = this.data.entries;
    let target = null;
    for (let i = 0; i < entries.length; i++) {
      if (entries[i].key === key) {
        target = entries[i];
        break;
      }
    }
    if (!target) return;
    if (target.tab) {
      wx.switchTab({ url: target.url });
    } else {
      wx.navigateTo({ url: target.url });
    }
  }
});
