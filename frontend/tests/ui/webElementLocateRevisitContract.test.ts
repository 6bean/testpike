/**
 * Locate revisit contract (R67 face element-anchor-locate): the locate test
 * card must outlive the page. A sealed run is reopened from a per-element run
 * list through the shared window reader, replayed into the same drawer with no
 * poller left armed, and the drawer names the retention parameter once a
 * replay lands outside the window. Static guards only — the live journey is
 * driven from the page in the release verification window.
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
const reader = read(
  '../../../core/src/main/java/com/sixbean/testpike/core/events/domain/component/TaskEventWindowReader.java'
)
const adminController = read(
  '../../../admin/src/main/java/com/sixbean/testpike/admin/webelement/api/controller/WebElementController.java'
)

describe('locate run revisit entry', () => {
  it('offers a per-element run list and replays it into the same drawer', () => {
    expect(view).toContain('data-test="ledger-locate-history"')
    expect(view).toContain('@change="replayLocateRun"')
    expect(view).toContain('readLocateSnapshot(runToken)')
    expect(view).toContain('noteLocateReplayExpiry(run?.eventCount)')
    // a replay must not leave the previous run's card on screen
    expect(view).toContain('locateReport.value = null')
  })

  it('loads the list when the anchor editor opens and refreshes after a dispatch', () => {
    const openStart = view.indexOf('function openAnchors(')
    expect(openStart).toBeGreaterThan(0)
    expect(view.slice(openStart, openStart + 700)).toContain('void loadLocateRuns(el.id)')
    expect(view).toContain('.then(() => loadLocateRuns(target.id))')
  })

  it('binds the retention pointer on the locate drawer', () => {
    expect(view).toContain(':expired="locateTailExpired"')
    expect(view).toContain(':retention-param="LOCATE_RETENTION_PARAM"')
    expect(view).toContain("const LOCATE_RETENTION_PARAM = 'ai.stream.event-retention-days'")
  })
})

describe('doors stay single-source', () => {
  it('api mirrors the admin read door', () => {
    expect(api).toContain('url: `/web-elements/${elementId}/locate-runs`')
    expect(api).toContain('export function listLocateRuns(')
  })

  it('core controller forwards to the shared run-history reader', () => {
    expect(coreController).toContain('@GetMapping("/locate/{elementId}/runs")')
    expect(coreController).toContain('taskEventWindowReader.runs(')
    // one aggregation for every run-history face — no second GROUP BY here
    expect(coreController).not.toContain('GROUP BY run_token')
    expect(reader).toContain('public List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow> runs(')
  })

  it('admin resolves the owning project from the element row, never the client', () => {
    expect(adminController).toContain('@GetMapping("/{id}/locate-runs")')
    const start = adminController.indexOf('@GetMapping("/{id}/locate-runs")')
    const body = adminController.slice(start, start + 500)
    expect(body).toContain('client.get(id)')
    expect(body).toContain('guard.assertCanView(UserContext.current(), row.projectId())')
  })
})

describe('locale tracks stay in step', () => {
  const pick = (obj: Record<string, unknown>): string[] => {
    const locate = (obj as { webElement: { locate: Record<string, unknown> } }).webElement.locate
    return Object.keys(locate).filter((key) => key === 'history' || key === 'runFrames').sort()
  }

  it('zh and en both carry the revisit keys', () => {
    const zhKeys = pick(zh as unknown as Record<string, unknown>)
    const enKeys = pick(en as unknown as Record<string, unknown>)
    expect(zhKeys).toEqual(['history', 'runFrames'])
    expect(enKeys).toEqual(zhKeys)
  })
})
