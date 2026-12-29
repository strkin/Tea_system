/**
 * 消息中心
 *  - 合并展示：客服会话（/api/chat/conversations）+ 系统通知聚合会话（/api/notifications/conversations）
 *  - 未读数、时间摘要；顶部“联系客服”（POST /api/chat/service 后进入对话页）与“全部已读”
 *  - 点击聊天进入 pages/chat/chat，点击通知进入 pages/notify/notify
 *  - onShow 刷新 + 下拉刷新 + 每 5 秒静默轮询；onHide/onUnload 清理定时器
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');
const tabbar = require('../../utils/tabbar');
const config = require('../../utils/config');

const CAT_CHAR = { booking: '订', tea: '茶', wallet: '钱', service: '服', internal: '员', system: '信' };
const CAT_LABEL = {
  booking: '订厢通知',
  tea: '存茶通知',
  wallet: '账户通知',
  service: '客服会话',
  internal: '同事会话',
  system: '系统通知'
};

function buildChatVM(c) {
  const category = c.type === 'INTERNAL' ? 'internal' : 'service';
  const unread = Number(c.unreadCount) || 0;
  const t = format.parseDateTime(c.lastTime);
  return {
    key: 'chat-' + c.id,
    source: 'chat',
    id: c.id,
    title: c.title || '在线客服',
    subtitle: c.subtitle || '',
    snippet: c.lastContent || '暂无消息，点击开始对话',
    timeText: format.shortTime(c.lastTime),
    lastTime: c.lastTime || '',
    sortTime: t ? t.getTime() : 0,
    unreadCount: unread,
    hasUnread: unread > 0,
    unreadText: unread > 99 ? '99+' : String(unread),
    category: category,
    catChar: CAT_CHAR[category] || '服',
    typeLabel: CAT_LABEL[category] || '客服会话'
  };
}

function buildNotifyVM(c) {
  const category = c.category || 'system';
  const unread = Number(c.unreadCount) || 0;
  const t = format.parseDateTime(c.lastTime);
  let snippet = '';
  if (c.lastTitle) snippet += c.lastTitle + '：';
  snippet += c.lastContent || '';
  return {
    key: 'notify-' + (c.key || (c.bizType || 'MSG') + ':' + (c.bizId || '')),
    source: 'notify',
    bizType: c.bizType || '',
    bizId: c.bizId || '',
    title: c.title || '系统通知',
    subtitle: c.subtitle || '',
    snippet: snippet || '暂无消息',
    timeText: format.shortTime(c.lastTime),
    lastTime: c.lastTime || '',
    sortTime: t ? t.getTime() : 0,
    unreadCount: unread,
    hasUnread: unread > 0,
    unreadText: unread > 99 ? '99+' : String(unread),
    category: category,
    catChar: CAT_CHAR[category] || '信',
    typeLabel: CAT_LABEL[category] || '系统通知'
  };
}

Page({
  data: {
    loading: true,
    error: '',
    items: [],
    totalUnread: 0,
    totalUnreadText: ''
  },

  onLoad() {
    this._unloaded = false;
    this._signature = '';
    this._timer = null;
    this._polling = false;
    this._contacting = false;
    this._readingAll = false;
    auth.ensureLogin();
  },

  onShow() {
    if (!auth.ensureLogin()) return;
    this.loadData();
    this.startPolling();
  },

  onHide() {
    this.stopPolling();
  },

  onUnload() {
    this._unloaded = true;
    this.stopPolling();
  },

  onPullDownRefresh() {
    const stop = function () {
      wx.stopPullDownRefresh();
    };
    if (!auth.isLoggedIn()) {
      stop();
      return;
    }
    this.loadData().then(stop, stop);
  },

  retryLoad() {
    this.setData({ loading: true, error: '' });
    this.loadData();
  },

  startPolling() {
    this.stopPolling();
    this._timer = setInterval(() => {
      if (this._unloaded || this._polling || !auth.isLoggedIn()) return;
      this._polling = true;
      const done = () => {
        this._polling = false;
      };
      this.loadData({ silent: true }).then(done, done);
    }, config.messagePollInterval);
  },

  stopPolling() {
    if (this._timer) {
      clearInterval(this._timer);
      this._timer = null;
    }
  },

  /**
   * 加载聊天会话与系统通知会话
   * @param {Object} options { silent: true } 静默轮询：无变化不刷新列表
   */
  async loadData(options) {
    const silent = !!(options && options.silent);
    let chats = null;
    let notis = null;
    let error = '';

    try {
      const d = await api.get('/api/chat/conversations', null, { silent: true });
      chats = Array.isArray(d) ? d : [];
    } catch (e) {
      if (e && e.code === 401) return;
      error = (e && e.message) || '加载失败，请稍后重试';
    }
    try {
      const d = await api.get('/api/notifications/conversations', null, { silent: true });
      notis = Array.isArray(d) ? d : [];
    } catch (e) {
      if (e && e.code === 401) return;
      if (!error) error = (e && e.message) || '加载失败，请稍后重试';
    }
    if (this._unloaded) return;

    // 两个接口都失败
    if (chats === null && notis === null) {
      if (!silent || !this.data.items.length) {
        this.setData({ loading: false, error: error || '加载失败，请稍后重试' });
      }
      return;
    }

    // 部分失败且已有列表：保留当前展示，避免列表闪空
    if ((chats === null || notis === null) && this.data.items.length) {
      if (!silent) wx.showToast({ title: '部分消息加载失败，请稍后重试', icon: 'none' });
      return;
    }

    const items = (chats || []).map(buildChatVM).concat((notis || []).map(buildNotifyVM));
    items.sort(function (a, b) {
      return b.sortTime - a.sortTime;
    });
    let total = 0;
    for (let i = 0; i < items.length; i++) total += items[i].unreadCount || 0;

    const signature = JSON.stringify(
      items.map(function (it) {
        return [it.key, it.unreadCount, it.title, it.snippet, it.timeText, it.subtitle].join('|');
      })
    );
    if (silent && signature === this._signature) {
      // 列表无变化：只同步底部导航角标
      tabbar.setMessagesBadge(total);
      return;
    }
    this._signature = signature;
    this.setData({
      loading: false,
      error: '',
      items: items,
      totalUnread: total,
      totalUnreadText: total > 99 ? '99+' : String(total)
    });
    tabbar.setMessagesBadge(total);
  },

  onRetry() {
    this.loadData({ silent: true });
  },

  /** 点击会话：聊天 → chat 页；系统通知 → notify 页 */
  onOpenItem(e) {
    const key = e.currentTarget.dataset.key;
    const items = this.data.items;
    let item = null;
    for (let i = 0; i < items.length; i++) {
      if (items[i].key === key) {
        item = items[i];
        break;
      }
    }
    if (!item) return;
    if (item.source === 'chat') {
      wx.navigateTo({ url: '/pages/chat/chat?id=' + encodeURIComponent(String(item.id)) });
    } else {
      wx.navigateTo({
        url:
          '/pages/notify/notify?bizType=' +
          encodeURIComponent(item.bizType || '') +
          '&bizId=' +
          encodeURIComponent(String(item.bizId || ''))
      });
    }
  },

  /** 联系客服：POST /api/chat/service 后进入对话页 */
  async onContactService() {
    if (this._contacting) return;
    this._contacting = true;
    wx.showLoading({ title: '正在接通客服…', mask: true });
    try {
      const detail = await api.post('/api/chat/service', {}, { silent: true });
      wx.hideLoading();
      this._contacting = false;
      if (!detail || !detail.id) {
        wx.showToast({ title: '暂时无法接通客服，请稍后重试', icon: 'none' });
        return;
      }
      wx.navigateTo({ url: '/pages/chat/chat?id=' + encodeURIComponent(String(detail.id)) });
    } catch (e) {
      wx.hideLoading();
      this._contacting = false;
      if (e && e.code === 401) return;
      wx.showToast({ title: (e && e.message) || '暂时无法接通客服，请稍后重试', icon: 'none' });
    }
  },

  /** 全部已读：系统通知 + 客服会话 */
  async onReadAll() {
    if (this._readingAll || this.data.totalUnread <= 0) return;
    this._readingAll = true;
    await Promise.all([
      api.post('/api/notifications/read-all', {}, { silent: true }).catch(function () {
        return null;
      }),
      api.post('/api/chat/read-all', {}, { silent: true }).catch(function () {
        return null;
      })
    ]);
    this._readingAll = false;
    if (this._unloaded || !auth.isLoggedIn()) return;
    await this.loadData();
    if (this.data.totalUnread === 0) {
      wx.showToast({ title: '已全部标为已读', icon: 'success' });
    }
  }
});
