/**
 * Case-detail repair panel contract: the panel renders the repair question
 * card through the one shared component and the one shared folding utility,
 * submits through the admin answer door, and re-reads both the record list and
 * the process stream afterwards — the operator never has to refresh.
 *
 * Source-level assertions only: the wiring is what regresses first (a card
 * rendered from a second parser, a submit that forgets the silent re-read, a
 * poll timer that outlives the page). Behaviour is covered by the real-browser
 * journey on the case detail page.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')

const apiSource = read('src/api/scriptRepair.ts')
const viewSource = read('src/views/case/CaseDetailView.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')

describe('repair question card wiring on the case detail face', () => {
  it('exposes the case-scoped process window and the answer door in the api mirror', () => {
    expect(apiSource).toMatch(/export function listRepairProcessEvents\(/)
    expect(apiSource).toContain('/script-repairs/cases/${caseId}/process-events')
    expect(apiSource).toContain("method: 'get'")
    expect(apiSource).toMatch(/export function answerScriptRepair\(/)
    expect(apiSource).toContain("url: '/script-repairs/answer'")
    expect(apiSource).toContain('data: { caseId, answer }')
  })

  it('renders the shared card from the shared folding utility, not a second parser', () => {
    expect(viewSource).toContain("import ChatClarifyCard from '@/components/ChatClarifyCard.vue'")
    expect(viewSource).toContain("import { latestClarifyAsk } from '@/utils/clarifyAsk'")
    expect(viewSource).toContain('latestClarifyAsk(repairEvents.value)')
    expect(viewSource).toContain('data-test="case-repair-ask-card"')
    expect(viewSource).toContain(':card="repairAskCard"')
    expect(viewSource).toContain('@answer="answerRepairAsk"')
    // The frame body is the shared utility's business: this face must not
    // parse the ask kind itself.
    expect(viewSource).not.toContain('clarify-ask')
  })

  it('submits through the answer door and silently re-reads both sources', () => {
    const handler = viewSource.slice(
      viewSource.indexOf('async function answerRepairAsk'),
      viewSource.indexOf('const baselineList'),
    )
    expect(handler).toContain('await answerScriptRepair(caseId, option)')
    expect(handler).toContain('await Promise.all([loadRepairRecords(), loadRepairEvents()])')
    expect(handler).toContain("t('caseDetail.repairAnswerFailed')")
  })

  it('stops the poll timer with the page and starts it only after the first read', () => {
    expect(viewSource).toContain('stopRepairTail()')
    const unmountBlock = viewSource.slice(
      viewSource.indexOf('onBeforeUnmount(() => {'),
      viewSource.indexOf('})', viewSource.indexOf('onBeforeUnmount(() => {')),
    )
    expect(unmountBlock).toContain('stopRepairTail()')
    const loadScript = viewSource.slice(
      viewSource.indexOf('async function loadScript()'),
      viewSource.indexOf('async function regenScript'),
    )
    expect(loadScript).toContain('loadRepairEvents().then(')
    expect(loadScript).toContain('startRepairTail()')
  })

  it('carries the submission failure in both languages with the recovery entry', () => {
    expect(zhSource).toContain('repairAnswerFailed:')
    expect(zhSource).toContain('「AI 修复记录」')
    expect(enSource).toContain('repairAnswerFailed:')
    expect(enSource).toContain('AI repair records')
  })
})
