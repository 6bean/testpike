/**
 * Scroll follow for lists that keep growing while a background process runs.
 *
 * A list pins itself to the newest row until the reader scrolls up; scrolling
 * back to the bottom resumes the follow, and the rows that arrived while the
 * reader was looking elsewhere are counted so the pause badge can say how many
 * are waiting. One implementation feeds every following list (process tails,
 * batch result lists) so the pause badge, its counter and the jump action
 * behave identically everywhere instead of drifting per panel.
 */
import { nextTick, ref, type Ref } from 'vue'

/** Distance from the bottom (px) that still counts as "following". */
export const SCROLL_FOLLOW_THRESHOLD_PX = 40

/**
 * Attribution guard window after a programmatic pin (ms). Chromium's scroll
 * anchoring can move scrollTop BY ITSELF when the windowed re-render swaps
 * the rows around the viewport (2026-12-12 tail-window defect: jump-to-latest
 * landed mid-segment, reopened drawers unpinned silently). A scroll event
 * carrying an offset that is neither the pinned one nor near the bottom is
 * only blamed on the reader OUTSIDE this window; inside it the handle re-pins
 * — unless real reader input (wheel/touch/keyboard) already arrived, which
 * releases the guard immediately so the read position is honoured.
 */
export const SCROLL_PIN_GUARD_MS = 120

export interface ScrollFollowOptions {
  /** the scrolling container, read lazily (it may mount after setup) */
  el: () => HTMLElement | null
  /** distance from the bottom (px) still counted as following */
  threshold?: number
  /** guard window after a pin, see SCROLL_PIN_GUARD_MS; 0 disables it */
  guardMs?: number
  /**
   * Extra work right after the container scrolled to the bottom — a virtual
   * window has to re-sync its visible segment there.
   */
  afterScroll?: () => void
}

export interface ScrollFollowHandle {
  /** true while the list keeps landing on its newest row */
  following: Ref<boolean>
  /** rows that arrived while following was paused */
  unread: Ref<number>
  onScroll: () => void
  scrollToLatest: () => void
  resumeFollow: () => void
  /**
   * Rows appended or row state changed. Following keeps the newest row in
   * view; paused accumulates the count and runs the caller's own re-sync.
   */
  notifyChange: (delta: number, whenPaused?: () => void) => void
  /** Pause deliberately (e.g. jumping to an older row) */
  pause: () => void
}

export function useScrollFollow(options: ScrollFollowOptions): ScrollFollowHandle {
  const threshold = options.threshold ?? SCROLL_FOLLOW_THRESHOLD_PX
  const guardMs = options.guardMs ?? SCROLL_PIN_GUARD_MS
  const following = ref(true)
  const unread = ref(0)
  /**
   * Offset last set by a programmatic pin (null = nothing pinned yet). Scroll
   * events reach the handler AFTER the assignment they describe, and frames
   * landing in between grew scrollHeight — re-measuring distance-from-bottom
   * alone then reads a pure content growth as "the reader scrolled up" and
   * un-pins the follow forever (2026-12-12 tail-window defect: the drawer
   * stayed on the oldest segment while rows streamed in). The container being
   * still at the pinned offset is the attribution: the reader never moves a
   * viewport by exactly zero, so this event was ours — re-pin, keep following.
   */
  let pinnedTop: number | null = null
  /** Timestamp until which off-pin scroll events are treated as browser noise. */
  let guardUntil = 0
  /** Container the input doors are bound to (null = never bound yet). */
  let doorEl: HTMLElement | null = null

  function releaseGuard(): void {
    guardUntil = 0
  }

  /**
   * Watch for real reader input on the container so the guard can yield to it
   * within the same frame. Element-scoped listeners die with the node (R57:
   * no window-level accumulation); re-binding an element change detaches the
   * previous host first.
   */
  function ensureInputDoors(el: HTMLElement): void {
    if (doorEl === el || typeof el.addEventListener !== 'function') return
    if (doorEl && typeof doorEl.removeEventListener === 'function') {
      doorEl.removeEventListener('wheel', releaseGuard)
      doorEl.removeEventListener('touchstart', releaseGuard)
      doorEl.removeEventListener('keydown', releaseGuard)
    }
    doorEl = el
    el.addEventListener('wheel', releaseGuard, { passive: true })
    el.addEventListener('touchstart', releaseGuard, { passive: true })
    el.addEventListener('keydown', releaseGuard)
  }

  /** Land exactly on the bottom and remember where that was. */
  function pin(el: HTMLElement): void {
    el.scrollTop = Math.max(0, el.scrollHeight - el.clientHeight)
    pinnedTop = el.scrollTop
    guardUntil = guardMs > 0 ? Date.now() + guardMs : 0
    ensureInputDoors(el)
  }

  function onScroll(): void {
    const el = options.el()
    if (!el) return
    const distanceToBottom = el.scrollHeight - el.scrollTop - el.clientHeight
    if (distanceToBottom < threshold) {
      following.value = true
      unread.value = 0
      pinnedTop = el.scrollTop
      return
    }
    if (following.value && pinnedTop !== null && Math.abs(el.scrollTop - pinnedTop) <= 2) {
      // Grew under a still-pinned viewport: not a reader action — re-pin.
      pin(el)
      return
    }
    if (following.value && Date.now() < guardUntil) {
      // Still inside the guard of our own pin: an offset we did not write is
      // browser anchoring noise from the window re-render, not the reader.
      pin(el)
      return
    }
    following.value = false
  }

  function scrollToLatest(): void {
    void nextTick(() => {
      const el = options.el()
      if (el) pin(el)
      options.afterScroll?.()
      if (!following.value) return
      void nextTick(() => {
        const again = options.el()
        // The re-sync above can re-slice window pads and change the scroll
        // height again right after the landing — without one correction pass
        // jump-to-latest stops short of the tail (mid-segment land, same
        // defect report). Only while still following.
        if (again) pin(again)
      })
    })
  }

  function resumeFollow(): void {
    following.value = true
    unread.value = 0
    scrollToLatest()
  }

  function pause(): void {
    following.value = false
  }

  function notifyChange(delta: number, whenPaused?: () => void): void {
    if (following.value) {
      scrollToLatest()
      return
    }
    if (delta > 0) unread.value += delta
    whenPaused?.()
  }

  return { following, unread, onScroll, scrollToLatest, resumeFollow, notifyChange, pause }
}
