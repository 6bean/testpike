import type { RunSetClosureView } from '@/api/apiTest'

/**
 * One-click "run with predecessors" gate (pure rules, shared by the view and
 * its contract test).
 *
 * The dependency graph is core's single source; the page only decides how the
 * one-click presents itself:
 * - open keys (no earlier producer, no pool value) make the button honestly
 *   disabled — launching would send the literal placeholder;
 * - a positive extra count is shown on the button so "one click" never hides
 *   how many interfaces ride along;
 * - no closure computed yet keeps the button enabled but neutral (the click
 *   recomputes fresh, so a stale hint never blocks a valid run).
 */
export interface ClosureRunGate {
  /** Referenced keys with no source — the honest reason to stay disabled. */
  missingKeys: string[]
  /** Additional interfaces the one-click will run (0 = solo). */
  extraRuns: number
  /** True when the closure proves the launch cannot be satisfied. */
  blocked: boolean
}

export function closureRunGate(closure: RunSetClosureView | null): ClosureRunGate {
  const missingKeys = closure?.missingKeys ?? []
  return {
    missingKeys,
    extraRuns: closure?.extraRuns ?? 0,
    blocked: missingKeys.length > 0,
  }
}
