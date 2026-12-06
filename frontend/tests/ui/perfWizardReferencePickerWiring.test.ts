/**
 * Pressure-wizard wiring contract for the shared insert-reference door.
 *
 * The perf wizard used to own a private chip row that emitted a bare
 * double-brace column name. Both engine templates resolve variables through a
 * single `{{VAR:name}}` reader (K6ScriptTemplate tpVarResolve,
 * GatlingSimulationTemplate tpVar), so a bare name is sent to the target
 * system verbatim — a silent fake run. The wizard must therefore consume the
 * shared door and the single-source token model instead of inventing shapes.
 * Guarantees:
 *  1. Behavioural: the tab allow list stays inside what a pressure step can
 *     resolve; login-state and page-element tabs have no consumer here.
 *  2. Single source: chips and door insertions both come from referenceForms,
 *     with no hand-rolled brace literal left in the view.
 *  3. Wiring: the shared component is mounted once, driven by the existing
 *     focus slot, and every emitted token lands through one dispatch body.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { insertableToken, varRows, visibleTabs } from '../../src/utils/referencePickerModel'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')
const wizard = read('src/views/perf/PerfScenarioWizard.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')
const PERF_SOURCES = ['ENV', 'DATA', 'CRED', 'VAR'] as const

describe('perf tab allow list stays inside the engine-resolvable domain', () => {
  it('offers environment, test-data, credential and dataset-variable tabs', () => {
    expect(visibleTabs({ varCount: 2, globalKeys: [], runKeys: [] }, [...PERF_SOURCES])).toEqual([
      'ENV',
      'DATA',
      'CRED',
      'VAR',
    ])
  })

  it('never leaks a login-state, page-element or scoped tab the engines drop', () => {
    const tabs = visibleTabs(
      { varCount: 2, globalKeys: ['g1'], runKeys: ['r1'] },
      [...PERF_SOURCES],
    )
    for (const leaked of ['SESSION', 'ELEM', 'GLOBAL', 'RUN']) {
      expect(tabs).not.toContain(leaked)
    }
  })
})

describe('dataset column chips ride the single-source token shape', () => {
  it('the model produces the shape both engine templates read', () => {
    expect(
      varRows(['username', 'password']).map((row) => insertableToken('VAR', row.key)),
    ).toEqual(['{{VAR:username}}', '{{VAR:password}}'])
  })

  it('the view builds chips through the model and keeps no private brace form', () => {
    expect(wizard).toMatch(/insertableToken\('VAR'/)
    expect(wizard).not.toMatch(/'\{\{'/)
    expect(wizard).not.toMatch(/"\{\{/)
    expect(wizard).not.toMatch(/`\{\{/)
  })
})

describe('PerfScenarioWizard consumes the shared door', () => {
  it('imports and mounts the shared picker once', () => {
    expect(wizard).toContain("import ReferencePicker from '@/components/ReferencePicker.vue'")
    expect(wizard.match(/<ReferencePicker/g)?.length).toBe(1)
    expect(wizard).toMatch(/<ReferencePicker[\s\S]*?v-model="refPickerVisible"/)
    expect(wizard).toMatch(/:sources="PERF_REF_SOURCES"/)
    expect(wizard).toMatch(/:target-ready="tokenTarget !== null"/)
    expect(wizard).toMatch(/:visible-vars="datasetVarNames"/)
  })

  it('declares the perf allow list without unresolvable sources', () => {
    expect(wizard).toMatch(/const PERF_REF_SOURCES: ReferenceSource\[\] = \['ENV', 'DATA', 'CRED', 'VAR'\]/)
    expect(wizard).not.toMatch(/PERF_REF_SOURCES[^;\n]*'SESSION'/)
    expect(wizard).not.toMatch(/PERF_REF_SOURCES[^;\n]*'ELEM'/)
  })

  it('opens the door from a labelled trigger in the step parameter fold', () => {
    expect(wizard).toContain('data-test="pw-insert-ref-btn"')
    expect(wizard).toMatch(/data-test="pw-insert-ref-btn"[\s\S]{0,160}t\('referencePicker\.trigger'\)/)
  })

  it('routes both the chip click and the door insertion through one dispatch', () => {
    expect(wizard).toMatch(/function appendRefToken\(/)
    expect(wizard).toMatch(/@insert="\(token: string\) => appendRefToken\(token\)"/)
    expect(wizard.match(/slot === 'url'/g)?.length).toBe(1)
    expect(wizard.match(/slot === 'body'/g)?.length).toBe(1)
    expect(wizard.match(/slot === 'saveAs'/g)?.length).toBe(1)
    expect(wizard.match(/draftFor\(target\.i\)\.v = /g)?.length).toBe(1)
  })

  it('keeps the historic chip anchors and the no-focus guidance sentence', () => {
    expect(wizard).toContain('data-test="pw-var-chip"')
    expect(wizard).toMatch(/function insertVarToken\(/)
    expect(wizard).toContain("t('perf.wizard.varChipNoTarget')")
  })

  it('ships the guidance copy bilingually', () => {
    for (const source of [zhSource, enSource]) {
      expect(source).toMatch(/datasetVars:/)
      expect(source).toMatch(/varChipNoTarget:/)
    }
  })
})
