/**
 * Result-first rail briefs: the newest run-set history of one collection feeds
 * two read-only surfaces (a pass-rate strip on the collection row and a last
 * outcome dot with duration on each request row).
 *
 * The mapper helpers stay pure so the rail rendering rules can be unit tested
 * without a network hop; the composable only owns fetch, in-flight guarding and
 * the per-collection cache. Nothing here writes business state — run history is
 * read through the same paged door the page already uses.
 */
import { reactive, ref } from 'vue'
import {
  getRunSetDetail,
  listRunSets,
  type RunSetItem,
  type RunSetStepItem,
} from '@/api/apiTest'

/** Tone buckets shared by the strip and the per-row dot (no extra palette). */
export type RunTone = 'passed' | 'failed' | 'error' | 'skipped' | 'running' | 'none'

/** Step statuses: 0=pending 1=passed 2=assert-failed 3=execution-error 4=skipped. */
export function runToneOf(status: number | null | undefined): RunTone {
  if (status === null || status === undefined) return 'none'
  if (status === 1) return 'passed'
  if (status === 2) return 'failed'
  if (status === 3) return 'error'
  if (status === 4) return 'skipped'
  return 'running'
}

/**
 * Set lifecycle buckets: 0=queued 1=running 2=done-passed 3=done-with-failures
 * 4=interrupted. The numbers overlap the child run enum above, so
 * the strip must read them through THIS mapper: a passed set shares its 2 with
 * an assert-failed child run, and borrowing the child tone would paint a green
 * set red.
 */
export function setToneOf(status: number | null | undefined): RunTone {
  if (status === null || status === undefined) return 'none'
  if (status === 2) return 'passed'
  if (status === 3) return 'failed'
  if (status === 4) return 'skipped'
  return 'running'
}

/**
 * Newest-first run sets reduced to their outcome statuses, capped to `cap`.
 * The history door already returns newest first; the cap keeps the strip inside
 * one rail row however long the history grows.
 */
export function passRateStrip(sets: RunSetItem[], cap = 10): number[] {
  return sets.slice(0, cap).map((set) => set.status)
}

export interface RequestRunBrief {
  runId: number
  status: number
  durationMs: number | null
}

/**
 * Last landed child run per request. Set steps arrive in seq order, so a later
 * occurrence for the same request (re-run inside one set) wins.
 */
export function lastBriefByRequest(steps: RunSetStepItem[]): Record<number, RequestRunBrief> {
  const briefs: Record<number, RequestRunBrief> = {}
  steps.forEach((step) => {
    // Rows that never produced a run (pending children, phantom entries) carry
    // no outcome; Number.isFinite keeps a null/NaN wire value out without a
    // type-cast dance.
    if (!Number.isFinite(step.requestId) || step.requestId <= 0) return
    if (!Number.isFinite(step.runId) || step.runId <= 0) return
    briefs[step.requestId] = {
      runId: step.runId,
      status: step.status,
      durationMs: step.durationMs ?? null,
    }
  })
  return briefs
}

export interface CollectionRunBrief {
  strip: number[]
  lastSetId: number | null
  steps: Record<number, RequestRunBrief>
}

const emptyBrief: CollectionRunBrief = { strip: [], lastSetId: null, steps: {} }

export function useApiRunBrief() {
  const briefs = reactive<Record<number, CollectionRunBrief>>({})
  const pending = ref<Record<number, boolean>>({})

  function briefOf(collectionId: number | null): CollectionRunBrief {
    if (collectionId === null) return emptyBrief
    return briefs[collectionId] ?? emptyBrief
  }

  /**
   * Load (or refresh) one collection's brief. A repeat call while the first one
   * is in flight is dropped rather than queued: the rail only renders the last
   * loaded truth and the next selection or run completion re-reads anyway.
   */
  async function ensureLoaded(collectionId: number | null, force = false): Promise<void> {
    if (collectionId === null || collectionId <= 0) return
    if (pending.value[collectionId]) return
    if (!force && briefs[collectionId]) return
    pending.value = { ...pending.value, [collectionId]: true }
    try {
      const page = await listRunSets(collectionId, 1, 10)
      const sets = page.list ?? []
      const latest = sets.length > 0 ? sets[0] : null
      let steps: Record<number, RequestRunBrief> = {}
      if (latest) {
        const detail = await getRunSetDetail(latest.id)
        steps = lastBriefByRequest(detail.steps ?? [])
      }
      briefs[collectionId] = {
        strip: passRateStrip(sets),
        lastSetId: latest ? latest.id : null,
        steps,
      }
    } catch {
      // A failed read must not blank the rail; keep whatever was last known.
      if (!briefs[collectionId]) briefs[collectionId] = emptyBrief
    } finally {
      const nextPending = { ...pending.value }
      delete nextPending[collectionId]
      pending.value = nextPending
    }
  }

  return { briefOf, ensureLoaded }
}
