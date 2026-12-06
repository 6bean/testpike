/**
 * Step-tree wiring contract for the shared insert-reference door.
 *
 * The step editor must consume the shared ReferencePicker component instead
 * of keeping a private inline chip list, so every editable surface produces
 * the same canonical token shapes as the backend save gate. Guarantees:
 *  1. Behavioural: visibleTabs honours a host allow list, so a surface that
 *     cannot bind a login state never offers that tab (no dead path).
 *  2. Wiring (source level): StepTree imports and mounts the shared door,
 *     offers a trigger per editable text/condition field, keeps stale loop
 *     reference checks (hasStaleVarRef via the tree model) intact, and the
 *     insertion commits through the existing field commit path.
 *  3. Locale parity: the trigger label lives in the shared bilingual group.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { visibleTabs } from '../../src/utils/referencePickerModel'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')
const stepTree = read('src/components/StepTree.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')

describe('picker tab allow list (hosts only offer tabs they handle)', () => {
  it('restricts the standard tabs to the host allow list', () => {
    const tabs = visibleTabs(
      { varCount: 1, globalKeys: [], runKeys: [] },
      ['ENV', 'DATA', 'CRED', 'VAR', 'ELEM'],
    )
    expect(tabs).toEqual(['ENV', 'DATA', 'CRED', 'VAR', 'ELEM'])
  })

  it('keeps conditional tabs subject to the same allow list', () => {
    const tabs = visibleTabs(
      { varCount: 0, globalKeys: ['g1'], runKeys: ['r1'] },
      ['ENV', 'GLOBAL'],
    )
    expect(tabs).toEqual(['ENV', 'GLOBAL'])
  })

  it('without an allow list every reachable tab stays available', () => {
    const tabs = visibleTabs({ varCount: 1, globalKeys: [], runKeys: [] })
    expect(tabs).toContain('SESSION')
    expect(tabs.length).toBe(6)
  })
})

describe('StepTree consumes the shared door (single source, no private chips)', () => {
  it('imports and mounts the shared picker component', () => {
    expect(stepTree).toContain("import ReferencePicker from '@/components/ReferencePicker.vue'")
    expect(stepTree).toMatch(/<ReferencePicker[\s\S]*?v-model="refPickerVisible"/)
    expect(stepTree).toMatch(/:project-id="projectId"/)
    expect(stepTree).toMatch(/:visible-vars="refPickerVars"/)
  })

  it('drops the private inline chip loop and its candidate helper', () => {
    expect(stepTree).not.toContain('v-for="cand in refChips"')
    expect(stepTree).not.toContain('ste-ref-chip')
    expect(stepTree).not.toContain('referenceCandidates')
  })

  it('offers an insert-reference trigger for editable text and condition fields', () => {
    expect(stepTree).toMatch(/field\.type === 'text' \|\| field\.type === 'condition'/)
    expect(stepTree).toContain('step-tree-insert-ref')
    expect(stepTree).toContain("t('referencePicker.trigger')")
  })

  it('drives target-ready from the focused field instead of a constant', () => {
    expect(stepTree).toMatch(/:target-ready="refPickField !== null"/)
    expect(stepTree).not.toMatch(/:target-ready="true"/)
  })

  it('never offers the login-state tab here (no bind consumer in the step form)', () => {
    expect(stepTree).toContain("'ELEM'")
    expect(stepTree).not.toMatch(/REF_PICKER_SOURCES[^\]]*'SESSION'/)
    expect(stepTree).not.toContain('bindSession')
  })

  it('insertion appends the canonical token and commits through the field path', () => {
    const handler = stepTree.slice(stepTree.indexOf('function onReferenceInsert'))
    expect(handler, 'handler must exist').not.toBe(stepTree)
    expect(handler.slice(0, 600)).toContain('commitField(field)')
    expect(handler.slice(0, 600)).toMatch(/formModel\.value\[field\.key\]/)
  })

  it('keeps stale loop-reference validation in the tree model', () => {
    const model = read('src/utils/stepTreeModel.ts')
    expect(model).toContain('hasStaleVarRef')
    expect(stepTree).toContain('scanStaleRefs')
  })
})

describe('trigger label is bilingual and shared', () => {
  it('exists in both locale modules inside the referencePicker group', () => {
    for (const source of [zhSource, enSource]) {
      const start = source.indexOf('\n  referencePicker: {')
      expect(start, 'referencePicker group must exist').toBeGreaterThan(-1)
      const body = source.slice(start, source.indexOf('\n  },', start))
      expect(body).toMatch(/^\s{4}trigger:/m)
    }
  })

  it('carries the Chinese screen word and an English counterpart', () => {
    expect(zhSource).toMatch(/trigger:\s*'插入引用'/) // no-cjk-keep: pins the shipped zh screen wording
    expect(enSource).toMatch(/trigger:\s*'Insert reference'/)
  })
})
