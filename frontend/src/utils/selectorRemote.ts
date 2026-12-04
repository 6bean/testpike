/**
 * Option merge for server-searched selects.
 *
 * A remote select replaces its option list with each server page. When the
 * selected row falls outside that page (narrowed keyword), the element would
 * lose its label, so the previously known row is carried back in front of the
 * fresh page. Ids stay unique; nothing is invented for an unknown selection.
 */
export interface IdOption {
  id: number
}

export function mergeRemoteOptions<T extends IdOption>(
  incoming: T[],
  selectedId: number | null | undefined,
  previous: T[] = [],
): T[] {
  const seen = new Set<number>()
  const page: T[] = []
  for (const item of incoming) {
    if (seen.has(item.id)) continue
    seen.add(item.id)
    page.push(item)
  }
  if (selectedId === null || selectedId === undefined || !Number.isInteger(selectedId) || selectedId <= 0) {
    return page
  }
  if (seen.has(selectedId)) return page
  const carried = previous.find((item) => item.id === selectedId)
  return carried ? [carried, ...page] : page
}

/**
 * Multi-select variant. Every currently chosen row that dropped out of the
 * fresh page is carried back in front so its label never collapses to a bare
 * id; ids stay unique and a chosen id that was never seen adds nothing.
 */
export function mergeRemoteOptionsMulti<T extends IdOption>(
  incoming: T[],
  selectedIds: number[],
  previous: T[] = [],
): T[] {
  const seen = new Set<number>()
  const page: T[] = []
  for (const item of incoming) {
    if (seen.has(item.id)) continue
    seen.add(item.id)
    page.push(item)
  }
  const chosen = new Set(selectedIds.filter((id) => Number.isInteger(id) && id > 0))
  const carried: T[] = []
  for (const item of previous) {
    if (!chosen.has(item.id) || seen.has(item.id)) continue
    seen.add(item.id)
    carried.push(item)
  }
  return [...carried, ...page]
}
