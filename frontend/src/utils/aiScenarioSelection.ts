/**
 * Stage0 scenario circle-selection helpers for the AI batch generation page.
 *
 * The batch flow gains a draft-enumeration step (server side: the preview
 * ledger tp_ai_scenario_preview, BA batch ): every requirement line runs
 * through the scenario enumeration leg and comes back as a preview row whose
 * scenario list the operator circles over. This module is the single source
 * for that UI contract:
 * - a session grouping id for one preview submission (the preview table
 * references a batch logically without a foreign key, so the circle-
 * selection round uses a client-side group id and the submit itself
 * carries the expanded final payload),
 * - default-all-selected bookkeeping (adjudication 3: P0 lines enumerate
 * counter-examples and boundaries, everything selected unless the
 * operator trims it),
 * - the N→N expansion: exactly one submit item per selected scenario, the
 * requirement original plus a scenario block (title / grounding anchor /
 * kind) so generation becomes a constrained fill-in instead of open
 * writing, with the requirement-point link carried onto every item.
 * Rows enumerated while the expansion switch was off keep the legacy
 * one-item-per-line shape untouched (zero drift); a row whose scenarios are
 * all deselected is honestly dropped — the selection gate decides, we never
 * revive unselected work.
 */
import type { AiBatchItemPayload } from './aiBatchLinkage'
import { runFaultTolerantPass } from './faultTolerantPass'

/** One enumerated scenario of a preview row (wire mirror of ScenarioPreviewItemView). */
export interface ScenarioPreviewItem {
  /** hyphen wire code owned by the enumeration service vocabulary */
  kind: string
  title: string
  anchor?: string | null
  note?: string | null
}

/** One persisted preview row read back for the circle-selection step. */
export interface ScenarioPreviewRow {
  id: number
  batchId?: number | null
  seq: number
  projectId: number
  requirementText: string
  /** 0=P0 1=P1 2=P2 */
  priority: number
  /** K8 switch state at enumeration time (false = legacy shape was kept) */
  expansionEnabled: boolean
  scenarios: ScenarioPreviewItem[]
  residualClaims?: string[]
  roundsUsed: number
  modelCalls: number
  converged: boolean
}

/** Localized labels injected by the view (data side defaults to Chinese business words). */
export interface ScenarioLabels {
  scenarioWord: string
  basisWord: string
  kindWords: Record<string, string>
}

export const DEFAULT_SCENARIO_LABELS: ScenarioLabels = {
  scenarioWord: '场景',
  basisWord: '原文依据',
  kindWords: {
    'main-flow': '主流程',
    equivalence: '等价类',
    'counter-example': '反例',
    boundary: '边界',
    'state-combination': '状态组合',
  },
}

/**
 * Session grouping id for one preview submission. The preview table carries a
 * logical batch reference without a foreign key; tp_ai_batch sequence ids
 * stay small integers, so an epoch-millisecond key cannot realistically
 * collide with them and is monotone within the tab.
 */
export function newPreviewBatchId(): number {
  return Date.now()
}

/** Stable key of one scenario cell in the selection matrix. */
export function scenarioSelectionKey(rowId: number, scenarioIndex: number): string {
  return `${rowId}:${scenarioIndex}`
}

/** One POST body for the stage0 enumeration run of a single filled row. */
export interface PreviewRunStep {
  batchId: number
  seq: number
  projectId: number
  requirementText: string
  /** GeneratedCase convention 0=P0 1=P1 2=P2 */
  priority: number
}

/**
 * Turn the on-screen batch rows into the preview run plan: blank rows drop,
 * the fill order decides seq (0-based, consecutive) and the trimmed original
 * text is what the enumeration anchors on. Priority is resolved per row by
 * the caller (linked requirement point wins, otherwise the P1 middle) so P0
 * lines enumerate counter-examples and boundaries while manual lines stay
 * conservative.
 */
export function buildPreviewRunPlan(
  rows: Array<{ text: string; requirementId?: number }>,
  opts: { batchId: number; projectId: number; priorityOf: (row: { text: string; requirementId?: number }) => number },
): PreviewRunStep[] {
  return rows
    .map((row) => ({ row, text: row.text.trim() }))
    .filter((entry) => entry.text.length > 0)
    .map((entry, seq) => ({
      batchId: opts.batchId,
      seq,
      projectId: opts.projectId,
      requirementText: entry.text,
      priority: opts.priorityOf(entry.row),
    }))
}

