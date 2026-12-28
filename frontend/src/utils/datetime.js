export const pad = n => String(n).padStart(2, '0')
export const fmtDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
export const fmtTime = (d, sec = false) => `${pad(d.getHours())}:${pad(d.getMinutes())}${sec ? ':' + pad(d.getSeconds()) : ''}`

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

/** 当前时间之后最近的 30 分钟整点（至少留 15 分钟准备时间） */
export function nextSlot(base = new Date()) {
  const d = new Date(base.getTime() + 15 * 60000)
  d.setSeconds(0, 0)
  if (d.getMinutes() <= 30) d.setMinutes(30) ; else { d.setHours(d.getHours() + 1); d.setMinutes(0) }
  return d
}

/** 把时间向下取整到 30 分钟并返回 [date, HH:mm] */
export function splitSlot(d) {
  return [fmtDate(d), fmtTime(d)]
}

/** 默认推荐时段：最近可订 30 分钟整点，时长 2 小时 */
export function defaultRange(hours = 2) {
  const s = nextSlot()
  const e = new Date(s.getTime() + hours * 3600000)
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
