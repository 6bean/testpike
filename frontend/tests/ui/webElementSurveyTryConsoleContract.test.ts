/**
 * Survey dialog test-console contract (ZB batch): the dialog's "Test" door must
 * consume the shared tail base and the shared drawer, the api layer must mirror
 * the core read/write doors verbatim, and both locale tracks must carry the
 * same key set. Static guards only — the live journey lives in
 * tests/e2e/test_web_element_survey_test_console.py.
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zh from '@/utils/locales/zh-CN'
import en from '@/utils/locales/en-US'

const here = dirname(fileURLToPath(import.meta.url))
const read = (rel: string): string => readFileSync(resolve(here, rel), 'utf-8')

const view = read('../../src/views/webelement/WebElementLedgerView.vue')
const api = read('../../src/api/webElements.ts')
const coreController = read(
  '../../../core/src/main/java/com/sixbean/testpike/core/webelement/api/controller/WebElementInternalController.java'
)
const coreRun = read(
  '../../../core/src/main/java/com/sixbean/testpike/core/webelement/domain/component/SurveyTryRun.java'
)

describe('survey dialog test console wiring', () => {
  it('offers the test door and renders the process window inside the dialog', () => {
    expect(view).toContain('data-test="ledger-survey-test"')
    expect(view).toContain('data-test="ledger-survey-try-console"')
    expect(view).toContain(':events="tryEvents"')
    expect(view).toContain(':list-height="200"')
    expect(view).toContain(':doors="tryDoors"')
    // one drawer component, no second renderer
    expect(view.match(/<TaskTailDrawer/g)?.length ?? 0).toBeGreaterThanOrEqual(1)
    expect(view).toContain("import TaskTailDrawer from '@/components/TaskTailDrawer.vue'")
  })

  it('opens the console before the round trip and stops on the terminal frame only', () => {
    const start = view.indexOf('async function testSurvey()')
    expect(start).toBeGreaterThan(0)
    const body = view.slice(start, start + 1200)
    expect(body).toContain('tryBeginPending()')
    expect(body).toContain('tryWebElementSurvey(payload)')
    expect(body).toContain('tryOpenRun({ runToken: ack.runToken })')
    expect(view).toContain("terminal: (row) => row.level === 'terminal'")
  })

  it('keeps the dispatch and the test on one form reading', () => {
    expect(view).toContain('function readSurveyPayload()')
    expect(view.match(/readSurveyPayload\(\)/g)?.length ?? 0).toBeGreaterThanOrEqual(2)
  })

  it('replays history in the same console and flags changed parameters', () => {
    expect(view).toContain('data-test="ledger-survey-try-history"')
    expect(view).toContain('data-test="ledger-survey-try-history-open"')
    expect(view).toContain('data-test="ledger-survey-try-dirty"')
    expect(view).toContain('tryReadSnapshot(runToken)')
    expect(view).toContain('tryNoteReplayExpiry')
  })
})

describe('api mirrors the backend doors', () => {
  it('exposes the try door and the three read doors', () => {
    expect(api).toContain("url: '/web-elements/survey/try'")
    expect(api).toContain('/web-elements/survey/try/${encodeURIComponent(runToken)}/process-events')
    expect(api).toContain("url: '/web-elements/survey/try-runs'")
    expect(api).toContain('/reveal')
    expect(api).toContain('/full')
  })

  it('the core controller serves exactly those paths', () => {
    expect(coreController).toContain('@PostMapping("/survey/try")')
    expect(coreController).toContain('@GetMapping("/survey/try/{runToken}/process-events")')
    expect(coreController).toContain('@GetMapping("/survey/try-runs")')
    expect(coreController).toContain('@GetMapping("/survey/try/events/{eventId}/reveal")')
    expect(coreController).toContain('@GetMapping("/survey/try/events/{eventId}/full")')
  })

  it('the test face writes its own ledger kind and always closes with a terminal frame', () => {
    expect(coreRun).toContain('public static final String JOB_KIND = "web-element-survey-try"')
    expect(coreRun).toContain('events.terminal(')
    expect(coreRun).toContain('probe.probeOn(JOB_KIND')
  })
})

describe('locale tracks stay in step', () => {
  const pick = (obj: Record<string, unknown>): string[] => {
    const survey = (obj as { webElement: { survey: Record<string, unknown> } }).webElement.survey
    return Object.keys(survey).filter((key) => key.startsWith('try') || key === 'test').sort()
  }

  it('zh and en carry the same test-console keys', () => {
    const zhKeys = pick(zh as unknown as Record<string, unknown>)
    const enKeys = pick(en as unknown as Record<string, unknown>)
    expect(zhKeys.length).toBeGreaterThanOrEqual(9)
    expect(enKeys).toEqual(zhKeys)
  })
})
