/**
 * R67 retention exit wiring for the two faces that only owned the honest
 * empty state: the case-detail repair panel and the single-task AI
 * generation surface. Both must consume the shared replayExpiryVerdict
 * formula (no second expiry derivation) and render the one retention
 * sentence key runHistory.tailExpired, which names the parameter and the
 * settings entry (R63 three elements).
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { replayExpiryVerdict } from '@/composables/useTestRunTail'

const here = dirname(fileURLToPath(import.meta.url))

function read(rel: string): string {
  return readFileSync(resolve(here, rel), 'utf8')
}

const caseView = read('../../src/views/case/CaseDetailView.vue')
const genView = read('../../src/views/ai/AiGenerateView.vue')
const ledger = read('../../../docs/async_tail_revisit_ledger.json')

describe('R67 保留期指针接线（修复面板与单任务尾面）', () => {
  it('两个面都消费共享判定公式而不是自写过期判断', () => {
    expect(caseView).toContain("import { replayExpiryVerdict } from '@/composables/useTestRunTail'")
    expect(genView).toContain("import { replayExpiryVerdict } from '@/composables/useTestRunTail'")
    expect(caseView).toContain('replayExpiryVerdict(repairEvents.value.length, repairTotal.value)')
    expect(genView).toContain('replayExpiryVerdict(rows.length, 1)')
  })

  it('修复面板用修复记录作历史证据，帧窗空才上指针', () => {
    const idx = caseView.indexOf('async function assessRepairTailExpiry')
    expect(idx).toBeGreaterThan(-1)
    const body = caseView.slice(idx, caseView.indexOf('}', caseView.indexOf('replayExpiryVerdict', idx)))
    expect(body).toContain('repairEvents.value.length > 0')
    expect(body).toContain('repairTotal.value <= 0')
    expect(caseView).toContain('data-test="case-repair-tail-expired"')
  })

  it('单任务尾面在任务落定且账本空时上指针，运行中不误报', () => {
    const idx = genView.indexOf('async function assessSingleTailExpiry')
    expect(idx).toBeGreaterThan(-1)
    const body = genView.slice(idx, genView.indexOf('watch(', idx))
    expect(body).toContain('current.status !== 3')
    expect(body).toContain('singleTailEvents.value.length > 0')
    expect(genView).toContain('data-test="ai-gen-single-tail-expired"')
  })

  it('两面指针文案取共享键（点名参数与设置入口），且键在双语资源在位', () => {
    expect(caseView).toContain("t('runHistory.tailExpired', { param: 'ai.stream.event-retention-days' })")
    expect(genView).toContain("t('runHistory.tailExpired', { param: 'ai.stream.event-retention-days' })")
    const zh = read('../../src/utils/locales/zh-CN.ts')
    const en = read('../../src/utils/locales/en-US.ts')
    expect(zh).toContain('tailExpired:')
    expect(en).toContain('tailExpired:')
  })

  it('账本不再把两行留作未知缺口的空承诺', () => {
    expect(ledger).toContain('"id": "script-repair-steps"')
    expect(ledger).toContain('"id": "adaptive-round-trail"')
  })

  it('共享公式语义固定：窗口空且历史有帧即过期', () => {
    expect(replayExpiryVerdict(0, 3)).toBe(true)
    expect(replayExpiryVerdict(2, 3)).toBe(false)
    expect(replayExpiryVerdict(0, 0)).toBe(false)
    expect(replayExpiryVerdict(0, undefined)).toBe(false)
  })
})
