/**
 * 订厢页
 *  1. 选日期（picker mode="date"）与开始/结束时间（各自独立的 picker mode="time"，严格校验 30 分钟刻度）
 *  2. 查询可订包厢并选择
 *  3. 对分时 / 包段各调用一次 /api/bookings/quote，同时展示两张价格卡片：
 *       - 严格更便宜才标“更省”（价格相同不标）
 *       - 默认选中更省的一种（相同则默认分时），可点击卡片手动切换
 *  4. 提交 POST /api/bookings 后直接走统一支付（bizType=BOOKING），按结果提示并跳转订单页
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');
const pay = require('../../utils/pay');
const config = require('../../utils/config');

const HALF_HOUR_MS = 30 * 60000;

/** 时间是否为 30 分钟刻度 */
function isHalfHourClock(clock) {
  const parts = String(clock || '').split(':');
  if (parts.length !== 2) return false;
  const h = Number(parts[0]);
  const m = Number(parts[1]);
  if (!isFinite(h) || !isFinite(m)) return false;
  if (h < 0 || h > 23 || m < 0 || m > 59) return false;
  return m % 30 === 0;
}

function clockOf(d) {
  return format.pad(d.getHours()) + ':' + format.pad(d.getMinutes());
}

/** 默认时段：营业时间每日 08:00–22:00，最近的 30 分钟刻度（至少留 30 分钟准备时间），时长 2 小时（不超过 22:00） */
function defaultTime() {
  const base = new Date(Date.now() + 30 * 60000);
  base.setSeconds(0, 0);
  if (base.getMinutes() <= 30) {
    base.setMinutes(30);
  } else {
    base.setHours(base.getHours() + 1);
    base.setMinutes(0);
  }
  const dayOpen = new Date(base.getFullYear(), base.getMonth(), base.getDate(), 8, 0);
  if (base.getTime() < dayOpen.getTime()) base.setTime(dayOpen.getTime());
  let start = base;
  const lastStart = new Date(start.getFullYear(), start.getMonth(), start.getDate(), 21, 30);
  if (start.getTime() > lastStart.getTime()) {
    start = new Date(start.getFullYear(), start.getMonth(), start.getDate() + 1, 8, 0);
  }
  const closeTime = new Date(start.getFullYear(), start.getMonth(), start.getDate(), 22, 0);
  let end = new Date(start.getTime() + 120 * 60000);
  if (end.getTime() > closeTime.getTime()) end = closeTime;
  if (end.getTime() - start.getTime() < HALF_HOUR_MS) {
    // 当天已无足够时长：顺延到次日 08:00–10:00
    start = new Date(start.getFullYear(), start.getMonth(), start.getDate() + 1, 8, 0);
    end = new Date(start.getTime() + 120 * 60000);
  }
  return { date: format.formatDate(start), startClock: clockOf(start), endClock: clockOf(end) };
}

/** 把 quote 接口响应整理成页面展示用的视图模型（金额统一两位小数） */
function makeQuoteVM(q, planKey) {
  if (!q) return null;
  const discount = Number(q.memberDiscount) || 0;
  const rate = Number(q.discountRate);
  const hasDiscount = discount > 0;
  const planName = planKey === 'pkg' ? '包段计价' : '分时计价';
  let subText;
  if (planKey === 'pkg') {
    subText = '包段时长内一口价，超出按规则加收';
  } else if (hasDiscount) {
    subText = '原价 ¥' + format.money(q.originalAmount) + ' · 会员优惠 -¥' + format.money(discount);
  } else {
    subText = '按闲时 / 忙时单价分段计算';
  }
  const segments = [];
  const rawSegs = q.segments || [];
  for (let i = 0; i < rawSegs.length; i++) {
    const s = rawSegs[i];
    segments.push({
      key: 'seg-' + i,
      label: format.segTypeName(s.segmentType) + ' · ' + format.durationText(s.durationMinutes),
      amountText: format.money(s.amount)
    });
  }
  return {
    planKey: planKey,
    planName: planName,
    payableText: format.money(q.payableAmount),
    originalText: format.money(q.originalAmount),
    discountText: format.money(discount),
    hasDiscount: hasDiscount,
    totalMinutes: Number(q.totalMinutes) || 0,
    durationText: format.durationText(q.totalMinutes),
    rateText: isFinite(rate) && rate > 0 ? format.discountText(rate) : '',
    segments: segments,
    hasSegments: segments.length > 0,
    subText: subText,
    cheaper: false
  };
}

