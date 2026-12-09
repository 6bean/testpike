import { useRoute, useRouter } from 'vue-router'
import type { Ref } from 'vue'
import { resolveSpaceIdFromQuery, withMockJumpQuery } from '@/utils/mockJump'

/**
 * AG batch shared URL wiring for the mock pages that pick a space
 * (docs / scenarios / recording / inspector tabs). One implementation of the
 * §12a pre-filter contract (red line: reuse >=2 must be extracted, no
 * per-page copy): a spaceId riding the URL lands only if it exists in the
 * freshly loaded space list (honest consumption, never a guessed id); every
 * pick writes the query back so reload / back navigation keeps the context.
 *
 * AN-4 embedding contract (defect report 2026-12-08): the workbench hosts a
 * tab view with an injected space id while the URL may still carry a STALE
 * ?spaceId= from the retired standalone pages (syncSpaceToUrl wrote the local
 * pick onto the workbench URL, and deep links could land one space behind the
 * route param). A query-carried pick must never steer an embedded view into
 * another space — the row data loads from the host space, while anything
 * derived from the local pick (the routing handle inside the access URL, the
 * published-state notes) used to follow the stale id. Host ownership is
 * therefore resolved here, once, for every consumer.
 */
export interface MockSpaceHost {
  /** True when the view runs embedded as a workbench tab (host owns the space). */
  embedded: () => boolean
  /** The host-injected space id (route param), null when absent. */
  spaceId: () => number | null
}

export function useMockSpaceUrlPick(
  pickedSpace: Ref<number | null>,
  projectId: Ref<number | null>,
  host?: MockSpaceHost,
) {
  const route = useRoute()
  const router = useRouter()

  /** Apply a URL-carried spaceId to the loaded list; returns the resolved id or null. */
  function pickFromQuery(ids: number[]): number | null {
    // Embedded tabs: the host space is the only authority — a stale query
    // residue must not re-point the page into a different space.
    if (host?.embedded()) return null
    return resolveSpaceIdFromQuery(route.query.spaceId, ids)
  }

  /**
   * The one entry every loadSpaces consumer calls once the list has arrived
   * (this used to be a copy-paste block on all four mock tab views — one of
   * them then composed its access URL from the drifted local pick).
   * Embedded: follow the host id and re-sync the query so the URL stops
   * lying; standalone: honest query pre-fill, first-item fallback.
   */
  function applyUrlSpacePick(ids: number[]): void {
    if (host?.embedded()) {
      pickedSpace.value = host.spaceId()
      void syncSpaceToUrl()
      return
    }
    const fromQuery = pickFromQuery(ids)
    if (fromQuery != null) pickedSpace.value = fromQuery
    else if (!ids.includes(pickedSpace.value ?? -1)) {
      pickedSpace.value = ids[0] ?? null
    }
    void syncSpaceToUrl()
  }

  /** Write the current project/space pick back into the URL query. */
  async function syncSpaceToUrl(): Promise<void> {
    await router.replace(
      withMockJumpQuery(route.query, { projectId: projectId.value, spaceId: pickedSpace.value }),
    )
  }

  return { pickFromQuery, applyUrlSpacePick, syncSpaceToUrl }
}
