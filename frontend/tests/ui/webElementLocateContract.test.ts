/**
 * Locate test contract (element library "Test anchors"): the page must dispatch
 * through the admin door with the editor's draft rows, follow the run's own
 * process window through the shared tail base (R62), and show a per-anchor
 * result card whose miss rows carry the fix sentence (R63). The card reads the
 * run record — one structured report, no second event channel.
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { isLocateEndRow } from '@/api/webElements'
import { locateSettleState, parseLocateReport } from '@/utils/locateResult'
import type { ExecTask } from '@/api/executor'

const here = dirname(fileURLToPath(import.meta.url))
const viewPath = resolve(here, '../../src/views/webelement/WebElementLedgerView.vue')
const apiPath = resolve(here, '../../src/api/webElements.ts')

function taskWithTimeline(timeline: unknown): ExecTask {
  return {
    id: 91,
    projectId: 3,
    caseId: 0,
    status: 3,
    stepsTimeline: typeof timeline === 'string' ? timeline : JSON.stringify(timeline),
  }
}

describe('parseLocateReport reads the per-anchor report from the run record', () => {
  it('claims the step carrying an anchors array and keeps every row field', () => {
    const report = parseLocateReport(taskWithTimeline([
      { step: 0, detail: '{"url":"http://a"}' },
      {
        step: 1,
        detail: JSON.stringify({
          viewport: { width: 1280, height: 800 },
          anchors: [
            { type: 'css', value: '#login', hit: true, candidates: 1, elapsedMs: 12, reason: '' },
            { type: 'text', value: 'Sign in', hit: false, candidates: 0, elapsedMs: 8, reason: 'anchor_not_found' },
          ],
          firstHitIndex: 0,
          dropped: 2,
          hitCount: 1,
        }),
      },
    ]))
    expect(report.rows).toHaveLength(2)
    expect(report.rows[0]).toMatchObject({ type: 'css', value: '#login', hit: true, candidates: 1, elapsedMs: 12 })
    expect(report.rows[1]).toMatchObject({ hit: false, elapsedMs: 8, reason: 'anchor_not_found' })
    expect(report.dropped).toBe(2)
  })

  it('answers an empty report when the timeline is missing or unreadable', () => {
    expect(parseLocateReport(taskWithTimeline([])).rows).toEqual([])
    expect(parseLocateReport(taskWithTimeline('not-json')).rows).toEqual([])
    expect(parseLocateReport(null).rows).toEqual([])
  })
})

describe('isLocateEndRow seals on the terminal and the error frame', () => {
  it('terminal and error end the follow; step frames keep it open', () => {
    expect(isLocateEndRow({ level: 'terminal' })).toBe(true)
    expect(isLocateEndRow({ level: 'error' })).toBe(true)
    expect(isLocateEndRow({ level: 'step' })).toBe(false)
  })
})

describe('locateSettleState reads the settled tail', () => {
  it('an error frame ends without a report, a terminal frame seals the run', () => {
    expect(locateSettleState([{ level: 'step' }, { level: 'error' }])).toBe('error')
    expect(locateSettleState([{ level: 'step' }, { level: 'terminal' }])).toBe('sealed')
  })

  it('a follow that stopped without either frame leaves the run open', () => {
    expect(locateSettleState([])).toBe('open')
    expect(locateSettleState([{ level: 'step' }, { level: 'step' }])).toBe('open')
  })
})

describe('page wiring: button, result card, tail window, read doors', () => {
  const view = readFileSync(viewPath, 'utf-8')
  const api = readFileSync(apiPath, 'utf-8')

  it('the editor carries the test button and the page address field', () => {
    expect(view).toContain('data-test="ledger-locate-test"')
    expect(view).toContain("t('webElement.locate.testButton')")
    expect(view).toContain('data-test="ledger-locate-url"')
  })

  it('the result card shows hit, elapsed and the untried count', () => {
    expect(view).toContain('data-test="ledger-locate-card"')
    expect(view).toContain('data-test="ledger-locate-row"')
    expect(view).toContain("t('webElement.locate.elapsed'")
    expect(view).toContain("t('webElement.locate.hit')")
    expect(view).toContain('data-test="ledger-locate-dropped"')
  })

  it('the tail rides the shared base and follows the answered runToken', () => {
    expect(view).toContain('useTestRunTail(')
    expect(view).toContain('openLocateTail({ runToken: ack.runToken })')
    expect(view).toContain('fetchLocateProcessEvents(locateElementId.value')
    expect(view).toContain('data-test="ledger-locate-tail"')
  })

  it('the card is read once the follow settles, not by watching the tail buffer', () => {
    // The shared base appends frames to its buffer in place, so a watcher on
    // the buffer never fires; the page must await the follow and then read the
    // run record (the sealed frame alone is the trigger).
    expect(view).toContain('readLocateReport(')
    expect(view).toContain('.then(() => readLocateReport(ack')
    expect(view).not.toContain('watch(locateTailEvents')
  })

  it('the API layer mirrors both doors (dispatch post plus windowed read)', () => {
    expect(api).toContain("url: '/web-elements/test-locate'")
    expect(api).toContain('`/web-elements/${elementId}/locate-process-events`')
    expect(api).toContain('runToken, cursor')
    expect(api).toContain('export function testWebElementLocate')
    expect(api).toContain('export async function fetchLocateProcessEvents')
  })

  it('no manual-refresh instruction reaches the user face (R62)', () => {
    // The banned sentence list is itself the wire contract the sweep matches.
    const forbid = /(请刷新|手动刷新|刷新页面|点击「刷新」|refresh the page|press refresh)/i // no-cjk-keep: banned-sentence list is the R62 contract text the sweep matches
    const anchor = view.indexOf("t('webElement.locate.testButton')")
    expect(anchor).toBeGreaterThan(0)
    const locateSlice = view.slice(Math.max(0, anchor - 2000), anchor + 6000)
    expect(forbid.test(locateSlice)).toBe(false)
  })
})

describe('locale parity: zh and en carry the same locate key set', () => {
  function locateBlock(file: string): string {
    const text = readFileSync(resolve(here, '../../src/utils/locales', file), 'utf-8')
    // Anchor on the root webElement block first: other nested blocks carry
    // their own locate groups, and slicing from the first match would read the
    // wrong region (the block must be the ledger page one).
    const root = text.indexOf('  webElement: {\n    searchPlaceholder')
    expect(root).toBeGreaterThan(0)
    const start = text.indexOf('    locate: {', root)
    expect(start).toBeGreaterThan(root)
    const end = text.indexOf('\n    },', start)
    expect(end).toBeGreaterThan(start)
    return text.slice(start, end)
  }

  const keys = [
    'testButton', 'urlLabel', 'urlHint', 'dispatched', 'failed', 'pending', 'cardTitle',
    'cardSummary', 'dropped', 'anchorLabel', 'elapsed', 'hit', 'miss', 'anchorIncomplete',
    'badUrl', 'emptyUrl', 'noReport',
  ]
  const reasons = ['hit', 'anchor_not_found', 'anchor_selector_error', 'anchor_rel_not_tried', 'unknown']

  it('zh-CN covers the card labels, the guidance and every reason code', () => {
    const block = locateBlock('zh-CN.ts')
    for (const key of keys) expect(block).toContain(`${key}:`)
    for (const reason of reasons) expect(block).toContain(`${reason}:`)
  })

  it('en-US covers the card labels, the guidance and every reason code', () => {
    const block = locateBlock('en-US.ts')
    for (const key of keys) expect(block).toContain(`${key}:`)
    for (const reason of reasons) expect(block).toContain(`${reason}:`)
  })
})
