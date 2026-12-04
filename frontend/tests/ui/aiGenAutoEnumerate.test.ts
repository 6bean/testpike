/**
 * Default full-enumeration contract (scenario circle-selection discoverability):
 * a batch submit that never ran the preview must first auto-enumerate the five
 * scenario kinds and submit fully selected — one requirement point becomes
 * several cases by default. Three shapes this file pins shut:
 *  1. the submit path branches on the echoed K8 flag (shipped default on) and
 *     runs the SAME enumeration single source as the manual preview button
 *     (no second enumeration implementation, no silent whole-row fallback);
 *  2. the batch action zone carries a visible hint line (data-test anchor)
 *     naming the five kinds, and the off-state names the settings page plus
 *     the config key literally (R32 guidance door);
 *  3. both locales carry every new key (the i18n terminal gate would also
 *     catch it, this pins the wording contract itself).
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const SRC = new URL('../../src', import.meta.url).pathname

const genView = readFileSync(`${SRC}/views/ai/AiGenerateView.vue`, 'utf8')
const aiApi = readFileSync(`${SRC}/api/ai.ts`, 'utf8')
const zh = readFileSync(`${SRC}/utils/locales/zh-CN.ts`, 'utf8')
const en = readFileSync(`${SRC}/utils/locales/en-US.ts`, 'utf8')

describe('batch default full-enumeration (auto scenario preview on submit)', () => {
  it('submitBatch runs the shared enumeration source before estimating when unselected', () => {
    const fn = genView.match(/async function submitBatch\(\)[\s\S]*?\n}/)
    expect(fn, 'submitBatch present').not.toBeNull()
    const body = fn![0]
    // flag-gated auto branch, before the cost estimate call
    expect(body).toMatch(/if \(!previewActive\.value && autoEnumerate\.value === 1\)/)
    expect(body.indexOf('await startScenarioPreview()')).toBeLessThan(body.indexOf('estimateBatchGenerate'))
    // honest tri-state: expanded keeps the multiplier path, a dead door states itself
    expect(body).toContain("autoExpanded = status === 'expanded'")
    expect(body).toContain("autoEnumFailed = status === 'aborted'")
    expect(body).toContain('confirmAutoFailedLine')
  })

  it('the cost dialog promises exactly the tasks that will be sent', () => {
    const body = genView.match(/async function submitBatch\(\)[\s\S]*?\n}/)![0]
    // the real payload is computed before the dialog and the dialog count
    // reads that same source (no double conversion); key off keeps raw rows
    expect(body.indexOf('const finalPayload')).toBeLessThan(body.indexOf('ElMessageBox.confirm'))
    expect(body).toContain('count: previewActive.value ? finalPayload.items.length : est.count')
  })

  it('startScenarioPreview answers the tri-state honestly', () => {
    const fn = genView.match(/async function startScenarioPreview\([^)]*\)[\s\S]*?\n}/)
    expect(fn, 'startScenarioPreview present').not.toBeNull()
    expect(fn![0]).toContain("Promise<'expanded' | 'off' | 'aborted' | 'stopped'>")
    expect(fn![0]).toContain("return 'aborted'")
    expect(fn![0]).toContain("return 'off'")
    expect(fn![0]).toContain("return 'expanded'")
  })

  it('the batch action zone carries the hint line, one voice only', () => {
    expect(genView).toContain('data-test="ai-gen-auto-enum-hint"')
    expect(genView).toContain('aiGenerate.autoEnumHintOn')
    expect(genView).toContain('aiGenerate.autoEnumHintOff')
    // the static "enumerating…" line is retired: the live tail panel below is
    // its single replacement (two surfaces narrating one run = two voices)
    expect(genView).not.toContain('data-test="ai-gen-auto-enum-running"')
    expect(genView).not.toContain('aiGenerate.autoEnumRunning')
  })

  it('the limit door echoes the flag and the page consumes the off signal', () => {
    expect(aiApi).toContain('autoEnumerate?: number')
    expect(genView).toContain('if (r && r.autoEnumerate === 0) autoEnumerate.value = 0')
  })

  it('both locales carry every new key, and the off state names the entry and the key', () => {
    for (const key of ['autoEnumHintOn', 'autoEnumHintOff', 'confirmAutoLine', 'confirmAutoFailedLine']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
    // R32 guidance: settings page literal + config key literal, no bare error
    expect(zh).toContain('ai.gen.batch.auto-enumerate.enabled')
    expect(en).toContain('ai.gen.batch.auto-enumerate.enabled')
    // the five kinds are named on screen (user-facing vocabulary, not a code id)
    expect(zh).toContain('主流程、等价类、反例、边界、状态组合')
  })
})

describe('single-line submit rides the same default-enumeration door', () => {
  it('with the switch on, one requirement becomes a one-row batch submit (several cases)', () => {
    const fn = genView.match(/async function submit\(\)[\s\S]*?\n}/)
    expect(fn, 'submit present').not.toBeNull()
    const body = fn![0]
    expect(body).toContain('if (autoEnumerate.value === 1)')
    // lands the text as one batch row, keeps the requirement link, hands off
    // to the batch door (auto-enumerate + full selection + cost confirm)
    expect(body).toContain('batchRows.value = linked ? [{ text, requirementId: linked }] : [{ text }]')
    expect(body).toContain("mode.value = 'batch'")
    expect(body.indexOf('await submitBatch()')).toBeLessThan(body.indexOf('generateCases'))
  })

  it('the legacy one-task shape survives only behind the switch (escape hatch)', () => {
    const fn = genView.match(/async function submit\(\)[\s\S]*?\n}/)
    expect(fn![0]).toContain('generateCases(')
    // and the single form says so up front (discoverability line on the page)
    expect(genView).toContain('data-test="ai-gen-single-auto-hint"')
  })
})

/**
 * Pre-submit enumeration progress tail window (R62 process visibility). The
 * blind window this replaces: the submit path enumerates row by row BEFORE
 * the cost-confirm dialog and the only feedback used to be a static spinner,
 * so the right panel looked dead for minutes. The contract pins the tail
 * window shape: anchored panel, i/N badge fed by the shared enumeration
 * source's per-step stream (no second loop), capped tail pruned in memory
 * and DOM together, fixed band height, heartbeat line while a row runs on.
 */
