/**
 * Adaptive multi-round cap .
 *
 * The round cap belongs to the server governance keys (`ai.gen.adaptive.max-rounds`,
 * hot-updated, factory 3, range 1-6). The page shows the value the server is
 * running with; it keeps no local default of its own, so a re-tuned cap never
 * disagrees with what the loop actually does. Unreadable value stays null and
 * the page renders the honest placeholder instead of a guessed number.
 *
 * Reading posture mirrors chatScrollBudget: the permission gates the remote
 * value only, and any failure keeps the placeholder (fail-soft).
 */
import { ref } from 'vue'
import { listConfigs } from '@/api/config'
import { useAuthStore } from '@/stores/auth'

export const ADAPTIVE_MAX_ROUNDS_KEY = 'ai.gen.adaptive.max-rounds'

/** Live cap as read from the server; null until (and unless) the key lands. */
export const adaptiveMaxRounds = ref<number | null>(null)

let capLoadStarted = false

/** Pull the cap once per page load. Values outside 1..6 are ignored — the server write gate owns the range. */
export async function loadAdaptiveRoundCap(): Promise<void> {
  if (capLoadStarted) return
  if (!useAuthStore().hasPerm('perm:system:system-config')) return
  capLoadStarted = true
  try {
    // Group literal = the tp_sys_config seed contract (\u7cfb\u7edf = the shared "system" group).
    const rows = await listConfigs('\u7cfb\u7edf')
    const raw = Number(rows.find((r) => r.configKey === ADAPTIVE_MAX_ROUNDS_KEY)?.configValue)
    if (Number.isInteger(raw) && raw >= 1 && raw <= 6) adaptiveMaxRounds.value = raw
  } catch {
    // fail-soft: the placeholder stays, the run itself is server-capped anyway.
  }
}

/** Test seam: forget the latch so a fresh mount can re-read the key. */
export function resetAdaptiveRoundCapLoad(): void {
  capLoadStarted = false
  adaptiveMaxRounds.value = null
}
