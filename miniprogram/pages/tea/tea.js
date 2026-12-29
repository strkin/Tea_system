/**
 * 我的存茶
 *  - GET /api/tea 返回当前会员自己的存茶列表
 *  - 展示罐号、茶名、品类、剩余克数、状态标签、到期日与临期提示
 *  - 状态取值参考后端：1 在存；3 已取回；4 已报损（Customer.vue 中非 1 且非 3 展示“已报损”）
 *  - 临期判断：status === 1 且（后端 nearExpire === true 或 daysLeft <= 30）；daysLeft 缺失时按到期日在前端兜底计算
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');

const DAY_MS = 86400000;

function buildTeaVM(t) {
  const status = Number(t.status);
  const active = status === 1;

  // 剩余天数：优先后端 daysLeft，缺失时按 expireDate 与今天计算
  let daysLeft = t.daysLeft;
  if ((daysLeft === null || daysLeft === undefined) && t.expireDate) {
    const exp = format.parseDateTime(String(t.expireDate) + ' 00:00:00');
    if (exp) {
      const now = new Date();
      const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
      daysLeft = Math.round((exp.getTime() - today.getTime()) / DAY_MS);
    }
  }
  const hasDays = typeof daysLeft === 'number' && isFinite(daysLeft);

  const remaining = Number(t.remainingGrams) || 0;
  const total = Number(t.totalGrams) || 0;
  let percent = 0;
  if (total > 0) {
    percent = Math.max(0, Math.min(100, Math.round((remaining / total) * 1000) / 10));
  }

  let badgeText = '';
  let badgeClass = 'tag-gray';
  let hintText = '';
  let hintClass = 'hint-amber';
  let expireDanger = false;
  let attention = false;

  if (!active) {
    if (status === 3) badgeText = '已取回';
    else if (status === 4) badgeText = '已报损';
    else if (status === 2) badgeText = '已报损';
    else badgeText = '已结束';
    badgeClass = 'tag-gray';
  } else if (hasDays && daysLeft < 0) {
    badgeText = '已过期';
    badgeClass = 'tag-red';
    hintText = '已超过到期日 ' + Math.abs(daysLeft) + ' 天，请联系门店处理或续存';
    hintClass = 'hint-red';
    expireDanger = true;
    attention = true;
  } else if (hasDays && daysLeft === 0) {
    badgeText = '今日到期';
    badgeClass = 'tag-amber';
    hintText = '今日到期，请尽快到店取用或联系门店续存';
    hintClass = 'hint-amber';
    expireDanger = true;
    attention = true;
  } else if (t.nearExpire || (hasDays && daysLeft <= 30)) {
    badgeText = hasDays ? '临期 ' + daysLeft + ' 天' : '即将到期';
    badgeClass = 'tag-amber';
    hintText = hasDays
      ? '将在 ' + daysLeft + ' 天后到期，请合理安排取用或联系门店续存'
      : '即将到期，请尽快取用或联系门店续存';
    hintClass = 'hint-amber';
    expireDanger = true;
    attention = true;
  } else {
    badgeText = '在存';
    badgeClass = 'tag-green';
  }

  return {
    id: t.id,
    canNo: t.canNo || '—',
    teaName: t.teaName || '未命名茶叶',
    category: t.category || '—',
    remainingText: format.trimNum(t.remainingGrams, 2),
    totalText: format.trimNum(t.totalGrams, 2),
    percent: percent,
    status: status,
    isActive: active,
    badgeText: badgeText,
    badgeClass: badgeClass,
    hintText: hintText,
    hasHint: !!hintText,
    hintClass: hintClass,
    attention: attention,
    expireDanger: expireDanger,
    storageDate: t.storageDate ? String(t.storageDate).slice(0, 10) : '—',
    expireDate: t.expireDate ? String(t.expireDate).slice(0, 10) : '—',
    remark: t.remark || ''
  };
}

Page({
  data: {
    loading: true,
    error: '',
    refreshing: false,
    teas: [],
    totalCount: 0,
    activeCount: 0,
    attentionCount: 0
  },

  onLoad() {
    auth.ensureLogin();
  },

  onShow() {
    if (!auth.ensureLogin()) return;
    // 首次进入或列表为空时展示加载态；已有列表时静默刷新
    this.loadTea(this.data.teas.length === 0);
  },

  onPullDownRefresh() {
    const stop = function () {
      wx.stopPullDownRefresh();
    };
    if (!auth.isLoggedIn()) {
      stop();
      return;
    }
    this.loadTea(false).then(stop, stop);
  },

  retryLoad() {
    this.setData({ loading: true, error: '' });
    this.loadTea(true);
  },

  async loadTea(showSpinner) {
    if (showSpinner) this.setData({ loading: true, error: '' });
    try {
      const list = await api.get('/api/tea', null, { silent: true });
      const teas = (Array.isArray(list) ? list : []).map(buildTeaVM);
      let activeCount = 0;
      let attentionCount = 0;
      for (let i = 0; i < teas.length; i++) {
        if (teas[i].isActive) activeCount += 1;
        if (teas[i].attention) attentionCount += 1;
      }
      this.setData({
        loading: false,
        error: '',
        teas: teas,
        totalCount: teas.length,
        activeCount: activeCount,
        attentionCount: attentionCount
      });
    } catch (e) {
      if (e && e.code === 401) return;
      if (this.data.teas.length === 0) {
        this.setData({ loading: false, error: (e && e.message) || '存茶信息加载失败，请稍后重试' });
      } else {
        wx.showToast({ title: '刷新失败，请稍后重试', icon: 'none' });
      }
    }
  },

  /** 手动刷新（静默，不整页转圈） */
  onRefresh() {
    if (this.data.refreshing) return;
    this.setData({ refreshing: true });
    wx.showToast({ title: '正在刷新…', icon: 'none', duration: 600 });
    this.loadTea(false).then(
      () => {
        this.setData({ refreshing: false });
      },
      () => {
        this.setData({ refreshing: false });
      }
    );
  },

  /** 存茶相关问题：进入在线客服会话（chat 页无 id 时会自动获取客服会话） */
  onContact() {
    wx.navigateTo({ url: '/pages/chat/chat' });
  },

  onGoBooking() {
    wx.switchTab({ url: '/pages/booking/booking' });
  }
});
