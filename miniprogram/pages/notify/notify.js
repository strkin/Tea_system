/**
 * 系统通知会话详情
 *  - GET /api/notifications/conversation?bizType=&bizId= （打开即已读）
 *  - 按时间展示每条通知的标题 / 内容，带日期分隔
 *  - 根据 bizType 提供跳转按钮：订厢 → 我的订单；存茶 → 我的存茶；账户 → 充值中心
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');

const CAT_CHAR = { booking: '订', tea: '茶', wallet: '钱', system: '信' };
const ACTION_MAP = {
  BOOKING: { label: '查看我的订单', type: 'tab', url: '/pages/orders/orders' },
  TEA: { label: '查看我的存茶', type: 'nav', url: '/pages/tea/tea' },
  WALLET: { label: '去充值', type: 'tab', url: '/pages/mine/mine' }
};

Page({
  data: {
    loading: true,
    loadError: '',
    title: '通知详情',
    subtitle: '',
    category: 'system',
    catChar: '信',
    messages: [],
    messageCount: 0,
    action: null
  },

  onLoad(options) {
    this.bizType = '';
    this.bizId = '';
    if (!auth.ensureLogin()) return;
    const opts = options || {};
    try {
      this.bizType = opts.bizType ? decodeURIComponent(String(opts.bizType)) : '';
      this.bizId = opts.bizId ? decodeURIComponent(String(opts.bizId)) : '';
    } catch (e) {
      this.bizType = opts.bizType ? String(opts.bizType) : '';
      this.bizId = opts.bizId ? String(opts.bizId) : '';
    }
    if (!this.bizType || !this.bizId) {
      this.setData({ loading: false, loadError: '消息参数不完整，无法查看该通知' });
      return;
    }
    this.loadDetail();
  },

  async loadDetail() {
    if (!this.bizType || !this.bizId) return;
    if (!auth.isLoggedIn()) {
      auth.redirectToLogin();
      return;
    }
    this.setData({ loading: true, loadError: '' });
    try {
      const d = await api.get(
        '/api/notifications/conversation',
        { bizType: this.bizType, bizId: this.bizId },
        { silent: true }
      );
      if (!d) throw { message: '消息不存在或无权查看' };
      const raw = Array.isArray(d.messages) ? d.messages : [];
      const messages = [];
      for (let i = 0; i < raw.length; i++) {
        const m = raw[i];
        const prev = i > 0 ? raw[i - 1] : null;
        const dayChanged = !prev || format.dayOf(prev.createdAt) !== format.dayOf(m.createdAt);
        messages.push({
          id: m.id,
          title: m.title || '通知',
          content: m.content || '',
          timeText: format.clockOf(m.createdAt) || String(m.createdAt || '').slice(5, 16),
          showDay: dayChanged,
          dayText: dayChanged ? format.dayLabel(m.createdAt) : ''
        });
      }
      const category = d.category || 'system';
      const bizType = d.bizType || this.bizType;
      this.setData({
        loading: false,
        loadError: '',
        title: d.title || '通知详情',
        subtitle: d.subtitle || '',
        category: category,
        catChar: CAT_CHAR[category] || '信',
        messages: messages,
        messageCount: messages.length,
        action: ACTION_MAP[bizType] || null
      });
      if (d.title) {
        wx.setNavigationBarTitle({ title: d.title });
      }
    } catch (e) {
      if (e && e.code === 401) return;
      this.setData({ loading: false, loadError: (e && e.message) || '加载失败，请稍后重试' });
    }
  },

  onRetry() {
    this.loadDetail();
  },

  onAction() {
    const action = this.data.action;
    if (!action) return;
    if (action.type === 'tab') {
      wx.switchTab({ url: action.url });
    } else {
      wx.navigateTo({ url: action.url });
    }
  }
});
