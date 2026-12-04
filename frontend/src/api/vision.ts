import { request } from './request'

/**
 * Client mirror of the admin vision ledger bridge (/api/v1/vision/**).
 * The ledger is written by ai-service only; this facade lists booked runs,
 * reads one row for the drawer expansion, and answers a re-run request with
 * either the existing door to walk or the reason key that says why the face
 * has no door. No judgement is made here — status, reason keys and counts are
 * read as the server reports them.
 */

/** One registry row: what a vision face analyses and how it can be re-run. */
export interface VisionFeatureView {
  feature: string
  targetType: string
  /** prompt template family the face reads */
  promptFamily: string
  rerunnable: boolean
  /** dispatch = walks an existing door, none = no door today */
  rerunMode: 'dispatch' | 'none'
  /** door token when re-runnable, reason key otherwise */
  doorOrReasonKey: string
}

/** One booked run row. */
export interface VisionRunView {
  id: number
  feature: string
  targetType: string
  targetId: string
  inputDigest: string
  promptVersion: string
  model: string
  status: 'running' | 'succeeded' | 'failed' | 'refused'
  /** structured answer, null until the run seals */
  outputJson: string | null
  errorKey: string | null
  errorText: string | null
  promptTokens: number | null
  completionTokens: number | null
  durationMs: number | null
  createdAt: string
  finishedAt: string | null
}

/** Answer to a re-run request: an existing door or a reason key. */
export interface VisionRerunReceiptView {
  outcome: string
  runId: number
  feature: string
  targetType: string
  targetId: string
  door: string | null
  reasonKey: string | null
  params: Record<string, string> | null
}

/** Registry rows of the seven vision faces (drawer filter options). */
export function listVisionFeatures(): Promise<VisionFeatureView[]> {
  return request<VisionFeatureView[]>({ url: '/vision/features', method: 'get' })
}

/** Ledger rows newest first, optionally narrowed by face and business target. */
export function listVisionRuns(params: {
  feature?: string | null
  targetType?: string | null
  targetId?: string | null
  limit?: number
}): Promise<VisionRunView[]> {
  return request<VisionRunView[]>({ url: '/vision/runs', method: 'get', params })
}

/** One ledger row (drawer row expansion: output text, tokens, failure reason). */
export function getVisionRun(runId: number): Promise<VisionRunView> {
  return request<VisionRunView>({ url: `/vision/runs/${runId}`, method: 'get' })
}

/** Ask how this row can be re-run; the answer names a door or a reason key. */
export function rerunVisionRun(runId: number): Promise<VisionRerunReceiptView> {
  return request<VisionRerunReceiptView>({ url: `/vision/runs/${runId}/rerun`, method: 'post' })
}
