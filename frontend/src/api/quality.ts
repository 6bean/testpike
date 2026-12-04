import { request } from './request'

/**
 * One pipeline quality account row as the admin read-only door serves it.
 * The row carries numbers plus the ledger it was read from; every screen
 * sentence is mapped locally from `metric` / `state` in the language files.
 */
export interface QualityPipelineAccount {
  metric: string
  value: number | null
  numerator: number | null
  denominator: number | null
  sampleSize: number | null
  /** one of percent | count | currency | millis */
  unit: string
  /** machine word from the producing service: OK | NO_DATA | AWAITING_SOURCE */
  state: string
  source: string
}

export interface QualityPipelineOverview {
  /** answered scope; null means the whole platform */
  projectId: number | null
  /** billing month used by the cost and latency accounts (ISO yyyy-MM) */
  month: string
  /** every quality account row, always all of them, in stable order */
  accounts: QualityPipelineAccount[]
}

export function getQualityPipeline(month?: string | null, projectId?: number | null) {
  return request<QualityPipelineOverview>({
    url: '/quality/pipeline',
    method: 'get',
    params: { month: month || undefined, projectId: projectId ?? undefined },
  })
}

/** One month bucket of one account series; a month without rows keeps a null value. */
export interface QualityTrendPoint {
  month: string
  metric: string
  value: number | null
  numerator: number | null
  denominator: number | null
  sampleSize: number | null
  /** one of percent | count | currency | millis */
  unit: string
}

/** One alert row; the verdict machine word is OK | BREACH | NO_DATA. */
export interface QualityAlertEntry {
  metric: string
  floorKey: string
  floorValue: number | null
  actual: number | null
  state: string
  source: string
}

export interface QualityInsightOverview {
  /** month buckets answered after clamping */
  months: number
  /** newest bucket of the window (ISO yyyy-MM) */
  toMonth: string
  trend: QualityTrendPoint[]
  alerts: QualityAlertEntry[]
}

/**
 * Trend series plus current alert rows of the quality accounts. The read
 * follows the latest months window, not the billing-month picker; every
 * number still comes from the producing ledgers, nothing is judged here.
 */
export function getQualityInsight(months = 6, projectId?: number | null) {
  return request<QualityInsightOverview>({
    url: '/quality/insight',
    method: 'get',
    params: { months, projectId: projectId ?? undefined },
  })
}
