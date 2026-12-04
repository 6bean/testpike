/**
 * Workbench rail width preference ( stage 2, ruling = docs/change-eval/
 * drag range 280..480).
 * - Mirrors useSidebarPrefs discipline: single source constants, per-user
 * localStorage bucket (personal preference never touches K8 governance keys),
 * defensive read (bad/missing values fall back to default).
 * - Shape differs from the global sidebar (different default/min/max and key
 * namespace), so it is its own file instead of widening the sidebar piece.
 */

export const RAIL_DEFAULT_WIDTH = 360
export const RAIL_MIN_WIDTH = 280
export const RAIL_MAX_WIDTH = 480

const RAIL_WIDTH_KEY = 'tp_apitest_rail_width'
const ANON_BUCKET = 'anon'

export function clampRailWidth(raw: number): number {
  if (!Number.isFinite(raw)) return RAIL_DEFAULT_WIDTH
  return Math.min(RAIL_MAX_WIDTH, Math.max(RAIL_MIN_WIDTH, Math.round(raw)))
}

/** Read the persisted rail width; anything unreadable returns the default. */
export function readRailWidth(userId: number | string | null | undefined): number {
  const raw = localStorage.getItem(`${RAIL_WIDTH_KEY}:${userId ?? ANON_BUCKET}`)
  if (raw === null) return RAIL_DEFAULT_WIDTH
  return clampRailWidth(Number(raw))
}

export function writeRailWidth(userId: number | string | null | undefined, width: number): void {
  localStorage.setItem(`${RAIL_WIDTH_KEY}:${userId ?? ANON_BUCKET}`, String(clampRailWidth(width)))
}

/**
 * Results panel share of the workbench width (percent). The panel opens at
 * four tenths of the bench; the drag range keeps the editor usable on a
 * desktop and the same per-user bucketing applies as the rail width.
 */
export const RESULT_PANEL_DEFAULT_PCT = 40
export const RESULT_PANEL_MIN_PCT = 28
export const RESULT_PANEL_MAX_PCT = 55

const RESULT_PANEL_KEY = 'tp_apitest_result_panel_pct'

export function clampResultPanelPct(raw: number): number {
  if (!Number.isFinite(raw)) return RESULT_PANEL_DEFAULT_PCT
  return Math.min(RESULT_PANEL_MAX_PCT, Math.max(RESULT_PANEL_MIN_PCT, Math.round(raw)))
}

export function readResultPanelPct(userId: number | string | null | undefined): number {
  const raw = localStorage.getItem(`${RESULT_PANEL_KEY}:${userId ?? ANON_BUCKET}`)
  if (raw === null) return RESULT_PANEL_DEFAULT_PCT
  return clampResultPanelPct(Number(raw))
}

export function writeResultPanelPct(userId: number | string | null | undefined, pct: number): void {
  localStorage.setItem(`${RESULT_PANEL_KEY}:${userId ?? ANON_BUCKET}`, String(clampResultPanelPct(pct)))
}
