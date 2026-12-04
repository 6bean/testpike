/**
 * Contract for the local fan-out progress ledger (R62 face without a server job).
 *
 * Evidence being defended: the baseline batch read in CaseDetailView looped
 * one request per row with an empty catch and a single final assignment — the
 * user saw nothing while it ran, and failed rows silently rendered as a dash.
 * The batch ledger must instead:
 * - count done/total on one cursor the badge reads (state visible, no second
 *   polling channel);
 * - keep a per-row failure ledger with a readable reason (failure named, not
 *   swallowed);
 * - expose a one-click retry that clears the ledger entry on success (repair
 *   path that really recovers).
 *
 * The view wiring half pins that the case-detail baseline face actually
 * consumes the ledger and renders the badge + retry door, per the same
 * source-scan shape as caseLoadFailure.test.ts.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { useBatchProgress } from '@/composables/useBatchProgress'

const VIEW = readFileSync(resolve(__dirname, '../../src/views/case/CaseDetailView.vue'), 'utf8')
const ZH = readFileSync(resolve(__dirname, '../../src/utils/locales/zh-CN.ts'), 'utf8')
const EN = readFileSync(resolve(__dirname, '../../src/utils/locales/en-US.ts'), 'utf8')

describe('useBatchProgress counts one cursor', () => {
  it('begin arms running with the row total', () => {
    const p = useBatchProgress()
    p.begin(3)
    expect(p.running.value).toBe(true)
    expect(p.total.value).toBe(3)
    expect(p.done.value).toBe(0)
  })

  it('begin with zero rows never claims a running state', () => {
    const p = useBatchProgress()
    p.begin(0)
    expect(p.running.value).toBe(false)
  })

  it('settle advances done for success and records the reason for failure', () => {
    const p = useBatchProgress()
    p.begin(2)
    p.succeed(7)
    p.fail(8, 'boom')
    expect(p.done.value).toBe(2)
    expect(p.running.value).toBe(false)
    expect(p.failures.value[8]).toBe('boom')
    expect(p.failures.value[7]).toBeUndefined()
    expect(p.failureCount.value).toBe(1)
  })

  it('retry keeps totals stable and clears the entry only on success', () => {
    const p = useBatchProgress()
    p.begin(2)
    p.succeed(1)
    p.fail(2, 'still down')
    p.retryStart(2)
    expect(p.done.value).toBe(1)
    expect(p.running.value).toBe(true)
    p.fail(2, 'still down')
    expect(p.running.value).toBe(false)
    expect(p.failures.value[2]).toBe('still down')
    p.retryStart(2)
    p.succeed(2)
    expect(p.failures.value[2]).toBeUndefined()
    expect(p.done.value).toBe(2)
  })
})

describe('case-detail baseline face consumes the ledger instead of a silent loop', () => {
  it('refresh loop rides the shared batch-progress source', () => {
    expect(VIEW).toMatch(/useBatchProgress/)
    expect(VIEW).toMatch(/baselineProgress\.(begin|succeed|fail)\(/)
  })

  it('the empty catch that swallowed per-row failures is gone', () => {
    const body = VIEW.slice(VIEW.indexOf('async function refreshBaselineUrls'))
    const loop = body.slice(0, body.indexOf('confirmBaseline'))
    expect(loop).not.toMatch(/catch\s*\{\s*\}/)
  })

  it('running badge, failure count tag and row retry door are rendered with test anchors', () => {
    expect(VIEW).toContain('data-test="baseline-url-progress"')
    expect(VIEW).toContain('data-test="baseline-url-failed-count"')
    expect(VIEW).toContain('baseline-shot-retry-${row.id}')
  })
})

describe('locale keys are symmetric for the new face', () => {
  for (const key of ['baselineUrlProgress', 'baselineUrlFailedCount', 'baselineShotFailed', 'baselineShotRetry']) {
    it(`zh and en both carry caseDetail.${key}`, () => {
      expect(ZH).toContain(key)
      expect(EN).toContain(key)
    })
  }
})

const LEDGER = readFileSync(resolve(__dirname, '../../src/views/webelement/WebElementLedgerView.vue'), 'utf8')

describe('ledger approve-all consumes the same batch-progress source', () => {
  it('the page rides the shared ledger instead of private counters', () => {
    expect(LEDGER).toMatch(/useBatchProgress/)
    expect(LEDGER).toMatch(/approveProgress\.(begin|succeed|fail)\(/)
    expect(LEDGER).not.toMatch(/let ok = 0/)
  })

  it('failures are named per row, the counting catch is gone', () => {
    const body = LEDGER.slice(LEDGER.indexOf('async function approveAll'))
    expect(body).not.toMatch(/catch \{\s*fail \+= 1\s*\}/)
    expect(body).toMatch(/approveProgress\.fail\(/)
  })

  it('running badge, failed count tag and per-row retry doors carry test anchors', () => {
    expect(LEDGER).toContain('data-test="ledger-approve-progress"')
    expect(LEDGER).toContain('data-test="ledger-approve-failed-count"')
    expect(LEDGER).toMatch(/ledger-approve-retry-\$\{/)
  })

  it('zh and en both carry the new ledger keys', () => {
    for (const key of ['approveProgress', 'approveFailedCount', 'approveRowFailed', 'approveRetry']) {
      expect(ZH).toContain(key)
      expect(EN).toContain(key)
    }
  })
})

const WIZARD = readFileSync(resolve(__dirname, '../../src/views/judge/QaGenWizardDialog.vue'), 'utf8')

describe('qagen inline sync wait rides the batch-progress ledger', () => {
  it('the sync branch consumes the shared ledger instead of a bare spinner', () => {
    expect(WIZARD).toMatch(/useBatchProgress/)
    expect(WIZARD).toMatch(/syncProgress\.begin\(1\)/)
    expect(WIZARD).toMatch(/syncProgress\.fail\(0,/)
  })

  it('an elapsed heartbeat tick runs while the inline request is in flight', () => {
    expect(WIZARD).toMatch(/syncElapsedSeconds/)
    const body = WIZARD.slice(WIZARD.indexOf('async function startPreview'))
    expect(body).toMatch(/startSyncTick\(\)/)
    expect(body).toMatch(/stopSyncTick\(\)/)
  })

  it('running badge, named failure and one-click retry door carry test anchors', () => {
    expect(WIZARD).toContain('data-test="qagen-sync-running"')
    expect(WIZARD).toContain('data-test="qagen-sync-failed"')
    expect(WIZARD).toContain('data-test="qagen-sync-retry"')
  })

  it('zh and en both carry the new qagen keys', () => {
    for (const key of ['syncRunning', 'syncFailed', 'syncRetry']) {
      expect(ZH).toContain(key)
      expect(EN).toContain(key)
    }
  })
})