describe('pre-submit enumeration progress panel (R62 tail window)', () => {
  it('the right column carries the anchored tail window fed by the shared stream', () => {
    expect(genView).toContain('data-test="ai-gen-enum-progress"')
    expect(genView).toContain('data-test="ai-gen-enum-badge"')
    expect(genView).toContain('data-test="ai-gen-enum-heartbeat"')
    // the per-step stream comes from the SAME enumeration single source
    expect(genView).toContain('enumeratePreviewPlan(plan, (step) => runScenarioPreview(step, stopController.signal)')
    // tail cap prunes memory and DOM together (the list renders enumRun.events)
    expect(genView).toContain('ENUM_PROGRESS_TAIL_CAP')
    expect(genView).toContain('run.events.splice(0, run.events.length - ENUM_PROGRESS_TAIL_CAP)')
    expect(genView).toContain('v-for="event in enumRun.events"')
  })

  it('the panel keeps a fixed band height so growth never stretches the column', () => {
    const css = genView.match(/\.enum-progress-list \{[\s\S]*?\}/)
    expect(css, 'enum list band rule present').not.toBeNull()
    expect(css![0]).toContain('max-height')
    expect(css![0]).toContain('overflow-y: auto')
  })

  it('both locales carry every panel key with the i/N counters', () => {
    for (const key of ['enumPanelTitle', 'enumRunningBadge', 'enumDoneBadge', 'enumHeartbeat', 'enumRowDone', 'enumRowFailed']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
    expect(zh).toContain('枚举中 {done}/{total}')
    expect(en).toContain('Enumerating {done}/{total}')
  })

  it('the empty zone keeps a single voice while enumeration runs', () => {
    // Vision-pass defect (running frame showed the old placeholder copy beside
    // the live tail panel AND kept the batch CTA clickable): while a preview
    // run is in flight the placeholder must state the enumeration fact only,
    // and the repeat-submit channel must be hidden — one voice, one door.
    const at = genView.indexOf('emptyBatchDesc')
    expect(at, 'batch empty zone present').toBeGreaterThan(-1)
    const zone = genView.slice(genView.lastIndexOf('<el-empty', at), genView.indexOf('</el-empty>', at))
    expect(zone).toContain("previewRunning ? t('aiGenerate.emptyBatchEnumRunningDesc') : t('aiGenerate.emptyBatchDesc')")
    expect(zone).toContain('v-if="projectId && filledBatchCount > 0 && !previewRunning"')
    // the left-column submit button is the OTHER half of the double door: it
    // must also refuse clicks while an enumeration run is in flight
    const submitBtn = genView.match(/<el-button[^>]*data-test="ai-gen-batch-submit"/)
    expect(submitBtn, 'batch submit button present').not.toBeNull()
    const btnBlock = genView.slice(genView.lastIndexOf('<el-button', genView.indexOf('data-test="ai-gen-batch-submit"')), genView.indexOf('>', genView.indexOf('data-test="ai-gen-batch-submit"')))
    expect(btnBlock).toContain('|| previewRunning ||')
    // the running copy names the next visible step (cost confirmation) instead
    // of a vague handoff phrase (flagged by the vision pass as ambiguous wording)
    expect(zh).toContain('场景枚举进行中，完成后将先弹出成本确认，生成进度随后在此逐行展示')
    expect(en).toContain('a cost-confirmation dialog follows when it ends')
    for (const key of ['emptyBatchDesc', 'emptyBatchEnumRunningDesc']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
  })
})

/**
 * Enumeration panel terminal archive (R62 item 3 + R67 revisit). When the run
 * ends the panel must not go dark or be thrown away: the badge settles to the
 * terminal counts, a stage chip says which step of the submit flow the panel
 * handed the story to (selection/estimate, then submitted), and the row detail
 * stays on screen for review. The run is a browser-inline loop (no backend
 * task frames), so the R67 persistence door is a written not-applicable
 * exemption registered in the tail-revisit ledger, not a silent gap.
 */
describe('enumeration panel terminal archive and stage switch', () => {
  it('the panel head carries a stage chip fed by a stage computed, both locales', () => {
    expect(genView).toContain('data-test="ai-gen-enum-stage"')
    const stage = genView.match(/const enumStage = computed\([\s\S]*?\)\n/)
    expect(stage, 'enumStage computed present').not.toBeNull()
    expect(stage![0]).toContain('previewRunning.value')
    expect(stage![0]).toContain('enumRunSubmitted.value')
    for (const key of ['enumStageRunning', 'enumStageReview', 'enumStageSubmitted']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
    // the retired static line must not survive in the locales either (R31)
    expect(zh).not.toContain('autoEnumRunning:')
    expect(en).not.toContain('autoEnumRunning:')
  })

  it('terminal detail survives and the submit handoff flips the stage', () => {
    // nothing nulls the run: the finally only lowers the running flag
    expect(genView).not.toContain('enumRun.value = null')
    const preview = genView.match(/async function startScenarioPreview\([^)]*\)[\s\S]*?\n}/)![0]
    expect(preview).toContain('previewRunning.value = false')
    // each fresh enumeration re-arms the stage (a previous submit must not
    // masquerade as the current run's terminal state)
    expect(preview).toContain('enumRunSubmitted.value = false')
    const submit = genView.match(/async function submitBatch\(\)[\s\S]*?\n}/)![0]
    expect(submit.indexOf('await batchGenerateCases(')).toBeLessThan(submit.indexOf('enumRunSubmitted.value = true'))
  })

  it('the inline tail is declared in the R67 revisit ledger with a written exemption', () => {
    const ledgerPath = new URL('../../../docs/async_tail_revisit_ledger.json', import.meta.url).pathname
    const ledger = JSON.parse(readFileSync(ledgerPath, 'utf8'))
    const face = ledger.faces.find((f: { id: string }) => f.id === 'ai-gen-enum-tail')
    expect(face, 'ai-gen-enum-tail face registered').toBeTruthy()
    expect(face.status).toBe('exempt-not-applicable')
    expect((face.reason || '').length, 'exemption carries its written verdict').toBeGreaterThan(40)
    expect(face.anchors.some((a: string) => a.includes('AiGenerateView.vue'))).toBe(true)
  })
})
