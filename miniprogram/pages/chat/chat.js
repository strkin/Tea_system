/**
 * 客服对话页
 *  - 气泡：我 = 深绿右侧；客服 / 对方 = 白色左侧
 *  - 顾客端客服标签规则：detail.type === 'SERVICE' && senderType === 'STAFF'
 *      显示 “客服 · ${senderName}（${senderPhone}）”（无电话则省略括号），自己消息显示“我”
 *  - 发送：POST /api/chat/conversations/{id}/messages { content }
 *  - 每 4 秒轮询会话详情刷新；onHide 暂停、onUnload 清理定时器
 *  - 未带 id 进入时（如从存茶页咨询），先 POST /api/chat/service 获取/创建自己的客服会话
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');
const config = require('../../utils/config');

/** 发送者标签（顾客视角） */
function senderLabel(m, type) {
  if (m.mine) return '我';
  const phone = m.senderPhone ? String(m.senderPhone).trim() : '';
  const suffix = phone ? '（' + phone + '）' : '';
  if (type === 'SERVICE' && m.senderType === 'STAFF') {
    const base = m.senderName ? '客服 · ' + m.senderName : '客服';
    return base + suffix;
  }
  const name = m.senderName || '对方';
  return name + (m.senderType === 'STAFF' ? suffix : '');
}

/** 把后端消息列表转换为气泡视图模型（含日期分隔与发送者标签） */
function buildMessages(list, type) {
  const arr = Array.isArray(list) ? list : [];
  const out = [];
  for (let i = 0; i < arr.length; i++) {
    const m = arr[i];
    const prev = i > 0 ? arr[i - 1] : null;
    const dayChanged = !prev || format.dayOf(prev.createdAt) !== format.dayOf(m.createdAt);
    out.push({
      id: m.id,
      mine: !!m.mine,
      read: !!m.read,
      content: m.content || '',
      senderName: m.senderName || '',
      senderLabel: senderLabel(m, type),
      timeText: format.clockOf(m.createdAt) || String(m.createdAt || '').slice(5, 16),
      avatarChar: m.mine ? '我' : type === 'SERVICE' ? '服' : '员',
      showDay: dayChanged,
      dayText: dayChanged ? format.dayLabel(m.createdAt) : ''
    });
  }
  return out;
}

