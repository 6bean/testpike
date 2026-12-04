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

export interface ScrollFollowOptions {
  /** the scrolling container, read lazily (it may mount after setup) */
  el: () => HTMLElement | null
  /** distance from the bottom (px) still counted as following */
  threshold?: number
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
  const following = ref(true)
  const unread = ref(0)

  function onScroll(): void {
    const el = options.el()
    if (!el) return
    const distanceToBottom = el.scrollHeight - el.scrollTop - el.clientHeight
    following.value = distanceToBottom < threshold
    if (following.value) unread.value = 0
  }

  function scrollToLatest(): void {
    void nextTick(() => {
      const el = options.el()
      if (el) el.scrollTop = el.scrollHeight
      options.afterScroll?.()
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