/**
 * Per-call read budget for one stage0 enumeration row (ms). The server
 * forwards the enumeration with a 360s read timeout, so a row can
 * legitimately run for tens of seconds; 420s keeps the client strictly
 * above the server budget so a slow-but-legal row answers before the
 * browser aborts. Scoped to this call alone — the global axios default
 * (30s) stays for every other endpoint. Single source: the api mirror and
 * the contract test read this constant.
 */
export const SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS = 420_000

/** One plan row that could not be enumerated (kept for honest partial state). */
export interface PreviewRunFailure {
  seq: number
  message: string
}

/**
 * One settled enumeration row reported while the pass is still running. The
 * submit path enumerates BEFORE the cost-confirm dialog appears, so without
 * this per-row stream the right panel has nothing to paint for the whole
 * blind window; the caller renders these events as a live tail window
 * (progress badge i/N, monotonic counters, plain failure reason).
 */
export interface PreviewStepEvent {
  seq: number
  status: 'success' | 'failed'
  /** wall-clock ms this row spent inside runOne */
  durationMs: number
  /** size of the whole plan, so the caller shows i/N without extra state */
  total: number
  /** plain reason, present only on a failed row */
  message?: string
}

/** Outcome of a fault-tolerant enumeration pass over the whole plan. */
export interface PreviewRunOutcome {
  completed: number
  failures: PreviewRunFailure[]
  /** true when the caller's stop signal cut the pass short */
  stopped: boolean
  /** rows the pass never enumerated because it was stopped */
  remaining: number
}

/**
 * Drive the preview plan row by row with per-row fault tolerance: a failed
 * row (timeout, rejection, provider error) is recorded and the remaining
 * rows keep enumerating — one slow row must never abort a 30-row plan.
 * Failures are returned, never swallowed here; the caller presents the
 * partial state plainly. When `onStepSettled` is given it fires once per row
 * at settle time — before the pass resolves — so the caller can show live
 * progress instead of a spinner for the whole run.
 */
export async function enumeratePreviewPlan(
  steps: PreviewRunStep[],
  runOne: (step: PreviewRunStep) => Promise<unknown>,
  onStepSettled?: (event: PreviewStepEvent) => void,
  concurrency = 1,
  signal?: AbortSignal,
): Promise<PreviewRunOutcome> {
  // The worker pool lives in one shared pass (faultTolerantPass) because the
  // batch retry face needs the same bound and the same stop semantics; this
  // wrapper maps plan rows onto it and keeps the plan's own vocabulary (seq).
  const outcome = await runFaultTolerantPass(
    steps,
    (step) => runOne(step),
    onStepSettled
      ? (event) => onStepSettled({
        seq: steps[event.index].seq,
        status: event.status,
        durationMs: event.durationMs,
        total: event.total,
        message: event.message,
      })
      : undefined,
    concurrency,
    signal,
  )
  // completion order under a wide window is not plan order; callers and the
  // partial-state copy both list failures by row, so map then sort by seq here
  const failures: PreviewRunFailure[] = outcome.failures
    .map((failure) => ({ seq: steps[failure.index].seq, message: failure.message }))
    .sort((a, b) => a.seq - b.seq)
  return {
    completed: outcome.completed,
    failures,
    stopped: outcome.stopped,
    remaining: Math.max(0, steps.length - outcome.completed - outcome.failures.length),
  }
}

/**
 * Enumeration window for one plan: raise the fan-out toward the row count,
 * bounded by the hot ceiling and never below the base width the operator set.
 * Small plans open only as many lanes as they have rows; a big plan caps at
 * the ceiling (the provider-throttling guard). Unreadable inputs degrade to a
 * single lane instead of NaN lanes. The ceiling is lifted to the base width
 * when an older core echoes a smaller one, so a base above the ceiling stays
 * reachable — the page never silently narrows what the operator configured.
 */
export function scenarioPreviewWidth(rowCount: number, baseWidth: number, maxWidth: number): number {
  const base = Number.isFinite(baseWidth) ? Math.max(1, Math.floor(baseWidth)) : 1
  const ceiling = Number.isFinite(maxWidth) ? Math.max(base, Math.floor(maxWidth)) : base
  const rows = Number.isFinite(rowCount) ? Math.max(1, Math.floor(rowCount)) : 1
  return Math.max(1, Math.min(rows, ceiling))
}

