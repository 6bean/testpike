/**
 * Pointer-drag session lifecycle contract (drift-prevention gate).
 *
 * Reported product defect: the AI chat dock and the chat bubble sometimes
 * drift to other positions on their own — window-level move/up listeners
 * survived an interrupted drag (pointercancel, or a release lost outside the
 * browser window), so every LATER unpressed pointer move kept driving the
 * width/position and the live watchers persisted the ghost values into the
 * user's preference buckets.
 *
 * Behavior contract of the single fold (node layer, injected target — no DOM):
 * - only the session's pointerId drives moves (a second touch cannot hijack);
 * - a move with no button/contact held ENDS the session as cancelled;
 * - pointercancel ends it exactly once, as cancelled;
 * - a real pointerup ends it exactly once, NOT cancelled (commit path);
 * - all three listeners are detached at end (zero stuck session);
 * - the disposer detaches a live session without firing onEnd (unmount).
 *
 * Wiring contract (source-as-text, ?raw precedent):
 * - the dock strip, the bubble and the reservation band all route their drags
 *   through startPointerDragSession — no hand-rolled window listener pairs;
 * - repo-wide ratchet: no file under src may call
 *   window.addEventListener('pointermove' without the fold (a new surface
 *   skipping it fails the gate; the exempt list only shrinks).
 */
import { describe, expect, it } from 'vitest'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { startPointerDragSession } from '@/composables/usePointerDragSession'
import dockRaw from '@/components/ChatDock.vue?raw'
import fabRaw from '@/components/ChatFab.vue?raw'
import calendarRaw from '@/views/appauto/DeviceReservationCalendarView.vue?raw'

interface FakeEvent {
  type: string
  pointerId: number
  buttons: number
  clientX: number
  clientY: number
}

class FakeTarget {
  listeners = new Map<string, EventListener[]>()
  addEventListener(type: string, listener: EventListener): void {
    const arr = this.listeners.get(type) ?? []
    arr.push(listener)
    this.listeners.set(type, arr)
  }
  removeEventListener(type: string, listener: EventListener): void {
    this.listeners.set(type, (this.listeners.get(type) ?? []).filter((l) => l !== listener))
  }
  count(): number {
    let n = 0
    for (const arr of this.listeners.values()) n += arr.length
    return n
  }
  emit(type: string, ev: Partial<FakeEvent>): void {
    const e = { type, pointerId: 1, buttons: 1, clientX: 0, clientY: 0, ...ev } as unknown as PointerEvent
    for (const l of [...(this.listeners.get(type) ?? [])]) l(e)
  }
}

function down(target: FakeTarget, h: { onMove: (e: PointerEvent) => void; onEnd: (e: PointerEvent, cancelled: boolean) => void }, pointerId = 1) {
  return startPointerDragSession(
    { pointerId, clientX: 100, clientY: 100, buttons: 1 } as unknown as PointerEvent,
    h,
    target,
  )
}

describe('pointer drag session lifecycle', () => {
  it('routes moves for the session pointer and ignores other pointers', () => {
    const t = new FakeTarget()
    const moves: number[] = []
    down(t, { onMove: (e) => moves.push(e.clientX), onEnd: () => {} })
    t.emit('pointermove', { pointerId: 1, clientX: 120 })
    t.emit('pointermove', { pointerId: 2, clientX: 900 })
    expect(moves).toEqual([120])
  })

  it('a pointercancel ends the session once and detaches every listener', () => {
    const t = new FakeTarget()
    const ends: boolean[] = []
    const moves: number[] = []
    down(t, { onMove: (e) => moves.push(e.clientX), onEnd: (_e, cancelled) => ends.push(cancelled) })
    t.emit('pointercancel', { pointerId: 1 })
    t.emit('pointerup', { pointerId: 1 })
    t.emit('pointermove', { pointerId: 1, clientX: 500 })
    expect(ends).toEqual([true])
    expect(moves).toEqual([])
    expect(t.count()).toBe(0)
  })

  it('a ghost move (no button/contact held) ends the session as cancelled', () => {
    const t = new FakeTarget()
    const ends: boolean[] = []
    const moves: number[] = []
    down(t, { onMove: (e) => moves.push(e.clientX), onEnd: (_e, cancelled) => ends.push(cancelled) })
    t.emit('pointermove', { pointerId: 1, buttons: 1, clientX: 140 })
    t.emit('pointermove', { pointerId: 1, buttons: 0, clientX: 780 })
    t.emit('pointermove', { pointerId: 1, buttons: 0, clientX: 10 })
    expect(moves).toEqual([140])
    expect(ends).toEqual([true])
    expect(t.count()).toBe(0)
  })

  it('a real release ends once as NOT cancelled (commit path stays available)', () => {
    const t = new FakeTarget()
    const ends: boolean[] = []
    down(t, { onMove: () => {}, onEnd: (_e, cancelled) => ends.push(cancelled) })
    t.emit('pointerup', { pointerId: 1, clientX: 60 })
    t.emit('pointerup', { pointerId: 1, clientX: 60 })
    expect(ends).toEqual([false])
    expect(t.count()).toBe(0)
  })

  it('the disposer detaches a live session without firing onEnd', () => {
    const t = new FakeTarget()
    let endCount = 0
    const dispose = down(t, { onMove: () => {}, onEnd: () => { endCount += 1 } })
    dispose()
    dispose()
    t.emit('pointerup', { pointerId: 1 })
    expect(endCount).toBe(0)
    expect(t.count()).toBe(0)
  })
})

describe('draggable surfaces ride the single fold', () => {
  it('dock strip, bubble and reservation band all consume the session helper', () => {
    expect(dockRaw).toContain('startPointerDragSession')
    expect(fabRaw).toContain('startPointerDragSession')
    expect(calendarRaw).toContain('startPointerDragSession')
  })

  it('no surface keeps the hand-rolled window listener pair', () => {
    for (const [name, raw] of [['ChatDock', dockRaw], ['ChatFab', fabRaw], ['DeviceReservationCalendarView', calendarRaw]] as const) {
      expect(raw, name).not.toMatch(/window\.addEventListener\('pointer(move|up|cancel)'/)
    }
  })
})

describe('repo-wide ratchet: window pointer drags must route through the fold', () => {
  function walk(dir: string): string[] {
    const out: string[] = []
    for (const entry of readdirSync(dir)) {
      const p = join(dir, entry)
      if (statSync(p).isDirectory()) out.push(...walk(p))
      else if (/\.vue$|\.ts$/.test(entry)) out.push(p)
    }
    return out
  }

  it('zero files register window-level pointer listeners outside the session helper', () => {
    const offenders: string[] = []
    for (const file of walk('src')) {
      if (file.endsWith('usePointerDragSession.ts')) continue
      const src = readFileSync(file, 'utf8')
      if (/window\.addEventListener\(['"]pointer(move|up|cancel)['"]/.test(src) && !src.includes('startPointerDragSession')) {
        offenders.push(file)
      }
    }
    // Ratchet floor: a new hand-rolled window drag loop fails here. The
    // existing-out ledger for this batch = ChatDock + ChatFab + reservation
    // calendar, all folded; any later offender must use the helper, never
    // extend an exempt list.
    expect(offenders).toEqual([])
  })
})
