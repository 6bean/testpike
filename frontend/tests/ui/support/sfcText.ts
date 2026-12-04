import { join } from 'node:path'
import { expect } from 'vitest'

/** Single source for reading a single-file component's template block in UI contracts. */
export const SRC = join(__dirname, '..', '..', '..', 'src')

export function templateOf(src: string): string {
  const start = src.indexOf('<template>')
  expect(start, 'page must carry a template block').toBeGreaterThan(-1)
  let right = src.indexOf('<script', start)
  const styleAt = src.indexOf('<style', start)
  if (styleAt > start && (right < 0 || styleAt < right)) right = styleAt
  return src.slice(start, right < 0 ? src.length : right)
}

/** Inner text of every <div class="...cls..."> block via div pairing. */
export function divRegion(src: string, cls: string): string[] {
  const out: string[] = []
  const open = new RegExp(`<div[^>]*class="[^"]*\\b${cls}\\b[^"]*"[^>]*>`, 'g')
  let m: RegExpExecArray | null
  while ((m = open.exec(src)) !== null) {
    const start = m.index + m[0].length
    let depth = 1
    let i = start
    while (i < src.length && depth > 0) {
      if (src.startsWith('<div', i)) {
        depth += 1
        i += 4
      } else if (src.startsWith('</div>', i)) {
        depth -= 1
        i += 6
      } else {
        i += 1
      }
    }
    out.push(src.slice(start, depth === 0 ? i - 6 : src.length))
  }
  return out
}
