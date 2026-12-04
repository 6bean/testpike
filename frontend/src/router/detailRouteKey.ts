import type { RouteLocationNormalizedLoaded } from 'vue-router'

/**
 * The routed screen keeps one component instance while only the `:id` param
 * changes, and detail screens read that id once at setup. Without a key the
 * previous record stays on screen and no server read follows, so a handoff or a
 * search jump to another record appears to do nothing.
 *
 * Returns a key that changes with the id (fresh setup for the new record) and
 * stays undefined for routes without an `id` param, so list views and their
 * keep-alive caches keep the current reuse behaviour.
 */
export function detailRouteKey(
  route: Pick<RouteLocationNormalizedLoaded, 'name' | 'params'>
): string | undefined {
  const id = route.params.id
  if (id === undefined) {
    return undefined
  }
  return `${route.name === undefined ? '' : String(route.name)}-${String(id)}`
}
