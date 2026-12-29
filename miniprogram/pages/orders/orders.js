/**
 * 我的订单
 *  - GET /api/bookings 列表：状态标签、包厢、时段、金额、入场码
 *  - 待支付订单“去支付”：走统一支付（bizType=BOOKING），金额以服务端订单为准
 *  - 待支付 / 已支付订单可取消（确认弹窗），展示退款结果
 *  - onShow 与下拉刷新时重新加载
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const format = require('../../utils/format');
const pay = require('../../utils/pay');

function buildOrderVM(b) {
  const status = Number(b.status);
  const startTime = b.startTime || '';
  const endTime = b.endTime || '';
  const sameDay = startTime.slice(0, 10) === endTime.slice(0, 10);
  const startText = startTime ? startTime.slice(5, 16) : '—';
  const endText = endTime ? (sameDay ? endTime.slice(11, 16) : endTime.slice(5, 16)) : '—';
  const paid = Number(b.paidAmount) || 0;
  const refund = Number(b.refundAmount) || 0;

  let paidLine = '';
  if (status === 4) {
    if (refund > 0) paidLine = '退款 ¥' + format.money(refund);
    else if (paid > 0) paidLine = '已付 ¥' + format.money(paid);
  } else if (status === 0) {
    paidLine = paid > 0 ? '已付 ¥' + format.money(paid) + '，需补差' : '尚未支付';
  } else if (paid > 0) {
    paidLine = '已付 ¥' + format.money(paid);
  }

  const payMethod = Number(b.payMethod);
  let payMethodText = '';
  if (payMethod === 1) payMethodText = '在线支付';
  else if (payMethod === 2) payMethodText = '余额支付';

  return {
    id: b.id,
    bookingNo: b.bookingNo || '',
    roomName: b.roomName || '包厢',
    usePackageText: Number(b.usePackage) === 1 ? '包段计价' : '分时计价',
    status: status,
    statusText: format.bookingStatus(status),
    statusClass: format.bookingStatusClass(status),
    startText: startText,
    endText: endText,
    totalText: format.money(b.totalAmount),
    paidLine: paidLine,
    showEntryCode: (status === 1 || status === 2) && !!b.entryCode,
    entryCode: b.entryCode || '',
    showPayMethod: !!payMethodText && status !== 0 && status !== 4,
    payMethodText: payMethodText,
    canPay: status === 0,
    canCancel: status === 0 || status === 1,
    inactive: status === 4 || status === 5,
    showCancelNote: status === 4 && !!b.cancelReason,
    cancelReason: b.cancelReason || ''
  };
}

Page({
  data: {
    loading: true,
    error: '',
    orders: [],
    pendingCount: 0,
    payingId: null,
    cancellingId: null
  },

  onLoad() {
    auth.ensureLogin();
  },

  onShow() {
    if (!auth.ensureLogin()) return;
    this.loadOrders();
  },

  onPullDownRefresh() {
    const stop = function () {
      wx.stopPullDownRefresh();
    };
    if (!auth.isLoggedIn()) {
      stop();
      return;
    }
    this.loadOrders().then(stop, stop);
  },

  retryLoad() {
    this.setData({ loading: true, error: '' });
    this.loadOrders();
  },

  async loadOrders() {
    try {
      const list = await api.get('/api/bookings', null, { silent: true });
      const orders = (list || []).map(buildOrderVM);
      let pending = 0;
      for (let i = 0; i < orders.length; i++) {
        if (orders[i].canPay) pending += 1;
      }
      this.setData({ orders: orders, pendingCount: pending, loading: false, error: '' });
    } catch (e) {
      if (e && e.code === 401) return;
      if (this.data.orders.length) return; // 已有数据时保留旧列表
      this.setData({ loading: false, error: (e && e.message) || '加载失败，请稍后重试' });
    }
  },

  /** 待支付订单：统一支付（bizType=BOOKING） */
  async onPay(e) {
    if (this.data.payingId) return;
    const id = Number(e.currentTarget.dataset.id);
    const orders = this.data.orders;
    let order = null;
    for (let i = 0; i < orders.length; i++) {
      if (Number(orders[i].id) === id) {
        order = orders[i];
        break;
      }
    }
    if (!order || !order.canPay) return;

    this.setData({ payingId: id });
    let result;
    try {
      result = await pay.unifiedPay({ bizType: 'BOOKING', bizId: id, channel: 'JSAPI' });
    } catch (err) {
      result = { status: 'FAILED', message: (err && err.message) || '发起支付失败' };
    }
    this.setData({ payingId: null });
    if (result && result.code === 401) return;

    if (result.status === 'SUCCESS') {
      wx.showToast({ title: '支付成功', icon: 'success' });
      await this.loadOrders();
      return;
    }
    if (result.status === 'PENDING') {
      wx.showModal({
        title: '支付结果确认中',
        content: '支付结果确认中，请稍后在订单中查看。',
        showCancel: false,
        confirmText: '知道了',
        confirmColor: '#14524c'
      });
      await this.loadOrders();
      return;
    }
    if (result.status === 'CANCELLED') {
      wx.showToast({ title: '已取消支付', icon: 'none' });
      await this.loadOrders();
      return;
    }
    wx.showModal({
      title: '支付未完成',
      content: (result.message || '支付失败，请稍后重试') + '，订单仍为待支付，可稍后重试。',
      showCancel: false,
      confirmText: '知道了',
      confirmColor: '#14524c'
    });
    await this.loadOrders();
  },

  /** 取消订单：先确认，再调用取消接口 */
  onCancel(e) {
    if (this.data.cancellingId || this.data.payingId) return;
    const id = Number(e.currentTarget.dataset.id);
    const orders = this.data.orders;
    let order = null;
    for (let i = 0; i < orders.length; i++) {
      if (Number(orders[i].id) === id) {
        order = orders[i];
        break;
      }
    }
    if (!order || !order.canCancel) return;
    wx.showModal({
      title: '取消订厢',
      content: '确认取消该订厢？将按距离开场时间执行退改规则。',
      confirmText: '确认取消',
      confirmColor: '#d9534f',
      cancelText: '再想想',
      success: (res) => {
        if (res.confirm) this.doCancel(id);
      }
    });
  },

  async doCancel(id) {
    if (this.data.cancellingId) return;
    this.setData({ cancellingId: id });
    let res = null;
    let error = null;
    try {
      res = await api.post('/api/bookings/' + id + '/cancel', { reason: '顾客取消' }, { silent: true });
    } catch (e) {
      error = e;
    }
    this.setData({ cancellingId: null });
    if (error) {
      if (!error.code || error.code !== 401) {
        wx.showToast({ title: error.message || '取消失败，请稍后重试', icon: 'none', duration: 2400 });
      }
      if (auth.isLoggedIn()) await this.loadOrders();
      return;
    }
    const refund = Number(res && res.refundAmount) || 0;
    if (refund > 0) {
      wx.showModal({
        title: '已取消预订',
        content: '退款 ¥' + format.money(refund) + ' 已按退改规则处理，请留意到账。',
        showCancel: false,
        confirmText: '知道了',
        confirmColor: '#14524c'
      });
    } else {
      wx.showToast({ title: '已取消预订', icon: 'success' });
    }
    await this.loadOrders();
  },

  onGoBooking() {
    wx.switchTab({ url: '/pages/booking/booking' });
  }
});
