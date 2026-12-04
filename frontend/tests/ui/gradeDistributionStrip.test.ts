/**
 * Shared evidence-grade strip component contract (single-source face).
 *
 * Both the coverage matrix and the test-report drawer used to inline the same
 * grade-distribution markup; this pack extracted it. Pins for the extraction:
 * the component is the only grade-strip implementation (views must consume it,
 * never re-inline el-tag grade loops), bucket wording/color still comes only
 * from the '@/api/case' maps, the null-grade legacy fallback survives intact,
 * and each caller keeps its own data-test ids so the live spectra pin the same
 * attributes as before the swap.
 */
import { describe, expect, it } from 'vitest'
import stripRaw from '@/components/GradeDistributionStrip.vue?raw'
import coverageMatrixRaw from '@/views/coverage/CoverageMatrixView.vue?raw'
import reportListRaw from '@/views/report/TestReportListView.vue?raw'

describe('grade strip component is the single implementation', () => {
  it('names buckets only through the single-source maps from @/api/case', () => {
    expect(stripRaw).toMatch(/import \{ EVIDENCE_GRADE_LABEL, EVIDENCE_GRADE_TYPE \} from '@\/api\/case'/)
    expect(stripRaw).toContain('EVIDENCE_GRADE_LABEL[g.grade]')
    expect(stripRaw).toContain('EVIDENCE_GRADE_TYPE[g.grade]')
  })

  it('never hand-writes any of the four grade nouns', () => {
    for (const word of ['平台复证', '站外自报', '有证据包', '无证据']) {
      expect(stripRaw).not.toContain(word)
    }
  })

  it('keeps the legacy fallback: null-grade rows render stored label with a legacy chip id', () => {
    expect(stripRaw).toContain("g.grade == null ? 'info'")
    expect(stripRaw).toContain('if (g.grade == null) return g.label')
    expect(stripRaw).toContain("${chipPrefix}-${g.grade ?? 'legacy'}")
    expect(stripRaw).toContain('g.label ?? String(g.count)')
  })

  it('takes caller-owned test ids so both live spectra anchors are preserved', () => {
    expect(stripRaw).toContain(':data-test="testId"')
    expect(stripRaw).toContain(':data-test="`${chipPrefix}-${g.grade ?? \'legacy\'}`"')
  })
})

describe('both faces consume the shared component instead of inlining', () => {
  it('coverage matrix passes the mapped payload vector', () => {
    expect(coverageMatrixRaw).toContain("import GradeDistributionStrip from '@/components/GradeDistributionStrip.vue'")
    expect(coverageMatrixRaw).toContain('<GradeDistributionStrip')
    expect(coverageMatrixRaw).toContain('test-id="matrix-grade-distribution"')
    expect(coverageMatrixRaw).toContain('chip-prefix="matrix-grade-chip"')
    expect(coverageMatrixRaw).toContain('g.caseCount')
    // The old inline loop must be gone (no duplicated strip implementation).
    expect(coverageMatrixRaw).not.toContain('matrix-grade-chip-${g.grade}')
  })

  it('test report drawer passes the stored buckets straight through', () => {
    expect(reportListRaw).toContain("import GradeDistributionStrip from '@/components/GradeDistributionStrip.vue'")
    expect(reportListRaw).toContain('<GradeDistributionStrip')
    expect(reportListRaw).toContain('test-id="report-grade-distribution"')
    expect(reportListRaw).toContain('chip-prefix="report-grade-chip"')
    expect(reportListRaw).toContain(':items="detail.byEvidenceGrade"')
    expect(reportListRaw).not.toContain('g.grade == null ? g.label')
    // Grade wording is no longer re-derived in the view at all.
    expect(reportListRaw).not.toMatch(/import \{ EVIDENCE_GRADE_LABEL/)
    for (const word of ['平台复证', '站外自报', '有证据包', '无证据']) {
      expect(reportListRaw).not.toContain(word)
    }
  })
})
