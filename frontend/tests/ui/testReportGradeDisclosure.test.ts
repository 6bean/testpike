/**
 * Evidence-grade disclosure contract on the test report (delivery face).
 *
 * The report detail payload carries one bucket per evidence grade over
 * exactly the cases the report counts. Pins: the api mirror carries the
 * numeric axis unchanged (nullable, so pre-axis snapshots replay honestly),
 * the view names buckets only through the shared label/type maps from
 * '@/api/case' and falls back to the stored wording when the axis is null,
 * the strip title reuses the existing coverage key instead of minting a new
 * grade noun, and no grade word is ever hand-written in the view.
 */
import { describe, expect, it } from 'vitest'
import reportApiRaw from '@/api/testReport?raw'
import reportListRaw from '@/views/report/TestReportListView.vue?raw'
import stripRaw from '@/components/GradeDistributionStrip.vue?raw'
import zhLocaleRaw from '@/utils/locales/zh-CN?raw'
import enLocaleRaw from '@/utils/locales/en-US?raw'

describe('report grade payload mirror', () => {
  it('carries byEvidenceGrade with the nullable numeric axis', () => {
    expect(reportApiRaw).toMatch(/byEvidenceGrade: \{ label: string; count: number; grade: number \| null \}\[\]/)
  })
})

describe('report grade disclosure face', () => {
  it('renders the distribution strip inside the detail drawer via the shared component', () => {
    expect(reportListRaw).toContain('report-grade-distribution')
    expect(reportListRaw).toContain('detail.byEvidenceGrade')
    expect(reportListRaw).toContain('chip-prefix="report-grade-chip"')
    expect(reportListRaw).toContain(':items="detail.byEvidenceGrade"')
  })

  it('delegates bucket naming to the shared strip (single source, no re-derivation)', () => {
    // The view no longer maps grades itself; the shared component owns that.
    expect(reportListRaw).not.toMatch(/import \{ EVIDENCE_GRADE_LABEL/)
    // The view must not hand-write any of the four grade nouns.
    for (const word of ['平台复证', '站外自报', '有证据包', '无证据']) {
      expect(reportListRaw).not.toContain(word)
    }
  })

  it('keeps the legacy fallback in the shared strip: axis-less rows show stored label', () => {
    expect(stripRaw).toContain('if (g.grade == null) return g.label')
    expect(stripRaw).toContain("g.grade == null ? 'info'")
  })

  it('reuses the shared strip title key instead of minting a new grade word', () => {
    expect(reportListRaw).toContain("t('coverageMatrix.gradeDistTitle')")
    expect(zhLocaleRaw).toContain('gradeDistTitle')
    expect(enLocaleRaw).toContain('gradeDistTitle')
  })
})
