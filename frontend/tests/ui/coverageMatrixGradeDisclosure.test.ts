/**
 * Evidence-grade disclosure contract on the coverage matrix (read face).
 *
 * The matrix payload carries one grade per case column plus a fixed 0..3
 * bucket vector computed over exactly the filtered column set. Pins:
 * the view consumes the single-source label/type maps from '@/api/case'
 * (never re-derives a grade word), the api mirror carries the payload
 * fields unchanged, both locales ship the two new keys, and the grade
 * vocabulary stays defined exactly once across the frontend.
 */
import { describe, expect, it } from 'vitest'
import coverageApiRaw from '@/api/coverage?raw'
import coverageMatrixRaw from '@/views/coverage/CoverageMatrixView.vue?raw'
import caseApiRaw from '@/api/case?raw'
import zhLocaleRaw from '@/utils/locales/zh-CN?raw'
import enLocaleRaw from '@/utils/locales/en-US?raw'

describe('coverage matrix grade payload mirror', () => {
  it('mirrors evidenceGrade on the case column and gradeDistribution on the view', () => {
    expect(coverageApiRaw).toMatch(/interface MatrixCaseColumn[\s\S]*?evidenceGrade: number[\s\S]*?\}/)
    expect(coverageApiRaw).toMatch(/interface EvidenceGradeCount \{\s*grade: number\s*caseCount: number\s*\}/)
    expect(coverageApiRaw).toMatch(/interface CoverageMatrixView[\s\S]*?gradeDistribution: EvidenceGradeCount\[\]/)
  })
})

describe('coverage matrix grade disclosure faces', () => {
  it('renders one grade badge per case column header', () => {
    expect(coverageMatrixRaw).toContain('matrix-grade-badge')
    expect(coverageMatrixRaw).toContain('EVIDENCE_GRADE_LABEL[col.evidenceGrade]')
    expect(coverageMatrixRaw).toContain('EVIDENCE_GRADE_TYPE[col.evidenceGrade]')
  })

  it('renders the fixed 0..3 distribution strip from the payload vector', () => {
    expect(coverageMatrixRaw).toContain('matrix-grade-distribution')
    expect(coverageMatrixRaw).toContain('chip-prefix="matrix-grade-chip"')
    expect(coverageMatrixRaw).toContain('g.caseCount')
  })

  it('never re-derives grade wording locally (single source seam)', () => {
    expect(coverageMatrixRaw).toMatch(/import \{ EVIDENCE_GRADE_LABEL, EVIDENCE_GRADE_TYPE \} from '@\/api\/case'/)
    // The view must not hand-write any of the four grade nouns.
    for (const word of ['平台复证', '站外自报', '有证据包', '无证据']) {
      expect(coverageMatrixRaw).not.toContain(word)
    }
  })
})

describe('grade vocabulary stays defined exactly once', () => {
  it('case.ts owns the 0..3 label/type maps the matrix consumes', () => {
    expect(caseApiRaw).toContain('export const EVIDENCE_GRADE_LABEL')
    expect(caseApiRaw).toContain('export const EVIDENCE_GRADE_TYPE')
    expect(caseApiRaw).toContain('export const EVIDENCE_GRADE_VALUES = [0, 1, 2, 3]')
  })
})

describe('locale keys behind the disclosure', () => {
  it('zh and en both carry the two matrix grade keys', () => {
    expect(zhLocaleRaw).toContain('gradeDistTitle')
    expect(zhLocaleRaw).toContain('gradeBadgeHint')
    expect(enLocaleRaw).toContain('gradeDistTitle')
    expect(enLocaleRaw).toContain('gradeBadgeHint')
  })
})
