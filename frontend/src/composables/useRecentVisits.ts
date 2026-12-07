import { ref } from 'vue'
import type { FavoriteEntityType, FavoriteItem } from '@/api/favorite'



// Every local store in this app is namespaced with the tp_ prefix, and the
// recent-visit ledger is no exception. The key literal shipped by the
// open-source scrub had been replaced by the display mask (three repeated
// asterisks, kept here as LEGACY_MASK_KEY so the name never has to be written
// out), which is not a name and reads as redacted data. The ledger moves to its
// proper key and adopts whatever an earlier release stored under the mask, so
// an upgrade never drops a user's recent list.
const LEGACY_MASK_KEY = '*'.repeat(3)
const STORAGE_KEY = 'tp_recent_visits'
const MAX_RECENT = 10

/** One-time, non-destructive move off the masked key (newer entries win). */
function migrateLegacyKey(): void {
  try {
    const legacy = localStorage.getItem(LEGACY_MASK_KEY)
    if (!legacy) return
    const current = localStorage.getItem(STORAGE_KEY)
    if (!current) localStorage.setItem(STORAGE_KEY, legacy)
    localStorage.removeItem(LEGACY_MASK_KEY)
  } catch {
    // A blocked storage area must never break the panel.
  }
}

function load(): FavoriteItem[] {
  try {
    migrateLegacyKey()
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const arr = JSON.parse(raw)
    if (!Array.isArray(arr)) return []
    return arr.filter(
      (x: any) => x && typeof x.entityType === 'string' && typeof x.entityId === 'number' && typeof x.title === 'string',
    ) as FavoriteItem[]
  } catch {
    return []
  }
}

function save(items: FavoriteItem[]): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(items))
  } catch {
  }
}


export function getRecentVisits(): FavoriteItem[] {
  return load()
}


export function recordVisit(entityType: FavoriteEntityType, entityId: number, title: string): void {
  if (!entityId || !title) return
  const items = load().filter((i) => !(i.entityType === entityType && i.entityId === entityId))
  items.unshift({ entityType, entityId, title, favoritedAt: nowLocal() })
  const next = items.slice(0, MAX_RECENT)
  save(next)
}


export function useRecentVisits() {
  const recent = ref<FavoriteItem[]>(load())

  function clear(): void {
    save([])
    recent.value = []
  }

  return { recent, clear }
}

function nowLocal(): string {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}
