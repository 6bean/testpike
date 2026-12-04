/**
 * Typewriter reveal pacer for streamed dialog text.
 *
 * Why: the frame pump delivers answer deltas at whatever cadence the model +
 * ledger produce (median ~14ms, but with 100-500ms jitter bands and whole
 * stalls behind tool rounds followed by a burst). Painting each arrival
 * straight onto the answer made growth look "chunky". This pacer decouples
 * arrival from paint: frames feed a queue, and one animation frame reveals a
 * proportional chunk — a few characters per frame at live cadence, catching up
 * smoothly (never teleporting) after a burst. The same idea is what makes the
 * commercial chat UIs read as continuous typing.
 *
 * Contract pinned by tests/comp/chatStreamRevealPacer.test.ts:
 * - growth is monotonic and NEVER invents text: revealed + pending always
 *   equals exactly the fed characters, in feed order;
 * - a proportional drain converges (a burst of N lands within O(log N) ticks),
 *   so a finished turn never hides content behind a long animation;
 * - flush() applies the whole remainder synchronously — terminal frames
 *   (done/error), stream failure, thread switch and unmount all flush first,
 *   so what lands on screen is exactly the ledger, byte-for-byte;
 * - stop() drops the loop WITHOUT draining (the caller decided the turn is
 *   gone) — the animation can outlive no owner and leaks no frame callback.
 *
 * Scheduling is injectable so the logic is testable without a browser clock.
 */

export type RevealSink<T> = (target: T, chunk: string) => void

export interface RevealPacerOptions<T> {
  /** Chars revealed at minimum per tick while anything is pending. */
  minStep?: number
  /** Fraction of the backlog drained per tick (proportional catch-up). */
  drainRatio?: number
  /** Clock seam: defaults to requestAnimationFrame, else a 16ms timeout. */
  schedule?: (tick: () => void) => void
}

export interface RevealPacer<T> {
  feed(target: T, text: string): void
  flush(): void
  stop(): void
  pendingLength(): number
}

const DEFAULT_MIN_STEP = 2
const DEFAULT_DRAIN_RATIO = 0.25

function defaultSchedule(tick: () => void): void {
  if (typeof requestAnimationFrame === 'function') {
    requestAnimationFrame(() => tick())
  } else {
    setTimeout(tick, 16)
  }
}

/** Never cut between a surrogate pair (an emoji split across a reveal tick
 *  would paint as two invalid halves). */
function safeCut(text: string, want: number): number {
  const cut = Math.min(text.length, Math.max(1, want))
  if (cut < text.length) {
    const code = text.charCodeAt(cut - 1)
    if (code >= 0xd800 && code <= 0xdbff) {
      return cut + 1
    }
  }
  return cut
}

export function createRevealPacer<T>(
  sink: RevealSink<T>,
  options: RevealPacerOptions<T> = {},
): RevealPacer<T> {
  const minStep = options.minStep ?? DEFAULT_MIN_STEP
  const drainRatio = options.drainRatio ?? DEFAULT_DRAIN_RATIO
  const schedule = options.schedule ?? defaultSchedule

  let target: T | null = null
  let backlog = ''
  let armed = false
  let stopped = false

  const drainAll = () => {
    if (!backlog || target === null) {
      backlog = ''
      return
    }
    const whole = backlog
    backlog = ''
    sink(target, whole)
  }

  const pump = () => {
    armed = false
    if (stopped) return
    if (!backlog || target === null) return
    const step = Math.max(minStep, Math.ceil(backlog.length * drainRatio))
    const cut = safeCut(backlog, step)
    const chunk = backlog.slice(0, cut)
    backlog = backlog.slice(cut)
    sink(target, chunk)
    if (backlog) {
      armed = true
      schedule(pump)
    }
  }

  return {
    feed(nextTarget, text) {
      if (stopped || !text) return
      if (target !== null && nextTarget !== target) {
        // Turns never overlap on one surface, but defend the order anyway:
        // seal the previous target fully before the new one starts.
        drainAll()
      }
      target = nextTarget
      backlog += text
      if (!armed) {
        armed = true
        schedule(pump)
      }
    },
    flush: drainAll,
    stop() {
      stopped = true
      armed = false
      backlog = ''
      target = null
    },
    pendingLength() {
      return backlog.length
    },
  }
}
