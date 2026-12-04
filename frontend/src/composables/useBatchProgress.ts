import { computed, ref } from 'vue'

/**
 * Progress ledger for client-side fan-out loops (one request per row, no
 * server job behind them). R62 says an initiated action longer than the
 * first-frame budget must show state and process without a manual refresh;
 * for these local loops the honest surface is a done/total cursor the badge
 * reads, a per-row failure ledger with a reason (R63: failures are named,
 * never swallowed) and a retry pass that clears the entry on success.
 *
 * Single source: the case-detail baseline batch read and the web-element
 * ledger batch approve both consume this composable instead of each keeping
 * their own counters (R40 — second consumer appeared in the same clearance
 * batch, so the helper is extracted once).
 */
export function useBatchProgress() {
  const total = ref(0)
  const done = ref(0)
  const running = ref(false)
  const failures = ref<Record<number, string>>({})

  const failureCount = computed(() => Object.keys(failures.value).length)
  const finishedWithFailures = computed(() => !running.value && failureCount.value > 0)

  function begin(rows: number): void {
    total.value = rows
    done.value = 0
    failures.value = {}
    running.value = rows > 0
  }

  function settle(id: number): void {
    done.value += 1
    if (done.value >= total.value) {
      running.value = false
    }
  }

  function succeed(id: number): void {
    const next = { ...failures.value }
    delete next[id]
    failures.value = next
    settle(id)
  }

  function fail(id: number, reason: string): void {
    failures.value = { ...failures.value, [id]: reason }
    settle(id)
  }

  /** A single-row retry re-arms the cursor without touching the totals, so
   *  the badge reads honestly while the repair request is in flight. */
  function retryStart(id: number): void {
    done.value = Math.max(0, done.value - 1)
    running.value = true
    void id
  }

  return { total, done, running, failures, failureCount, finishedWithFailures, begin, succeed, fail, retryStart }
}
