/**
 * Generic fault-tolerant pass over a list of work items.
 *
 * Two faces share one implementation: the stage0 scenario enumeration (a slow
 * or failing row must never abort the whole plan) and the batch retry pass
 * (K failed rows re-queued through a bounded window with a per-row receipt).
 * The worker pool keeps the in-flight bound structural — exactly min(width,
 * items) lanes pull the next item whenever one settles. An operator stop cuts
 * the claiming of new items; an item dropped mid-flight by that stop is a cut,
 * not a failure, because painting it as a failure sends the operator hunting a
 * fault that never happened. Every settled item is reported as it settles so
 * the caller can show live progress instead of a blind spinner.
 */
export interface PassSettleEvent {
  /** position of the settled item inside the input list */
  index: number
  status: 'success' | 'failed'
  durationMs: number
  /** size of the whole pass, so the caller shows i/N without extra state */
  total: number
  message?: string
}

export interface PassOutcome {
  completed: number
  failures: Array<{ index: number; message: string }>
  /** true when the caller's stop signal cut the pass short */
  stopped: boolean
  /** items the pass never claimed because it was stopped */
  remaining: number
}

export async function runFaultTolerantPass<T>(
  items: T[],
  runOne: (item: T) => Promise<unknown>,
  onSettled?: (event: PassSettleEvent) => void,
  concurrency = 1,
  signal?: AbortSignal,
): Promise<PassOutcome> {
  const width = Number.isFinite(concurrency) ? Math.max(1, Math.floor(concurrency)) : 1
  const failures: Array<{ index: number; message: string }> = []
  let completed = 0
  let cursor = 0
  const worker = async (): Promise<void> => {
    while (cursor < items.length && !signal?.aborted) {
      const index = cursor++
      const startedAt = Date.now()
      try {
        await runOne(items[index])
        completed += 1
        onSettled?.({ index, status: 'success', durationMs: Date.now() - startedAt, total: items.length })
      } catch (err) {
        if (signal?.aborted) continue
        const message = err instanceof Error ? err.message : String(err)
        failures.push({ index, message })
        onSettled?.({ index, status: 'failed', durationMs: Date.now() - startedAt, total: items.length, message })
      }
    }
  }
  await Promise.all(Array.from({ length: Math.min(width, items.length) }, worker))
  // settle order under a wide window is not list order; callers list failures
  // by row, so sort once here
  failures.sort((a, b) => a.index - b.index)
  return {
    completed,
    failures,
    stopped: signal?.aborted === true,
    remaining: Math.max(0, items.length - completed - failures.length),
  }
}
