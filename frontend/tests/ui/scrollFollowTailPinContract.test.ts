/**
 * Tail-window follow-pin contract (defect: per-frame arrival silently unpins).
 *
 * Live repro (2026-12-12 solo window): while rows land one by one, the tail
 * drawer stayed on the OLDEST segment (20 rows, never the newest) and the
 * paused badge showed without any user action. Root-cause shape: the scroll
 * event dispatched by a programmatic "pin to bottom" lands LATER (event-loop
 * order), by which time new rows already grew scrollHeight — the old
 * re-evaluation read that distance-from-bottom as "the reader scrolled up"
 * and dropped the follow permanently.
 *
 * This contract pins the attribution rule: a scroll event while following,
 * where the container is still exactly at the programmatically pinned offset,
 * cannot come from the reader — content grew under a pinned viewport, so the
 * handle re-pins and keeps following. A genuine reader scroll (offset moved)
 * still pauses. Second pass: afterScroll (window re-sync) can change the
 * scroll height again after the first landing, so one correction pass is
 * owed, otherwise jump-to-latest stops short of the tail (mid-segment land).
 */
import { describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import { useScrollFollow } from '@/composables/useScrollFollow'

/** Minimal scrolling-container stand-in: only the geometry the follow logic reads. */
interface FakeBox {
  scrollTop: number
  scrollHeight: number
  clientHeight: number
}

function flush(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0))
}

function makeBox(scrollHeight: number, clientHeight = 260): FakeBox {
  return { scrollTop: 0, scrollHeight, clientHeight }
}

/** Box with listener doors so the composable can observe user input. */
interface DoorBox extends FakeBox {
  addEventListener: (type: string, fn: () => void) => void
  removeEventListener: (type: string, fn: () => void) => void
  fire: (type: string) => void
}

function makeDoorBox(scrollHeight: number, clientHeight = 260): DoorBox {
  const doors = new Map<string, Array<() => void>>()
  return {
    scrollTop: 0,
    scrollHeight,
    clientHeight,
    addEventListener: (type, fn) => {
      const list = doors.get(type) ?? []
      list.push(fn)
      doors.set(type, list)
    },
    removeEventListener: (type, fn) => {
      const list = doors.get(type) ?? []
      const at = list.indexOf(fn)
      if (at >= 0) list.splice(at, 1)
    },
    fire: (type) => {
      for (const fn of doors.get(type) ?? []) fn()
    },
  }
}

describe('scroll follow pin contract', () => {
  it('keeps following when a late scroll event races freshly appended rows', async () => {
    const box = makeBox(300)
    const follow = useScrollFollow({ el: () => box as HTMLElement })

    follow.scrollToLatest()
    await flush()
    expect(box.scrollTop).toBe(40) // pinned at the bottom of the 300px content

    // 2 rows land (44px); the browser now dispatches the scroll event queued
    // by the earlier programmatic pin — container is still at offset 40.
    box.scrollHeight = 344
    follow.onScroll()

    expect(follow.following.value).toBe(true)
    expect(follow.unread.value).toBe(0)
    expect(box.scrollTop).toBe(84) // re-pinned to the new bottom
  })

  it('still pauses when the reader actually moves the viewport away', () => {
    const box = makeBox(344)
    const follow = useScrollFollow({ el: () => box as HTMLElement })
    box.scrollTop = 84 // bottom
    follow.onScroll()
    expect(follow.following.value).toBe(true)

    box.scrollTop = 24 // reader scrolled up 60px, content unchanged
    follow.onScroll()
    expect(follow.following.value).toBe(false)
  })

  it('resumes following once the reader returns to the bottom', () => {
    const box = makeBox(344)
    const follow = useScrollFollow({ el: () => box as HTMLElement })
    follow.pause()
    expect(follow.following.value).toBe(false)

    box.scrollTop = box.scrollHeight - box.clientHeight
    follow.onScroll()
    expect(follow.following.value).toBe(true)
    expect(follow.unread.value).toBe(0)
  })

  it('corrects the landing when afterScroll changes the scroll height again', async () => {
    const box = makeBox(344)
    // the window re-sync re-slices pads: content grows again right after pin
    const follow = useScrollFollow({
      el: () => box as HTMLElement,
      afterScroll: () => { box.scrollHeight = 400 },
    })

    follow.resumeFollow()
    await flush()
    await nextTick()
    await flush()

    expect(box.scrollTop).toBe(140) // correction pass lands on the true tail
    expect(follow.following.value).toBe(true)
  })

  it('keeps the follow when a browser scroll-anchoring adjustment lands off the pin', async () => {
    // Real-browser shape (2026-12-12 solo window, reopened drawer replaying a
    // 121-row ledger): pin sets scrollTop, then the window segment swap replaces
    // the rendered rows and the browser's scroll anchoring ADJUSTS scrollTop on
    // its own and dispatches a scroll event. That adjustment is not the reader —
    // inside the attribution guard after a pin it must re-pin, not pause.
    const box = makeDoorBox(2783)
    const follow = useScrollFollow({ el: () => box as unknown as HTMLElement })
    follow.resumeFollow() // jump-to-latest from the paused read position
    await flush()
    await nextTick()
    await flush()
    expect(box.scrollTop).toBe(2523) // pinned at the bottom

    box.scrollTop = 690 // anchoring adjustment lands mid-segment
    follow.onScroll()
    expect(follow.following.value).toBe(true) // was: silent unpin, stuck mid-ledger
    expect(box.scrollTop).toBe(2523) // re-pinned onto the true tail
  })

  it('releases the attribution guard the moment the reader touches the wheel', async () => {
    // Negative control (R70 double-sided): a genuine reader input right after
    // a pin must pause immediately — the guard never yanks a reading user back.
    const box = makeDoorBox(2783)
    const follow = useScrollFollow({ el: () => box as unknown as HTMLElement })
    follow.resumeFollow()
    await flush()
    await nextTick()
    await flush()
    expect(box.scrollTop).toBe(2523)

    box.fire('wheel') // reader grabs the wheel / touch / keyboard
    box.scrollTop = 690
    follow.onScroll()
    expect(follow.following.value).toBe(false)
    expect(box.scrollTop).toBe(690) // the read position is honoured, no re-pin
  })

  it('counts unread frames while paused and never re-pins from the background', () => {
    const box = makeBox(344)
    const follow = useScrollFollow({ el: () => box as HTMLElement })
    follow.pause()

    follow.notifyChange(5)
    expect(follow.unread.value).toBe(5)
    expect(box.scrollTop).toBe(0) // paused: the viewport stays where the reader left it

    const resync = { ran: false }
    follow.notifyChange(2, () => { resync.ran = true })
    expect(follow.unread.value).toBe(7)
    expect(resync.ran).toBe(true)
  })
})
