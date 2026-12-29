/**
 * 格式化与业务字典工具（纯函数，不依赖 wx，便于静态校验与复用）
 * 时间字符串统一为后端格式：YYYY-MM-DD HH:mm:ss
 */

function pad(n) {
  const v = Number(n);
  return v < 10 ? '0' + v : String(v);
}

/** 金额：两位小数字符串 */
function money(v) {
  const n = Number(v);
  return (isFinite(n) ? n : 0).toFixed(2);
}

/** 数值：无法转换时回退 */
function num(v, fallback) {
  const n = Number(v);
  return isFinite(n) ? n : fallback === undefined ? 0 : fallback;
}

/** 重量等数值展示：最多保留 digits 位小数并去掉末尾 0（如 120.00 → 120，120.50 → 120.5） */
function trimNum(v, digits) {
  const n = Number(v);
  if (!isFinite(n)) return '0';
  const d = digits === undefined ? 2 : digits;
  let s = n.toFixed(d);
  if (s.indexOf('.') >= 0) {
    s = s.replace(/0+$/, '').replace(/\.$/, '');
  }
  return s === '' || s === '-' ? '0' : s;
}

function formatDate(d) {
  const dt = d instanceof Date ? d : new Date(d);
  return dt.getFullYear() + '-' + pad(dt.getMonth() + 1) + '-' + pad(dt.getDate());
}

function formatClock(d) {
  const dt = d instanceof Date ? d : new Date(d);
  return pad(dt.getHours()) + ':' + pad(dt.getMinutes());
}

function formatDateTime(d) {
  const dt = d instanceof Date ? d : new Date(d);
  return formatDate(dt) + ' ' + formatClock(dt) + ':' + pad(dt.getSeconds());
}

/**
 * 解析后端时间字符串（兼容 "YYYY-MM-DD HH:mm:ss" / "YYYY-MM-DDTHH:mm:ss" / "YYYY-MM-DD"）
 * 手动拆分构造 Date，规避 iOS 对带横杠日期字符串解析不一致的问题。
 */
function parseDateTime(s) {
  if (!s) return null;
  if (s instanceof Date) return isNaN(s.getTime()) ? null : s;
  const m = String(s).match(/^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T](\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?/);
  if (!m) return null;
  const d = new Date(
    Number(m[1]),
    Number(m[2]) - 1,
    Number(m[3]),
    Number(m[4] || 0),
    Number(m[5] || 0),
    Number(m[6] || 0)
  );
  return isNaN(d.getTime()) ? null : d;
}

function addMinutes(d, minutes) {
  const base = d instanceof Date ? d : new Date(d);
  return new Date(base.getTime() + Number(minutes) * 60000);
}

function startOfDay(d) {
  const dt = d instanceof Date ? d : new Date(d);
  return new Date(dt.getFullYear(), dt.getMonth(), dt.getDate());
}

function sameDay(a, b) {
  const da = parseDateTime(a);
  const db = parseDateTime(b);
  if (!da || !db) return false;
  return da.getFullYear() === db.getFullYear() && da.getMonth() === db.getMonth() && da.getDate() === db.getDate();
}

/** 取时间字符串的日期部分 YYYY-MM-DD */
function dayOf(s) {
  return String(s || '').slice(0, 10);
}

function todayStr() {
  return formatDate(new Date());
}

/** 对话/通知中的日期分隔文案：今天 / 昨天 / YYYY-MM-DD */
function dayLabel(s) {
  const day = dayOf(s);
  if (!day) return '';
  if (day === todayStr()) return '今天';
  const y = new Date();
  y.setDate(y.getDate() - 1);
  if (day === formatDate(y)) return '昨天';
  return day;
}

/** 会话列表时间：今天显示 HH:mm，其余显示 MM-DD HH:mm */
function shortTime(s) {
  const str = String(s || '');
  if (!str) return '';
  return dayOf(str) === todayStr() ? str.slice(11, 16) : str.slice(5, 16);
}

/** HH:mm */
function clockOf(s) {
  return String(s || '').slice(11, 16);
}

function minutesBetween(startStr, endStr) {
  const a = parseDateTime(startStr);
  const b = parseDateTime(endStr);
  if (!a || !b) return 0;
  return Math.round((b.getTime() - a.getTime()) / 60000);
}

/** 时长文案：2 小时 / 1 小时 30 分钟 / 30 分钟 */
function durationText(minutes) {
  const m = Math.round(Number(minutes) || 0);
  if (m <= 0) return '0 分钟';
  const h = Math.floor(m / 60);
  const mm = m % 60;
  const parts = [];
  if (h > 0) parts.push(h + ' 小时');
  if (mm > 0) parts.push(mm + ' 分钟');
  return parts.join(' ');
}

/** 订厢状态：0 待支付 / 1 已支付 / 2 已核销 / 3 已完成 / 4 已取消 / 5 已爽约 */
function bookingStatus(s) {
  return { 0: '待支付', 1: '已支付', 2: '已核销', 3: '已完成', 4: '已取消', 5: '已爽约' }[Number(s)] || '未知状态';
}

function bookingStatusClass(s) {
  return { 0: 'tag-amber', 1: 'tag-blue', 2: 'tag-green', 3: 'tag-green', 4: 'tag-gray', 5: 'tag-red' }[Number(s)] || 'tag-gray';
}

/** 计费分段类型：1 分时 / 2 包段 / 3 阶梯 / 4 起步补差 / 5 换厢结转 */
function segTypeName(t) {
  return { 1: '分时', 2: '包段', 3: '阶梯', 4: '起步补差', 5: '换厢结转' }[Number(t)] || '计费';
}

/** 余额流水类型：1 充值 / 2 赠送 / 3 消费 / 4 退款 */
function txnTypeName(t) {
  return { 1: '充值', 2: '赠送', 3: '消费', 4: '退款' }[Number(t)] || '其他';
}

function txnTypeClass(t) {
  return { 1: 'txn-in', 2: 'txn-gift', 3: 'txn-out', 4: 'txn-refund' }[Number(t)] || 'txn-in';
}

/** 会员折扣：0.9 → 9.0 折 */
function discountText(rate) {
  const n = Number(rate);
  if (!isFinite(n) || n <= 0) return '—';
  return (n * 10).toFixed(1) + ' 折';
}

function isFuture(s) {
  const d = parseDateTime(s);
  return !!d && d.getTime() > Date.now();
}

module.exports = {
  pad: pad,
  money: money,
  num: num,
  trimNum: trimNum,
  formatDate: formatDate,
  formatClock: formatClock,
  formatDateTime: formatDateTime,
  parseDateTime: parseDateTime,
  addMinutes: addMinutes,
  startOfDay: startOfDay,
  sameDay: sameDay,
  dayOf: dayOf,
  todayStr: todayStr,
  dayLabel: dayLabel,
  shortTime: shortTime,
  clockOf: clockOf,
  minutesBetween: minutesBetween,
  durationText: durationText,
  bookingStatus: bookingStatus,
  bookingStatusClass: bookingStatusClass,
  segTypeName: segTypeName,
  txnTypeName: txnTypeName,
  txnTypeClass: txnTypeClass,
  discountText: discountText,
  isFuture: isFuture
};
