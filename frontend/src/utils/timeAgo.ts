

import { i18n } from './i18n'

const MIN = 60_000
const HOUR = 3_600_000
const DAY = 86_400_000

function pad(n: number): string {
  return n < 10 ? `0${n}` : String(n)
}

// Relative-time wording follows the active UI locale (R83): labels ride the
// timeAgo.* keys in both locale files, so an English console never renders
// Chinese time chips.
function label(key: string, named?: Record<string, string | number>): string {
  return i18n.global.t(key, named ?? {}) as string
}


export function timeAgo(iso: string | null | undefined, now = Date.now()): string {
  if (!iso) return '-'
  const ts = Date.parse(iso.includes('T') ? iso : iso.replace(' ', 'T'))
  if (Number.isNaN(ts)) return iso.slice(0, 16)
  const diff = now - ts
  if (diff < MIN) return label('timeAgo.justNow')
  if (diff < HOUR) return label('timeAgo.minutes', { n: Math.floor(diff / MIN) })
  if (diff < DAY) return label('timeAgo.hours', { n: Math.floor(diff / HOUR) })
  const d = new Date(ts)
  const hm = `${pad(d.getHours())}:${pad(d.getMinutes())}`
  if (diff < 2 * DAY) return label('timeAgo.yesterday', { hm })
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${hm}`
}
