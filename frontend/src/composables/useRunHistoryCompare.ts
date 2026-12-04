/**
 * Run-history compare view: the newest two runs of one interface compared, with
 * only the changed leaves listed.
 *
 * The diff itself is core-owned (compareRuns wire mirror); this module keeps the
 * read state and the "changed only" reduction so the history pane can default to
 * a short list instead of asking the user to pick two rows first.
 */
import { reactive } from 'vue'
import { compareRuns, type ResponseCompareView, type ResponseDiffEntry } from '@/api/apiTest'

export interface RunHistoryCompareState {
  leftId: number | null
  rightId: number | null
  loading: boolean
  error: string
  view: ResponseCompareView | null
}

/** The wire only carries changed leaves, so the pane lists them as-is. */
export function changedEntries(view: ResponseCompareView | null): ResponseDiffEntry[] {
  return view ? view.entries : []
}

export function useRunHistoryCompare() {
  const state = reactive<RunHistoryCompareState>({
    leftId: null,
    rightId: null,
    loading: false,
    error: '',
    view: null,
  })
  // Guards against a slow response landing after the open request switched.
  let token = 0

  async function load(leftId: number, rightId: number): Promise<void> {
    if (state.leftId === leftId && state.rightId === rightId && (state.view || state.loading)) return
    const mine = ++token
    state.leftId = leftId
    state.rightId = rightId
    state.loading = true
    state.error = ''
    try {
      const view = await compareRuns(leftId, rightId)
      if (mine !== token) return
      state.view = view
    } catch (e) {
      if (mine !== token) return
      // The interceptor already toasted; the pane keeps the words inline too so
      // a failed compare is never a blank box.
      state.error = e instanceof Error ? e.message : ''
      state.view = null
    } finally {
      if (mine === token) state.loading = false
    }
  }

  function reset(): void {
    token++
    state.leftId = null
    state.rightId = null
    state.loading = false
    state.error = ''
    state.view = null
  }

  return { state, load, reset }
}