Page({
  data: {
    // 日期 / 时间选择
    minDate: '',
    maxDate: '',
    date: '',
    startClock: '',
    endClock: '',
    startValue: '',
    endValue: '',
    durationText: '',
    timeError: '',
    // 查询可订
    searching: false,
    searched: false,
    rooms: [],
    loadError: '',
    // 选中的包厢
    selectedRoomId: null,
    selectedRoom: null,
    // 双价报价
    quoteLoading: false,
    quoteError: '',
    quoteTime: null,
    quotePkg: null,
    pkgAvailable: false,
    cheaperPlan: '',
    plan: 'time',
    activeQuote: null,
    quoteTip: '',
    submitText: '',
    // 提交
    submitting: false
  },

  onLoad() {
    this._hasInit = false;
    this._searchSeq = 0;
    this._quoteSeq = 0;
    auth.ensureLogin();
  },

  onShow() {
    if (!auth.ensureLogin()) return;
    if (!this._hasInit) {
      this._hasInit = true;
      this.initTime();
      return;
    }
    // 保留上次选择；若未选中包厢且开始时间已过期，自动重置为默认时段
    if (!this.data.selectedRoomId && !this.data.quoteTime) {
      const start = format.parseDateTime(this.data.startValue);
      if (!start || start.getTime() <= Date.now()) {
        this.initTime();
      }
    }
  },

  /** 初始化日期、起止时间与可选范围 */
  initTime() {
    const t = defaultTime();
    const now = new Date();
    const max = new Date(
      now.getFullYear(),
      now.getMonth(),
      now.getDate() + config.booking.maxAdvanceDays,
      12,
      0
    );
    const startValue = t.date + ' ' + t.startClock + ':00';
    const endValue = t.date + ' ' + t.endClock + ':00';
    const mins = format.minutesBetween(startValue, endValue);
    this.setData({
      minDate: format.formatDate(now),
      maxDate: format.formatDate(max),
      date: t.date,
      startClock: t.startClock,
      endClock: t.endClock,
      startValue: startValue,
      endValue: endValue,
      durationText: mins > 0 ? format.durationText(mins) : ''
    });
    this.invalidateResult();
  },

  /** 根据日期与起止时间重算 startValue / endValue / 时长 */
  refreshTimeValues() {
    const d = this.data;
    const startValue = d.date && d.startClock ? d.date + ' ' + d.startClock + ':00' : '';
    const endValue = d.date && d.endClock ? d.date + ' ' + d.endClock + ':00' : '';
    const mins = format.minutesBetween(startValue, endValue);
    this.setData({
      startValue: startValue,
      endValue: endValue,
      durationText: mins > 0 ? format.durationText(mins) : ''
    });
  },

  /** 使查询结果、选中包厢与报价失效（同时作废进行中的请求） */
  invalidateResult() {
    this._searchSeq = (this._searchSeq || 0) + 1;
    this._quoteSeq = (this._quoteSeq || 0) + 1;
    this.setData({
      searching: false,
      searched: false,
      rooms: [],
      loadError: '',
      selectedRoomId: null,
      selectedRoom: null,
      quoteLoading: false,
      quoteError: '',
      quoteTime: null,
      quotePkg: null,
      pkgAvailable: false,
      cheaperPlan: '',
      plan: 'time',
      activeQuote: null,
      quoteTip: '',
      submitText: '',
      timeError: ''
    });
  },

  /** 校验日期与时间（严格 30 分钟刻度、结束晚于开始、开始晚于当前时间） */
  validateTime() {
    const d = this.data;
    if (!d.date) return '请选择到店日期';
    if (!d.startClock || !d.endClock) return '请选择开始时间和结束时间';
    if (!isHalfHourClock(d.startClock) || !isHalfHourClock(d.endClock)) {
      return '时间需为 30 分钟刻度（如 10:00、10:30）';
    }
    if (d.startClock < '08:00' || d.endClock > '22:00') {
      return '营业时间为每日 08:00–22:00，请在该时段内选择';
    }
    const start = format.parseDateTime(d.date + ' ' + d.startClock + ':00');
    const end = format.parseDateTime(d.date + ' ' + d.endClock + ':00');
    if (!start || !end) return '日期或时间格式不正确';
    if (end.getTime() <= start.getTime()) return '结束时间需晚于开始时间（仅支持当天内时段）';
    if ((end.getTime() - start.getTime()) % HALF_HOUR_MS !== 0) return '时段需为 30 分钟的整数倍';
    if (start.getTime() <= Date.now()) return '开始时间需晚于当前时间';
    return '';
  },

  // ---------- 日期 / 时间选择（独立弹出） ----------
  onDateChange(e) {
    const date = e.detail.value;
    if (!date || date === this.data.date) return;
    this.setData({ date: date });
    this.refreshTimeValues();
    this.invalidateResult();
  },

  onStartTimeChange(e) {
    const v = e.detail.value;
    if (!isHalfHourClock(v)) {
      wx.showToast({ title: '请选择 30 分钟刻度（如 10:00、10:30）', icon: 'none' });
      return;
    }
    if (v === this.data.startClock) return;
    this.setData({ startClock: v });
    this.refreshTimeValues();
    this.invalidateResult();
  },

  onEndTimeChange(e) {
    const v = e.detail.value;
    if (!isHalfHourClock(v)) {
      wx.showToast({ title: '请选择 30 分钟刻度（如 10:00、10:30）', icon: 'none' });
      return;
    }
    if (v === this.data.endClock) return;
    this.setData({ endClock: v });
    this.refreshTimeValues();
    this.invalidateResult();
  },

  // ---------- 查询可订包厢 ----------
  async onSearch() {
    if (this.data.searching) return;
    const timeErr = this.validateTime();
    if (timeErr) {
      this.setData({ timeError: timeErr });
      wx.showToast({ title: timeErr, icon: 'none' });
      return;
    }
    const startValue = this.data.startValue;
    const endValue = this.data.endValue;
    this.invalidateResult();
    const seq = this._searchSeq;
    this.setData({ searching: true, searched: false, loadError: '' });
    try {
      const rooms = await api.get(
        '/api/bookings/available',
        { start: startValue, end: endValue },
        { silent: true }
      );
      if (seq !== this._searchSeq) return;
      const list = (rooms || []).map(function (r) {
        return {
          id: r.id,
          roomNo: r.roomNo || '',
          roomName: r.roomName || '包厢 ' + (r.roomNo || r.id),
          roomType: r.roomType || '包厢',
          capacity: r.capacity || 0,
          equipment: r.equipment || '',
          remark: r.remark || '',
          metaText: (r.roomType || '包厢') + ' · 可坐 ' + (r.capacity ? r.capacity + ' 人' : '—')
        };
      });
      this.setData({ searching: false, searched: true, rooms: list });
      if (!list.length) {
        wx.showToast({ title: '该时段暂无可订包厢，请换个时间试试', icon: 'none' });
      }
    } catch (e) {
      if (seq !== this._searchSeq) return;
      if (e && e.code === 401) {
        this.setData({ searching: false });
        return;
      }
      this.setData({
        searching: false,
        searched: true,
        rooms: [],
        loadError: (e && e.message) || '查询失败，请稍后重试'
      });
    }
  },

  // ---------- 选包厢并获取分时 / 包段两份报价 ----------
  onSelectRoom(e) {
    const id = Number(e.currentTarget.dataset.id);
    const rooms = this.data.rooms;
    let room = null;
    for (let i = 0; i < rooms.length; i++) {
      if (Number(rooms[i].id) === id) {
        room = rooms[i];
        break;
      }
    }
    if (!room) return;
    if (this.data.quoteLoading && Number(this.data.selectedRoomId) === id) return;
    this.setData({ selectedRoomId: room.id, selectedRoom: room });
    this.loadQuotes();
  },

  async loadQuotes() {
    const roomId = this.data.selectedRoomId;
    const startValue = this.data.startValue;
    const endValue = this.data.endValue;
    if (!roomId || !startValue || !endValue) return;
    const seq = ++this._quoteSeq;
    this.setData({
      quoteLoading: true,
      quoteError: '',
      quoteTime: null,
      quotePkg: null,
      pkgAvailable: false,
      cheaperPlan: '',
      plan: 'time',
      activeQuote: null,
      quoteTip: '',
      submitText: ''
    });
    const base = { roomId: roomId, startTime: startValue, endTime: endValue };
    let quoteTime = null;
    let quotePkg = null;
    try {
      const results = await Promise.all([
        api.post('/api/bookings/quote', { roomId: base.roomId, startTime: base.startTime, endTime: base.endTime, usePackage: false }, { silent: true }),
        api.post('/api/bookings/quote', { roomId: base.roomId, startTime: base.startTime, endTime: base.endTime, usePackage: true }, { silent: true }).catch(function () {
          return null; // 包段报价失败视为不可用，仅展示分时价
        })
      ]);
      quoteTime = results[0];
      quotePkg = results[1];
    } catch (e) {
      if (seq !== this._quoteSeq) return;
      if (e && e.code === 401) {
        this.setData({ quoteLoading: false });
        return;
      }
      this.setData({ quoteLoading: false, quoteError: (e && e.message) || '报价失败，请稍后重试' });
      return;
    }
    if (seq !== this._quoteSeq) return;

    const timeVM = makeQuoteVM(quoteTime, 'time');
    if (!timeVM) {
      this.setData({ quoteLoading: false, quoteError: '报价失败，请稍后重试' });
      return;
    }
    const pkgOk = !!(quotePkg && quotePkg.packageUsed);
    const pkgVM = pkgOk ? makeQuoteVM(quotePkg, 'pkg') : null;

    // 严格更便宜才标“更省”；价格相同不标
    let cheaperPlan = '';
    if (pkgVM) {
      const a = Number(quoteTime.payableAmount) || 0;
      const b = Number(quotePkg.payableAmount) || 0;
      if (b < a - 1e-9) cheaperPlan = 'pkg';
      else if (a < b - 1e-9) cheaperPlan = 'time';
    }
    timeVM.cheaper = cheaperPlan === 'time';
    if (pkgVM) pkgVM.cheaper = cheaperPlan === 'pkg';

    // 默认选中更省的一种（价格相同 / 无包段价时默认分时）
    const plan = cheaperPlan === 'pkg' ? 'pkg' : 'time';
    let activeQuote = plan === 'pkg' ? pkgVM : timeVM;
    if (!activeQuote) activeQuote = timeVM;

    let quoteTip;
    if (!pkgOk) {
      quoteTip = '该包厢暂未配置包段价，仅按分时计费。';
    } else if (cheaperPlan) {
      quoteTip = '已默认选中更省的' + (cheaperPlan === 'pkg' ? '包段价' : '分时价') + '，可点击卡片手动切换。';
    } else {
      quoteTip = '两种计价方式价格相同，已默认为分时价，可点击卡片手动切换。';
    }

    this.setData({
      quoteLoading: false,
      quoteError: '',
      quoteTime: timeVM,
      quotePkg: pkgVM,
      pkgAvailable: pkgOk,
      cheaperPlan: cheaperPlan,
      plan: plan,
      activeQuote: activeQuote,
      quoteTip: quoteTip,
      submitText: '确认预订并支付 ¥' + activeQuote.payableText
    });
  },

  onRetryQuote() {
    this.loadQuotes();
  },

  onSelectPlan(e) {
    const plan = e.currentTarget.dataset.plan;
    if (plan !== 'time' && plan !== 'pkg') return;
    if (plan === 'pkg' && !this.data.pkgAvailable) return;
    if (plan === this.data.plan) return;
    const activeQuote = plan === 'pkg' ? this.data.quotePkg : this.data.quoteTime;
    if (!activeQuote) return;
    this.setData({
      plan: plan,
      activeQuote: activeQuote,
      submitText: '确认预订并支付 ¥' + activeQuote.payableText
    });
  },

  // ---------- 提交订单并直接支付 ----------
  async onSubmit() {
    if (this.data.submitting) return;
    const timeErr = this.validateTime();
    if (timeErr) {
      this.setData({ timeError: timeErr });
      wx.showToast({ title: timeErr, icon: 'none' });
      return;
    }
    if (!this.data.selectedRoomId) {
      wx.showToast({ title: '请先选择包厢', icon: 'none' });
      return;
    }
    if (!this.data.activeQuote) {
      wx.showToast({ title: '报价尚未完成，请稍候', icon: 'none' });
      return;
    }
    const payload = {
      roomId: this.data.selectedRoomId,
      startTime: this.data.startValue,
      endTime: this.data.endValue,
      usePackage: this.data.plan === 'pkg'
    };
    this.setData({ submitting: true });
    let booking = null;
    try {
      booking = await api.post('/api/bookings', payload, { silent: true });
    } catch (e) {
      this.setData({ submitting: false });
      if (e && e.code === 401) return;
      wx.showToast({ title: (e && e.message) || '预订失败，请稍后重试', icon: 'none', duration: 2400 });
      if (e && (e.code === 409 || e.code === 403)) {
        // 时段刚被占用或账号受限：刷新可订列表
        this.onSearch();
      }
      return;
    }
    if (!booking || !booking.id) {
      this.setData({ submitting: false });
      wx.showToast({ title: '预订失败：未返回订单信息', icon: 'none' });
      return;
    }

    // 订单已创建（待支付）：直接发起统一支付（bizType=BOOKING）
    let result;
    try {
      result = await pay.unifiedPay({ bizType: 'BOOKING', bizId: booking.id, channel: 'JSAPI' });
    } catch (err) {
      result = { status: 'FAILED', message: (err && err.message) || '发起支付失败' };
    }
    this.setData({ submitting: false });
    if (result && result.code === 401) return;
    this.handlePayResult(booking, result || { status: 'FAILED' });
  },

  /** 根据支付结果提示，并跳转订单页（订单在待支付状态下已保留） */
  handlePayResult(booking, result) {
    const status = result.status;
    let title = '支付未完成';
    let content = '';
    if (status === 'SUCCESS') {
      title = '支付成功';
      content =
        '已成功预订「' + (booking.roomName || '包厢') + '」，入场码 ' +
        (booking.entryCode || '请到订单中查看') + '，请准时到店核销。';
    } else if (status === 'PENDING') {
      title = '支付结果确认中';
      content = '支付结果确认中，请稍后在“我的订单”中查看。';
    } else if (status === 'CANCELLED') {
      title = '已取消支付';
      content = '订单已保留在“我的订单”中，可在开场前继续完成支付。';
    } else {
      title = '支付未完成';
      content = (result.message || '支付失败，请稍后重试') + '。订单已保留在“我的订单”中，可稍后重试支付。';
    }
    wx.showModal({
      title: title,
      content: content,
      showCancel: false,
      confirmText: '查看订单',
      confirmColor: '#14524c',
      complete: () => {
        // 本次时段已占用：清空查询结果，避免回到订厢页继续使用旧报价
        this.invalidateResult();
        wx.switchTab({ url: '/pages/orders/orders' });
      }
    });
  }
});