Page({
  data: {
    loading: true,
    loadError: '',
    title: '在线客服',
    subtitle: '',
    conversationType: 'SERVICE',
    messages: [],
    hasMessages: false,
    scrollInto: 'msg-empty',
    draft: '',
    sending: false
  },

  onLoad(options) {
    this._unloaded = false;
    this._loaded = false;
    this._polling = false;
    this._timer = null;
    this._rawMessages = [];
    this._rawCount = 0;
    this._lastRawId = 0;
    this._signature = '';
    this.conversationId = null;
    if (!auth.ensureLogin()) return;
    const opts = options || {};
    if (opts.id) {
      const n = Number(opts.id);
      if (isFinite(n) && n > 0) this.conversationId = n;
    }
    this.initConversation();
  },

  onShow() {
    if (!auth.ensureLogin()) return;
    this.startPolling();
    if (this._loaded && this.conversationId) this.loadDetail(true);
  },

  onHide() {
    this.stopPolling();
  },

  onUnload() {
    this._unloaded = true;
    this.stopPolling();
  },

  /** 进入会话：有 id 直接拉详情；无 id 先走 /api/chat/service 进入自己的客服会话 */
  async initConversation() {
    if (this.conversationId) {
      await this.loadDetail(false);
      return;
    }
    try {
      const detail = await api.post('/api/chat/service', {}, { silent: true });
      if (this._unloaded) return;
      if (!detail || !detail.id) throw { message: '无法进入客服会话，请稍后重试' };
      this.conversationId = detail.id;
      this.applyDetail(detail, true);
    } catch (e) {
      if (this._unloaded) return;
      if (e && e.code === 401) return;
      this.setData({ loading: false, loadError: (e && e.message) || '加载失败，请稍后重试' });
    }
  },

  /** 拉取会话详情；silent=true 用于轮询（不显示加载态、失败不打扰） */
  async loadDetail(silent) {
    const id = this.conversationId;
    if (!id) return;
    if (!silent) this.setData({ loading: true, loadError: '' });
    try {
      const detail = await api.get('/api/chat/conversations/' + encodeURIComponent(String(id)), null, { silent: true });
      if (this._unloaded || this.conversationId !== id) return;
      if (!detail || !detail.id) throw { message: '会话不存在或无权查看' };
      this.applyDetail(detail, false);
    } catch (e) {
      if (this._unloaded) return;
      if (e && e.code === 401) {
        this.stopPolling();
        return;
      }
      if (!silent) this.setData({ loading: false, loadError: (e && e.message) || '加载失败，请稍后重试' });
    }
  },

  /**
   * 应用会话详情
   *  - 轮询返回的列表若比本地已发送消息旧（lastId 更小）则忽略，避免覆盖刚发出的消息
   *  - 列表无变化时直接返回，避免无意义 setData
   */
  applyDetail(detail, force) {
    const type = detail.type || 'SERVICE';
    const raw = Array.isArray(detail.messages) ? detail.messages.slice() : [];
    const incomingLastId = raw.length ? Number(raw[raw.length - 1].id) || 0 : 0;
    const signature = raw.length + ':' + incomingLastId + ':' + type;

    if (!force && this._loaded) {
      if (incomingLastId < (this._lastRawId || 0)) return;
      if (signature === this._signature) return;
    }

    this._rawMessages = raw;
    this._rawCount = raw.length;
    this._lastRawId = incomingLastId;
    this._signature = signature;
    this._loaded = true;

    const messages = buildMessages(raw, type);
    const scrollInto = messages.length ? 'msg-' + messages[messages.length - 1].id : 'msg-empty';
    this.setData({
      loading: false,
      loadError: '',
      title: detail.title || '在线客服',
      subtitle: detail.subtitle || '',
      conversationType: type,
      messages: messages,
      hasMessages: messages.length > 0,
      scrollInto: scrollInto
    });
  },

  onRetry() {
    if (!this.conversationId) {
      this.setData({ loading: true, loadError: '' });
      this.initConversation();
      return;
    }
    this.loadDetail(false);
  },

  // ---------- 轮询（4 秒） ----------
  startPolling() {
    this.stopPolling();
    this._timer = setInterval(() => {
      if (this._unloaded || this._polling || !this.conversationId || !auth.isLoggedIn()) return;
      this._polling = true;
      const done = () => {
        this._polling = false;
      };
      this.loadDetail(true).then(done, done);
    }, config.chatPollInterval);
  },

  stopPolling() {
    if (this._timer) {
      clearInterval(this._timer);
      this._timer = null;
    }
  },

  // ---------- 输入与发送 ----------
  onInput(e) {
    this.setData({ draft: e.detail.value });
  },

  async onSend() {
    if (this.data.sending) return;
    const text = String(this.data.draft || '').trim();
    if (!text) return;
    if (text.length > 1000) {
      wx.showToast({ title: '单条消息不能超过 1000 字', icon: 'none' });
      return;
    }
    const id = this.conversationId;
    if (!id) {
      wx.showToast({ title: '会话尚未建立，请稍候重试', icon: 'none' });
      return;
    }
    this.setData({ sending: true });
    let msg = null;
    let error = null;
    try {
      msg = await api.post(
        '/api/chat/conversations/' + encodeURIComponent(String(id)) + '/messages',
        { content: text },
        { silent: true }
      );
    } catch (e) {
      error = e;
    }
    if (this._unloaded) return;
    if (error) {
      this.setData({ sending: false });
      if (error.code === 401) return;
      wx.showToast({ title: error.message || '发送失败，请稍后重试', icon: 'none', duration: 2200 });
      return;
    }
    if (!msg || !msg.id) {
      this.setData({ sending: false });
      wx.showToast({ title: '发送失败，请稍后重试', icon: 'none' });
      return;
    }

    // 与本地缓存的消息合并（按 id 去重、升序），避免轮询竞态造成重复或丢失
    const raw = (this._rawMessages || []).slice();
    let exists = false;
    for (let i = 0; i < raw.length; i++) {
      if (Number(raw[i].id) === Number(msg.id)) {
        exists = true;
        break;
      }
    }
    if (!exists) raw.push(msg);
    raw.sort(function (a, b) {
      return (Number(a.id) || 0) - (Number(b.id) || 0);
    });
    this._rawMessages = raw;
    this._rawCount = raw.length;
    this._lastRawId = raw.length ? Number(raw[raw.length - 1].id) || 0 : 0;
    const type = this.data.conversationType || 'SERVICE';
    this._signature = raw.length + ':' + this._lastRawId + ':' + type;

    const messages = buildMessages(raw, type);
    this.setData({
      draft: '',
      sending: false,
      messages: messages,
      hasMessages: messages.length > 0,
      scrollInto: messages.length ? 'msg-' + messages[messages.length - 1].id : 'msg-empty'
    });
  }
});
