/**
 * Shared server-paged option source for project pickers.
 *
 * The login snapshot (auth.projects) holds every visible project — thousands
 * at live scale — so pickers rendering it inline mount an unbounded option
 * tree that blocks interactions (scale-safety rule, SE group stepping:
 * capped keyword page per request). One page (20 rows) is fetched on first
 * open so the dropdown is never empty-by-design, and each keystroke narrows
 * through the server keyword search instead of the local option list.
 *
 * Also keeps an id->name cache of every fetched row so an already-pinned
 * selection outside the current page still renders a readable label
 * (snapshot lookup fallback, honest #id last resort — never a guess).
 */
import { ref } from 'vue'
import { getProjects } from '@/api/project'
import { useAuthStore } from '@/stores/auth'

export const PROJECT_OPTION_PAGE_SIZE = 20

export interface ProjectOption {
  projectId: number
  projectName: string
}

export function useProjectSearchOptions(onError?: (e: unknown) => void) {
  const auth = useAuthStore()
  const options = ref<ProjectOption[]>([])
  const searching = ref(false)
  const nameCache = new Map<number, string>()
  let firstPageLoaded = false

  async function fetchPage(keyword: string): Promise<void> {
    searching.value = true
    try {
      const kw = keyword.trim()
      const res = await getProjects({
        keyword: kw || undefined,
        page: 1,
        size: PROJECT_OPTION_PAGE_SIZE,
      })
      options.value = res.list.map((p) => ({ projectId: p.id, projectName: p.name }))
      for (const o of options.value) nameCache.set(o.projectId, o.projectName)
      firstPageLoaded = true
    } catch (e) {
      options.value = []
      if (onError) onError(e)
    } finally {
      searching.value = false
    }
  }

  /** el-select remote-method: one capped server page per query change. */
  function search(keyword: string): void {
    void fetchPage(keyword)
  }

  /** Load the default page the first time a dropdown opens. */
  function ensureLoaded(): void {
    if (!firstPageLoaded && options.value.length === 0) void fetchPage('')
  }

  /** Display label for a pinned id: fetched cache first, visible snapshot
   *  second (name lookup only, no option DOM), honest #id fallback last. */
  function nameOf(projectId: number): string {
    return (
      nameCache.get(projectId) ??
      auth.projects.find((p) => p.projectId === projectId)?.projectName ??
      `#${projectId}`
    )
  }

  return { options, searching, search, ensureLoaded, nameOf }
}

/**
 * Pre-aliased bindings for the picker template contract (options / searching /
 * search / ensureLoaded / nameOf under fixed template names). Sites consume
 * this single source with one line instead of repeating the destructure block
 * (R40: no second copy of the same wiring).
 */
export function useProjectPickerBindings(onError?: (e: unknown) => void) {
  const s = useProjectSearchOptions(onError)
  return {
    projectOptions: s.options,
    projectSearching: s.searching,
    searchProjects: s.search,
    ensureProjectsLoaded: s.ensureLoaded,
    projectNameOf: s.nameOf,
  }
}
