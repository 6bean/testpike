/**
 * Follow-widget contract: one scroll-follow implementation serves the batch
 * result list and the process tail (a second copy is how the two panels drifted
 * apart in the first place).
 *
 * Behaviours pinned here: the list stays pinned to its newest row while the
 * reader is at the bottom; scrolling up pauses the follow and counts the rows
 * that arrive meanwhile; returning to the bottom, or pressing the resume
 * action, lands on the newest row and clears the counter.
 */
import { describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, ref } from 'vue'
import { SCROLL_FOLLOW_THRESHOLD_PX, useScrollFollow } from '@/composables/useScrollFollow'

interface FakeScroller {
  scrollHeight: number
  clientHeight: number
  scrollTop: number
  getBoundingClientRect: () => { top: number; bottom: number }
}

function scroller(over: Partial<FakeScroller> = {}): FakeScroller {
  return {
    scrollHeight: 1000,
    clientHeight: 400,
    scrollTop: 600,
    getBoundingClientRect: () => ({ top: 0, bottom: 400 }),
    ...over,
  }
}

function withScope<T>(fn: () => T): T {
  const scope = effectScope()
  const out = scope.run(fn)!
  scope.stop()
  return out
}

describe('scroll follow widget', () => {
  it('starts pinned and keeps the newest row in view while at the bottom', () => {
    withScope(() => {
      const el = ref<FakeScroller | null>(scroller())
      const afterScroll = vi.fn()
      const follow = useScrollFollow({
        el: () => el.value as unknown as HTMLElement | null,
        afterScroll,
      })
      expect(follow.following.value).toBe(true)
      follow.notifyChange(3)
      expect(follow.unread.value).toBe(0)
      return afterScroll
    })
  })

  it('pauses when the reader scrolls up and counts what arrives', () => {
    withScope(() => {
      const el = ref<FakeScroller | null>(scroller({ scrollTop: 100 }))
      const follow = useScrollFollow({ el: () => el.value as unknown as HTMLElement | null })
      follow.onScroll()
      expect(follow.following.value).toBe(false)

      follow.notifyChange(2)
      expect(follow.unread.value).toBe(2)
      follow.notifyChange(1)
      expect(follow.unread.value).toBe(3)
      // a status flip of an existing row is not a new row
      follow.notifyChange(0)
      expect(follow.unread.value).toBe(3)
    })
  })

  it('resumes on scroll back to the bottom and clears the counter', () => {
    withScope(() => {
      const el = ref<FakeScroller | null>(scroller({ scrollTop: 100 }))
      const follow = useScrollFollow({ el: () => el.value as unknown as HTMLElement | null })
      follow.onScroll()
      follow.notifyChange(4)
      expect(follow.unread.value).toBe(4)

      el.value = scroller({ scrollTop: 600 })
      follow.onScroll()
      expect(follow.following.value).toBe(true)
      expect(follow.unread.value).toBe(0)
    })
  })

  it('resumeFollow lands on the newest row even from a paused state', async () => {
    let el: { scrollTop: number } | null = null
    withScope(() => {
      const box = ref<FakeScroller | null>(scroller({ scrollTop: 0 }))
      const follow = useScrollFollow({ el: () => box.value as unknown as HTMLElement | null })
      follow.onScroll()
      expect(follow.following.value).toBe(false)
      follow.notifyChange(5)
      expect(follow.unread.value).toBe(5)

      follow.resumeFollow()
      expect(follow.following.value).toBe(true)
      expect(follow.unread.value).toBe(0)
      el = box.value
    })
    await nextTick()
    await nextTick()
    // the scroll itself lands on the next tick, on the newest row: the pinned
    // offset is the bottom of the scrollable range (scrollHeight - clientHeight),
    // not raw scrollHeight (assertion corrected 2026-12-13, HEAD-repro red)
    expect((el as FakeScroller).scrollTop).toBe(
      (el as FakeScroller).scrollHeight - (el as FakeScroller).clientHeight,
    )
  })

  it('treats anything within the threshold of the bottom as following', () => {
    withScope(() => {
      const el = ref<FakeScroller | null>(
        scroller({ scrollTop: 600 - (SCROLL_FOLLOW_THRESHOLD_PX - 5) }),
      )
      const follow = useScrollFollow({ el: () => el.value as unknown as HTMLElement | null })
      follow.onScroll()
      expect(follow.following.value).toBe(true)

      el.value = scroller({ scrollTop: 600 - (SCROLL_FOLLOW_THRESHOLD_PX + 5) })
      follow.onScroll()
      expect(follow.following.value).toBe(false)
    })
  })

  it('no container yet: scroll tracking is a no-op, not a crash', () => {
    withScope(() => {
      const el = ref<FakeScroller | null>(null)
      const follow = useScrollFollow({ el: () => el.value as unknown as HTMLElement | null })
      expect(() => follow.onScroll()).not.toThrow()
      expect(follow.following.value).toBe(true)
    })
  })
})
