/**
 * Batch relink progress window contract (frontend segment; the background run
 * and its ledger window already landed server-side).
 *
 * Pins, in order of risk:
 * - the api mirror launches one project-pinned run and addresses that run id
 *   for every progress window (no second endpoint, no synchronous sweep call);
 * - the batch button only launches and opens the window — it never awaits the
 *   whole sweep, and the settled terminal frame re-reads the list silently;
 * - the window rides the SHARED tail runner and drawer (R40): follow semantics,
 *   windowed DOM, heartbeat, first-frame degrade and the retention pointer are
 *   not re-implemented here;
 * - a finished run reopened from the history entry replays instead of
 *   collapsing (R67), and every new screen string exists in BOTH locales with
 *   no internal governance wording (W6).
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const root = resolve(__dirname, '../..')
const viewSrc = readFileSync(resolve(root, 'src/views/requirement/RequirementListView.vue'), 'utf8')
const apiSrc = readFileSync(resolve(root, 'src/api/requirement.ts'), 'utf8')
const dialogSrc = readFileSync(resolve(root, 'src/components/RequirementReanchorRunDialog.vue'), 'utf8')

const NEW_KEYS = [
  'requirement.reanchorRunTitle',
  'requirement.reanchorRunHistory',
  'requirement.reanchorRunHistoryHint',
  'requirement.reanchorRunLiveNote',
  'requirement.reanchorRunReplayNote',
]

describe('requirement batch relink progress', () => {
  it('api mirror launches a run and addresses that run id for every window', () => {
    expect(apiSrc).toMatch(/export function startRequirementReanchorRun\(/)
    expect(apiSrc).toMatch(/url: `\/projects\/\$\{projectId\}\/requirements\/reanchor-runs`/)
    expect(apiSrc).toMatch(/export function fetchRequirementReanchorEvents\(/)
    expect(apiSrc).toMatch(/url: `\/requirements\/reanchor-runs\/\$\{runId\}\/events`/)
    expect(apiSrc).toMatch(/params: \{ cursor \}/)
    expect(apiSrc).toMatch(/runId: string/)
    expect(apiSrc).toMatch(/finished: boolean/)
    // The long synchronous sweep mirror is gone: the page never waits on it.
    expect(apiSrc).not.toContain('reanchorProjectRequirements')
  })

  it('the batch button launches and opens the window instead of awaiting the sweep', () => {
    expect(viewSrc).toMatch(/startRequirementReanchorRun\(projectId\.value\)/)
    expect(viewSrc).toMatch(/reanchorRunVisible\.value = true/)
    expect(viewSrc).toContain('<RequirementReanchorRunDialog')
    expect(dialogSrc).toMatch(/data-test="req-reanchor-run-dialog"/)
    // Terminal frame -> silent re-read of the current page (filters untouched).
    expect(viewSrc).toMatch(/async function onReanchorRunSettled\(\): Promise<void> \{\s*\n\s*await load\(\)/)
    // R67 history door lives on the page and only appears when a run exists.
    expect(viewSrc).toMatch(/data-test="req-reanchor-run-history"/)
    expect(viewSrc).toMatch(/readLastReanchorRun/)
  })

  it('the window rides the shared tail runner and drawer instead of a second loop', () => {
    expect(dialogSrc).toContain("from '@/composables/useTestRunTail'")
    expect(dialogSrc).toContain('useTestRunTail(')
    expect(dialogSrc).toContain("import TaskTailDrawer from '@/components/TaskTailDrawer.vue'")
    // Terminal predicate covers both the sealed frame and an aborted run.
    expect(dialogSrc).toMatch(/row\.level === 'terminal' \|\| row\.level === 'error'/)
    // A live run seals itself after the terminal dwell; a replay stays open.
    expect(dialogSrc).toMatch(/closeOnTerminal: true/)
    expect(dialogSrc).toMatch(/closeOnTerminal: false/)
    // R62 knobs are read from the one governance source, not copied literals.
    expect(dialogSrc).toContain('tailHeartbeatSeconds')
    expect(dialogSrc).toContain('tailFirstFrameMs')
    expect(dialogSrc).toContain('tailTerminalDwellMs')
    expect(dialogSrc).toContain('surveyTailCap')
    // R63 three-element pointer for a retired run.
    expect(dialogSrc).toContain('retention-param="ai.stream.event-retention-days"')
    expect(dialogSrc).toMatch(/expired\.value = true/)
  })

  it('locale keys exist in both languages with identical shape and no governance wording', () => {
    for (const key of NEW_KEYS) {
      const zh = lookupLocale(zhCN, key)
      const en = lookupLocale(enUS, key)
      expect(zh, `zh missing ${key}`).toBeTruthy()
      expect(en, `en missing ${key}`).toBeTruthy()
      expect(String(zh)).not.toMatch(/人话|拒件|裁决|单源|棘轮|收口|出账/)
      expect(String(en)).not.toMatch(/plain[- ]language|single source|adjudicat/i)
    }
    // Named placeholders must line up across locales (vue-i18n named params).
    for (const key of NEW_KEYS) {
      const names = (s: unknown) => (String(s).match(/\{(\w+)\}/g) ?? []).sort().join(',')
      expect(names(lookupLocale(zhCN, key)), `placeholder drift ${key}`).toBe(names(lookupLocale(enUS, key)))
    }
  })
})