/**
 * Re-attach the requirement-point link after the rows are read back: the
 * preview ledger stores the seq the plan submitted, so the link maps preview
 * row id -> requirement point through seq alignment. A preview row without a
 * source row (or a source row without a link) contributes nothing — the
 * server list is the truth and we never invent a link.
 */
export function requirementLinksByRowId(
  rows: Array<{ text?: string; requirementId?: number }>,
  previews: Array<{ id: number; seq: number }>,
): Map<number, number> {
  const links = new Map<number, number>()
  for (const preview of previews) {
    const source = rows[preview.seq]
    if (source !== undefined && source.requirementId !== undefined && source.requirementId !== null) {
      links.set(preview.id, source.requirementId)
    }
  }
  return links
}

/**
 * Fold a mid-run read-back into the matrix already on screen: the server list
 * stays the single truth (its order and its rows win), while a row that just
 * appeared is selected by default — the operator can circle what already
 * landed instead of waiting for the tail row. Ticks the operator made on rows
 * that are still present survive; a tick whose row is absent from the new
 * server list drops with that row (we never invent a selection for a row the
 * ledger no longer carries).
 */
export function mergeStreamedPreviewRows(
  current: ScenarioPreviewRow[],
  incoming: ScenarioPreviewRow[],
  selected: Set<string>,
): { rows: ScenarioPreviewRow[]; selected: Set<string> } {
  const known = new Set(current.map((row) => row.id))
  const allowed = new Set<string>()
  const nextSelected = new Set<string>()
  for (const row of incoming) {
    row.scenarios.forEach((_, index) => allowed.add(scenarioSelectionKey(row.id, index)))
  }
  for (const key of selected) {
    if (allowed.has(key)) nextSelected.add(key)
  }
  for (const row of incoming) {
    if (known.has(row.id)) continue
    row.scenarios.forEach((_, index) => nextSelected.add(scenarioSelectionKey(row.id, index)))
  }
  return { rows: incoming, selected: nextSelected }
}

/** Default circle-selection = every enumerated scenario of every row (adjudication 3). */
export function defaultSelectedKeys(rows: ScenarioPreviewRow[]): Set<string> {
  const keys = new Set<string>()
  for (const row of rows) {
    row.scenarios.forEach((_, index) => keys.add(scenarioSelectionKey(row.id, index)))
  }
  return keys
}

function scenarioBlock(scenario: ScenarioPreviewItem, labels: ScenarioLabels): string {
  const kindWord = labels.kindWords[scenario.kind] ?? scenario.kind
  const parts = [
    `【${labels.scenarioWord}·${kindWord}】${scenario.title}`,
    scenario.anchor ? `【${labels.basisWord}】${scenario.anchor}` : '',
    scenario.note ? `【说明】${scenario.note}` : '',
  ]
  return parts.filter((part) => part.length > 0).join('\n')
}

/**
 * Turn circle-selected preview rows into the final submit items (N→N): one
 * item per selected scenario carrying the requirement original plus the
 * scenario block. Rows enumerated under the switch-off shape, and rows whose
 * list came back empty, fall back to their single legacy item; rows whose
 * scenarios are all deselected contribute nothing.
 */
export function expandSelectedItems(
  rows: ScenarioPreviewRow[],
  selected: Set<string>,
  labels: ScenarioLabels,
  requirementLinks?: Map<number, number>,
): AiBatchItemPayload[] {
  const items: AiBatchItemPayload[] = []
  for (const row of [...rows].sort((a, b) => a.seq - b.seq)) {
    const link = requirementLinks?.get(row.id)
    const legacyOnly = !row.expansionEnabled || row.scenarios.length === 0
    if (legacyOnly) {
      items.push({
        text: row.requirementText,
        ...(link !== undefined && link !== null ? { requirementId: link } : {}),
      })
      continue
    }
    row.scenarios.forEach((scenario, index) => {
      if (!selected.has(scenarioSelectionKey(row.id, index))) {
        return
      }
      items.push({
        text: `${row.requirementText}\n${scenarioBlock(scenario, labels)}`,
        ...(link !== undefined && link !== null ? { requirementId: link } : {}),
      })
    })
  }
  return items
}
