/**
 * Kill-rate read-face contract (assertion-validity probe aggregation).
 *
 * The admin bridge GET /executors/assert-perturb-summaries returns rows only
 * for probed cases. Both display faces (case detail quality block, coverage
 * matrix column headers) must consume ONE formatter so an unprobed case can
 * never render as "0%" — absence of evidence is an empty state, not a score.
 * Pins: batch read face short-circuits on an empty selection (zero outbound
 * calls), locale keys stay non-orphan behind the translation seam.
 */
import { describe, expect, it } from 'vitest'
import { formatKillRate } from '@/api/executor'
import executorApiRaw from '@/api/executor?raw'
import caseDetailViewRaw from '@/views/case/CaseDetailView.vue?raw'
import coverageMatrixRaw from '@/views/coverage/CoverageMatrixView.vue?raw'
import zhLocaleRaw from '@/utils/locales/zh-CN?raw'
import enLocaleRaw from '@/utils/locales/en-US?raw'

describe('kill-rate formatter single source', () => {
  it('renders a percent string only for a derived rate', () => {
    expect(formatKillRate(0.834)).toBe('83%')
    expect(formatKillRate(0)).toBe('0%')
    expect(formatKillRate(1)).toBe('100%')
  })

  it('keeps the unprobed state empty (null), never 0%', () => {
    expect(formatKillRate(null)).toBeNull()
    expect(formatKillRate(undefined)).toBeNull()
  })
})

describe('batch read face', () => {
  it('mirrors the admin endpoint with a comma-joined case id list', () => {
    expect(executorApiRaw).toContain('/executors/assert-perturb-summaries')
    expect(executorApiRaw).toContain("caseIds: caseIds.join(',')")
  })

  it('short-circuits an empty selection without an outbound call', () => {
    expect(executorApiRaw).toMatch(/if \(!caseIds\.length\) return/)
  })
})

describe('case detail quality block', () => {
  it('renders the kill-rate block with the honest unprobed anchor', () => {
    expect(caseDetailViewRaw).toContain('case-assert-quality')
    expect(caseDetailViewRaw).toContain('case-assert-killrate')
    expect(caseDetailViewRaw).toContain('case-assert-unprobed')
    expect(caseDetailViewRaw).toContain('formatKillRate')
    expect(caseDetailViewRaw).toContain('loadAssertSummary')
  })
})

describe('coverage matrix column headers', () => {
  it('shows one kill-rate badge per case column via the shared formatter', () => {
    expect(coverageMatrixRaw).toContain('matrix-killrate')
    expect(coverageMatrixRaw).toContain('fetchAssertPerturbSummaries')
    expect(coverageMatrixRaw).toContain('formatKillRate')
  })
})

describe('locale seam', () => {
  it('carries the quality section keys in both languages', () => {
    for (const raw of [zhLocaleRaw, enLocaleRaw]) {
      expect(raw).toContain('assertQualitySection')
      expect(raw).toContain('assertKillRate')
      expect(raw).toContain('assertUnprobed')
      expect(raw).toContain('matrixKillRateUnprobed')
    }
  })
})
