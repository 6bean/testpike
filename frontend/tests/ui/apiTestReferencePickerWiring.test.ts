/**
 * API console wiring contract for the shared insert-reference door.
 *
 * The request console (url path, request body, inherited header rows) must
 * consume the shared ReferencePicker instead of a private chip list, and the
 * console gate in common StepVariableContract only resolves ENV/DATA/CRED at
 * dispatch time, so the host allow list must stay inside that grammar — an
 * offered tab the executor cannot resolve would be a dead path. Guarantees:
 *  1. Behavioural: the allow list trims every other tab even when the picker
 *     model could otherwise show them.
 *  2. Wiring (source level): the view imports and mounts the shared door,
 *     tracks the last focused field as the insertion slot, and routes the
 *     emitted token to exactly that field by appending it.
 *  3. Honesty: no private token invention, no login-state binding consumer,
 *     and the trigger label stays in the shared bilingual group.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { visibleTabs } from '../../src/utils/referencePickerModel'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')
const view = read('src/views/apitest/ApiTestView.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')

describe('console tab allow list stays inside the dispatch grammar', () => {
  it('offers only the resolvable console sources', () => {
    const tabs = visibleTabs(
      { varCount: 3, globalKeys: ['g1'], runKeys: ['r1'] },
      ['ENV', 'DATA', 'CRED'],
    )
    expect(tabs).toEqual(['ENV', 'DATA', 'CRED'])
  })

  it('never leaks step-scoped or login tabs into the console', () => {
    const tabs = visibleTabs(
      { varCount: 3, globalKeys: ['g1'], runKeys: ['r1'] },
      ['ENV', 'DATA', 'CRED'],
    )
    for (const leaked of ['VAR', 'GLOBAL', 'RUN', 'SESSION', 'ELEM']) {
      expect(tabs).not.toContain(leaked)
    }
  })
})

describe('ApiTestView consumes the shared door with a focus slot', () => {
  it('imports and mounts the shared picker component', () => {
    expect(view).toContain("import ReferencePicker from '@/components/ReferencePicker.vue'")
    expect(view).toMatch(/<ReferencePicker[\s\S]*?v-model="refPickerVisible"/)
    expect(view).toMatch(/:sources="AP_CONSOLE_SOURCES"/)
    expect(view).toMatch(/:project-id="projectId \?\? 0"/)
  })

  it('declares the console allow list without unresolvable sources', () => {
    expect(view).toMatch(/const AP_CONSOLE_SOURCES: ReferenceSource\[\] = \['ENV', 'DATA', 'CRED'\]/)
    expect(view).not.toMatch(/AP_CONSOLE_SOURCES[^;\n]*'SESSION'/)
    expect(view).not.toMatch(/AP_CONSOLE_SOURCES[^;\n]*'ELEM'/)
    expect(view).not.toMatch(/AP_CONSOLE_SOURCES[^;\n]*'VAR'/)
    expect(view).not.toMatch(/@bind-session=/)
  })

  it('tracks the last focused url/body/header field as the insertion slot', () => {
    expect(view).toMatch(/const refTarget = ref<RefTarget \| null>\(null\)/)
    expect(view).toMatch(/@focus="refTarget = \{ kind: 'url' \}"/)
    expect(view).toMatch(/@focus="refTarget = \{ kind: 'body' \}"/)
    expect(view).toMatch(/@focus="refTarget = \{ kind: 'header', index: idx, part: 'name' \}"/)
    expect(view).toMatch(/@focus="refTarget = \{ kind: 'header', index: idx, part: 'value' \}"/)
  })

  it('drives target-ready from the focus slot instead of a constant', () => {
    expect(view).toMatch(/:target-ready="refTarget !== null"/)
    expect(view).not.toMatch(/:target-ready="true"/)
  })

  it('routes the emitted token to the focused field only', () => {
    const handler = view.slice(view.indexOf('function onReferenceInsert'))
    expect(handler, 'handler must exist').not.toBe(view)
    const body = handler.slice(0, 900)
    expect(body).toContain('refTarget.value')
    expect(body).toContain('formUrlPath.value')
    expect(body).toContain('formBody.value')
    expect(body).toContain('defaultsHeaderRows.value')
  })

  it('offers door triggers labelled from the shared locale group', () => {
    expect(view).toContain("data-test=\"apitest-insert-ref-btn\"")
    expect(view).toContain("data-test=\"apitest-defaults-insert-ref-btn\"")
    const triggers = view.match(/t\('referencePicker\.trigger'\)/g) ?? []
    expect(triggers.length).toBeGreaterThanOrEqual(2)
    expect(view).not.toMatch(/openReferencePicker[^]*?const token = '/)
  })

  it('never invents private token text in the host', () => {
    expect(view).not.toContain("'{{ENV:")
    expect(view).not.toContain('`{{')
  })
})

describe('trigger label group is shared and bilingual', () => {
  it('referencePicker group exists in both locales with a trigger key', () => {
    for (const source of [zhSource, enSource]) {
      const start = source.indexOf('\n  referencePicker: {')
      expect(start, 'referencePicker group must exist').toBeGreaterThan(-1)
      const body = source.slice(start, source.indexOf('\n  },', start))
      expect(body).toMatch(/^\s{4}trigger:/m)
    }
  })
})
