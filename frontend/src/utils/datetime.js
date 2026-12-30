export const pad = n => String(n).padStart(2, '0')
export const fmtDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
export const fmtTime = (d, sec = false) => `${pad(d.getHours())}:${pad(d.getMinutes())}${sec ? ':' + pad(d.getSeconds()) : ''}`

/** 店铺营业时间：每日 08:00–22:00 */
export const BUSINESS_OPEN = '08:00'
export const BUSINESS_CLOSE = '22:00'

export function nowStr(offsetMin = 0) {
  const d = new Date(Date.now() + offsetMin * 60000)
  return `${fmtDate(d)} ${fmtTime(d, true)}`
}

export function parseLocal(s) {
  if (!s) return null
  const d = new Date(String(s).replace(' ', 'T'))
  return isNaN(d.getTime()) ? null : d
}

/** 把日期 + HH:mm(:ss) 拼成 yyyy-MM-dd HH:mm:ss */
export function combine(date, time) {
  if (!date || !time) return ''
  const t = time.length === 5 ? time + ':00' : time
  return `${date} ${t}`
}

/**
 * 营业时间内下一个可预订的 30 分钟整点（至少留 15 分钟准备时间）。
 * - 早于 08:00：取当天 08:00；
 * - 晚于 21:30（无法在 22:00 关门前完成最短 30 分钟预订）：取次日 08:00。
 */
export function nextSlot(base = new Date()) {
  const d = new Date(base.getTime() + 15 * 60000)
  d.setSeconds(0, 0)
  if (d.getMinutes() <= 30) d.setMinutes(30)
  else { d.setHours(d.getHours() + 1); d.setMinutes(0) }
  const open = new Date(d)
  open.setHours(8, 0, 0, 0)
  if (d < open) d.setTime(open.getTime())
  const lastStart = new Date(d)
  lastStart.setHours(21, 30, 0, 0)
  if (d > lastStart) {
    d.setDate(d.getDate() + 1)
    d.setHours(8, 0, 0, 0)
  }
  return d
}

/** 把时间向下取整到 30 分钟并返回 [date, HH:mm] */
export function splitSlot(d) {
  return [fmtDate(d), fmtTime(d)]
}

/** 默认推荐时段：最近可订的 30 分钟整点，时长默认 2 小时，结束不超过当日 22:00 */
export function defaultRange(hours = 2) {
  const s = nextSlot()
  const close = new Date(s)
  close.setHours(22, 0, 0, 0)
  let e = new Date(s.getTime() + hours * 3600000)
  if (e > close) e = close
  if (e.getTime() - s.getTime() < 30 * 60000) {
    s.setDate(s.getDate() + 1)
    s.setHours(8, 0, 0, 0)
    e = new Date(s.getTime() + hours * 3600000)
    const close2 = new Date(s)
    close2.setHours(22, 0, 0, 0)
    if (e > close2) e = close2
  }
  return [`${fmtDate(s)} ${fmtTime(s, true)}`, `${fmtDate(e)} ${fmtTime(e, true)}`]
}

export function toDateTime(date, time) {
  return parseLocal(combine(date, time))
}

export function minutesBetween(a, b) {
  return Math.round((new Date(b).getTime() - new Date(a).getTime()) / 60000)
}

export function rangeText(range) {
  if (!range || range.length !== 2) return ''
  return `${range[0].slice(5, 16)} ~ ${range[1].slice(5, 16)}`
}
