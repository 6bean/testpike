/**
 * Floating chat entry — late-arriving blocked bands (pager re-clamp) contract.
 *
 * The list routes mount the table and its pagination strip asynchronously, so
 * the bubble's mount-time clamp cannot see the pager band. When the pager
 * arrives the bubble must step off it on its own — otherwise the strip is
 * unreachable for pointer users (the batch journey reproduced exactly that:
 * the pager button was intercepted by the bubble).
 *
 * Pins three things:
 * - geometry: a band unknown at mount time still pushes the bubble out;
 * - wiring: band nodes appearing/removing and resizing are watched, and the
 *   re-clamp reuses the single geometry source (clampFabPosition + the same
 *   blockedBands reader), never a second coordinate path;
 * - lifecycle: watchers are coalesced to one pass per frame and released on
 *   unmount (pending frame cancelled, both observers disconnected).
 */
import { describe, expect, it } from 'vitest'
import fabRaw from '@/components/ChatFab.vue?raw'
import { FAB_SIZE, clampFabPosition, defaultFabPosition } from '@/composables/useChatFabPosition'
import { templateOf } from './support/sfcText'

const VP = { width: 1440, height: 900 }
const HEADER = { top: 0, bottom: 60, left: 0, right: 1440 }
/** Pager strip that only exists after the table has loaded its rows. */
const LATE_PAGER = { top: 850, bottom: 900, left: 1000, right: 1440 }

function overlaps(p: { left: number; top: number }, band: typeof LATE_PAGER): boolean {
  return p.left < band.right && p.left + FAB_SIZE > band.left && p.top < band.bottom && p.top + FAB_SIZE > band.top
}

describe('late pager band forces the bubble off the strip', () => {
  it('default slot overlaps the pager, re-clamp with the band present clears it', () => {
    const slot = defaultFabPosition(VP)
    expect(overlaps(slot, LATE_PAGER)).toBe(true)

    const settled = clampFabPosition(slot.left, slot.top, VP, [HEADER, LATE_PAGER])
    expect(overlaps(settled, LATE_PAGER)).toBe(false)
    expect(overlaps(settled, HEADER)).toBe(false)
    // stays inside the viewport with the 12px safety margin
    expect(settled.left).toBeGreaterThanOrEqual(12)
    expect(settled.top).toBeGreaterThanOrEqual(12)
  })

  it('a pager that disappears leaves room again (removal re-clamp is meaningful)', () => {
    const parked = clampFabPosition(defaultFabPosition(VP).left, defaultFabPosition(VP).top, VP, [HEADER, LATE_PAGER])
    const freed = clampFabPosition(parked.left, parked.top, VP, [HEADER])
    expect(freed.top).toBeGreaterThanOrEqual(parked.top)
    expect(overlaps(freed, HEADER)).toBe(false)
  })
})

describe('band watching wiring', () => {
  it('observes pagination nodes appearing and resizing, not just mount time', () => {
    expect(fabRaw).toContain('new MutationObserver')
    expect(fabRaw).toContain('observe(document.body, { childList: true, subtree: true })')
    expect(fabRaw).toContain('new ResizeObserver')
    expect(fabRaw).toContain(".querySelectorAll('.el-pagination')")
    expect((fabRaw.match(/watchBandLayout\(\)/g) ?? []).length).toBe(2)
  })

  it('re-clamp reuses the single geometry source and the same band reader', () => {
    const body = fabRaw.slice(fabRaw.indexOf('function scheduleBandReclamp'))
    expect(body).toContain('clampFabPosition(')
    expect(body).toContain('blockedBands()')
    // no second coordinate path: the watcher never reads rects itself
    expect(body).not.toContain('getBoundingClientRect')
  })

  it('coalesces to one pass per frame', () => {
    expect(fabRaw).toContain('requestAnimationFrame')
    expect(fabRaw).toMatch(/if \(bandReclampFrame !== 0\) return/)
  })
})

describe('watcher lifecycle is paired', () => {
  it('unmount disconnects both observers and cancels the pending frame', () => {
    expect(fabRaw).toContain('stopBandLayoutWatch()')
    const stop = fabRaw.slice(fabRaw.indexOf('function stopBandLayoutWatch'))
    expect(stop).toContain('bandObserver?.disconnect()')
    expect(stop).toContain('bandSizeObserver?.disconnect()')
    expect(stop).toContain('cancelAnimationFrame(bandReclampFrame)')
  })

  it('the bubble template still renders a single entry with its a11y attributes', () => {
    const tpl = templateOf(fabRaw)
    expect(tpl).toContain('class="ai-chat-fab"')
    expect(tpl).toContain('role="button"')
    expect(tpl).toContain('aria-label')
  })
})
