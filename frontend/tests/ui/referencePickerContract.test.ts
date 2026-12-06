/**
 * Reference picker contract (shared insertion door).
 *
 * The picker is the single door through which every editable surface gets a
 * reference token. Two families of guarantees:
 *  1. Behavioural: the pure model maps each source tab to the canonical
 *     token shape of the single source (referenceForms) — the exact shape the
 *     backend save gate accepts. The login-state tab never yields text; it
 *     yields a bind intent. Conditional tabs only exist when the step
 *     actually has such references.
 *  2. Wiring (source level): the component consumes the single source rather
 *     than inventing token shapes, reads the six live list doors (so key
 *     lists always match the database), keeps every on-screen string in the
 *     bilingual locale, and the screen copy follows the approved display
 *     words (no raw placeholder syntax, no internal namespace words).
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  elemRows,
  envRows,
  credRows,
  dataRows,
  filterRows,
  insertableToken,
  sessionRows,
  varRows,
  visibleTabs,
} from '../../src/utils/referencePickerModel'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')
const modelSource = read('src/utils/referencePickerModel.ts')
const vueSource = read('src/components/ReferencePicker.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')

/** Pull the referencePicker object literal out of a locale module. */
function localeGroup(source: string): string {
  const start = source.indexOf('\n  referencePicker: {')
  expect(start, 'referencePicker locale group must exist').toBeGreaterThan(-1)
  let depth = 0
  let i = source.indexOf('{', start)
  for (; i < source.length; i++) {
    if (source[i] === '{') depth++
    else if (source[i] === '}') {
      depth--
      if (depth === 0) break
    }
  }
  return source.slice(start, i + 1)
}

function groupKeys(group: string): string[] {
  return [...group.matchAll(/^ {4,8}([A-Za-z][A-Za-z0-9]*):/gm)].map((m) => m[1]).sort()
}

describe('reference picker model (canonical shapes through one door)', () => {
  it('maps each source to the exact double-brace shape of the save gate', () => {
    expect(insertableToken('ENV', 'BASE_URL')).toBe('{{ENV:BASE_URL}}')
    expect(insertableToken('DATA', 'brand_code')).toBe('{{DATA:brand_code}}')
    expect(insertableToken('CRED', 'erp_prod')).toBe('{{CRED:erp_prod}}')
    expect(insertableToken('VAR', 'order.id-1')).toBe('{{VAR:order.id-1}}')
    expect(insertableToken('ELEM', 'login-btn')).toBe('{{ELEM:login-btn}}')
    expect(insertableToken('GLOBAL', 'tenant')).toBe('{{GLOBAL:tenant}}')
    expect(insertableToken('RUN', 'batch')).toBe('{{RUN:batch}}')
  })

  it('login states are a bind intent, never a textual token', () => {
    expect(insertableToken('SESSION', 'erp-admin')).toBeNull()
  })

  it('keys the save gate would reject are never offered as tokens', () => {
    expect(insertableToken('ENV', 'bad.key')).toBeNull()
    expect(insertableToken('DATA', '  ')).toBeNull()
    expect(insertableToken('VAR', '.leading')).toBeNull()
  })

  it('the model builds tokens only through the single source', () => {
    expect(modelSource).toContain("from './referenceForms'")
    expect(modelSource).toContain('referenceToken(')
    // No hand-rolled brace concatenation anywhere in the model or the door.
    expect(modelSource).not.toMatch(/`\{\{/)
    expect(vueSource).not.toMatch(/`\{\{/)
  })

  it('env rows expose the config keys of every project environment', () => {
    const rows = envRows([
      { name: 'dev', configJson: '{"BASE_URL":"x","TIMEOUT":30}' },
      { name: 'qa', configJson: '{"BASE_URL":"y"}' },
      { name: 'broken', configJson: '{not json' },
    ] as never)
    expect(rows.map((r) => r.key).sort()).toEqual(['BASE_URL', 'TIMEOUT'])
  })

  it('data/cred/element/session/var rows map the live list doors', () => {
    expect(dataRows([{ name: 'brand' }, { name: 'bad.key' }] as never)).toEqual([
      { key: 'brand', label: 'brand' },
    ])
    expect(credRows([{ credKey: 'erp_prod', name: 'ERP prod' }] as never)).toEqual([
      { key: 'erp_prod', label: 'ERP prod' },
    ])
    expect(varRows(['total', '  '])).toEqual([{ key: 'total', label: 'total' }])
    expect(elemRows([{ pageKey: 'login', elements: [{ name: 'login-btn' }] }] as never)).toEqual([
      { key: 'login-btn', label: 'login-btn', sub: 'login' },
    ])
    const sessions = sessionRows([{ id: 7, stateName: 'erp-admin' }] as never)
    expect(sessions).toEqual([{ key: 'erp-admin', label: 'erp-admin', id: 7 }])
  })

  it('every tab with a confirmed-empty source stays off screen (T939)', () => {
    // Counts are the live list-door results; a missing count means the read
    // has not landed (or failed) and must NOT pretend the source is empty.
    const allFull = visibleTabs({
      varCount: 1,
      globalKeys: ['tenant'],
      runKeys: ['batch'],
      remoteCounts: { ENV: 2, DATA: 1, CRED: 1, SESSION: 1, ELEM: 1 },
    })
    expect(allFull).toEqual(['ENV', 'DATA', 'CRED', 'VAR', 'SESSION', 'ELEM', 'GLOBAL', 'RUN'])
    const credOnly = visibleTabs({
      varCount: 0,
      globalKeys: [],
      runKeys: [],
      remoteCounts: { ENV: 0, DATA: 0, CRED: 3, SESSION: 0, ELEM: 0 },
    })
    expect(credOnly).toEqual(['CRED'])
    const emptyEverything = visibleTabs({
      varCount: 0,
      globalKeys: [],
      runKeys: [],
      remoteCounts: { ENV: 0, DATA: 0, CRED: 0, SESSION: 0, ELEM: 0 },
    })
    expect(emptyEverything).toEqual([])
  })

  it('unprobed sources keep their tab; step-scoped tabs follow the step', () => {
    // Before the probe lands the door shows a loading state, so this legacy
    // shape (no remoteCounts) must still offer every primary source.
    const bare = visibleTabs({ varCount: 0, globalKeys: [], runKeys: [] })
    expect(bare).toEqual(['ENV', 'DATA', 'CRED', 'SESSION', 'ELEM'])
    const partialProbe = visibleTabs({
      varCount: 2,
      globalKeys: ['tenant'],
      runKeys: [],
      remoteCounts: { ENV: 0, DATA: 4 },
    })
    expect(partialProbe).toEqual(['DATA', 'CRED', 'VAR', 'SESSION', 'ELEM', 'GLOBAL'])
    // A step without step variables has no VAR tab either — empty source.
    const noVars = visibleTabs({
      varCount: 0,
      globalKeys: [],
      runKeys: [],
      remoteCounts: { ENV: 1, DATA: 1, CRED: 1, SESSION: 1, ELEM: 1 },
    })
    expect(noVars).not.toContain('VAR')
    // The allow list still trims everything the host cannot act on.
    expect(visibleTabs({ varCount: 3, globalKeys: ['g'], runKeys: [] }, ['ENV', 'DATA', 'CRED'])).toEqual([
      'ENV', 'DATA', 'CRED',
    ])
  })

  it('search narrows rows by key, label or sub without case', () => {
    const rows = [
      { key: 'BASE_URL', label: 'BASE_URL' },
      { key: 'login-btn', label: 'login-btn', sub: 'LoginPage' },
    ]
    expect(filterRows(rows, 'base').map((r) => r.key)).toEqual(['BASE_URL'])
    expect(filterRows(rows, 'page').map((r) => r.key)).toEqual(['login-btn'])
    expect(filterRows(rows, '')).toHaveLength(2)
  })
})

describe('reference picker wiring (one door, live lists, bilingual screen)', () => {
  it('the component is a dialog door that emits insert tokens and bind intents', () => {
    // The door consumes the model's insertableToken; it must not import the
    // brace pattern or build tokens itself.
    expect(vueSource).toContain("from '@/utils/referencePickerModel'")
    expect(vueSource).toContain('insertableToken')
    expect(vueSource).not.toContain("from '@/utils/referenceForms'")
    expect(vueSource).toContain("emit('insert'")
    expect(vueSource).toContain("emit('bindSession'")
    expect(vueSource).toContain('data-test="reference-picker"')
  })

  it('key lists come from the live doors, never a hard-coded catalog', () => {
    for (const door of [
      'getProjectEnvs',
      'listDataFactories',
      'listCredentials',
      'listSessionStates',
      'webElementPages',
    ]) {
      expect(vueSource, `api door ${door} must be consumed`).toContain(door)
    }
  })

  it('the door carries the no-focus guidance (same semantics as the wizard chip)', () => {
    expect(vueSource).toContain('referencePicker.noTarget')
    expect(zhSource).toContain('请先聚焦') // no-cjk-keep: rendered zh locale sentence is the assertion subject
    expect(enSource).toMatch(/Focus the input/i)
  })

  it('no raw CJK lives inside the component (screen copy is locale-driven)', () => {
    expect(vueSource).not.toMatch(/[\u4e00-\u9fa5]/)
  })

  it('the screen never shows brace syntax or internal namespace words', () => {
    const zh = localeGroup(zhSource)
    const en = localeGroup(enSource)
    expect(zh).not.toMatch(/\{\{|\}\}/)
    expect(en).not.toMatch(/\{\{|\}\}/)
    for (const banned of ['命名空间', '保留头', '镜像']) { // no-cjk-keep: banned screen words are the assertion subject
      expect(zh, `banned internal word ${banned}`).not.toContain(banned)
    }
    for (const banned of ['namespace', 'reserved head', 'mirror']) {
      expect(en.toLowerCase(), `banned internal word ${banned}`).not.toContain(banned)
    }
  })

  it('tab display words follow the approved mapping table, both languages', () => {
    // The bilingual screen words are the assertion subject (approved display
    // mapping), so the zh lines keep their CJK text by design.
    expect(zhSource).toMatch(/env: *'环境参数'/) // no-cjk-keep: zh locale label is the assertion subject
    expect(zhSource).toMatch(/data: *'测试数据'/) // no-cjk-keep: zh locale label is the assertion subject
    expect(zhSource).toMatch(/cred: *'凭据'/) // no-cjk-keep: zh locale label is the assertion subject
    expect(zhSource).toMatch(/var: *'步骤变量'/) // no-cjk-keep: zh locale label is the assertion subject
    expect(zhSource).toMatch(/session: *'登录态'/) // no-cjk-keep: zh locale label is the assertion subject
    expect(zhSource).toMatch(/elem: *'页面元素'/) // no-cjk-keep: zh locale label is the assertion subject
    expect(enSource).toMatch(/env: *'Environment'/)
    expect(enSource).toMatch(/data: *'Test Data'/)
    expect(enSource).toMatch(/cred: *'Credentials'/)
    expect(enSource).toMatch(/var: *'Step Variables'/)
    expect(enSource).toMatch(/session: *'Login State'/)
    expect(enSource).toMatch(/elem: *'Page Elements'/)
  })

  it('the door probes the live doors before deciding tabs and guides when all are empty', () => {
    // Visibility must come from the same list doors (no second count API),
    // the door must not flash half-resolved tabs, and a fully empty project
    // gets guidance instead of an empty shell (error-state guidance rule).
    expect(vueSource).toContain('Promise.all')
    expect(vueSource).toContain('remoteCounts')
    expect(vueSource).toContain('data-test="ref-pick-loading"')
    expect(vueSource).toContain('referencePicker.allEmpty')
    expect(modelSource).not.toMatch(/count[A-Za-z]*\(.*api|\/count/i)
  })

  it('zh and en carry the exact same key set (bilingual in the same batch)', () => {
    expect(groupKeys(localeGroup(zhSource))).toEqual(groupKeys(localeGroup(enSource)))
  })

  it('the model is the only second token-shape consumer; nothing else re-declares the whitelist', () => {
    // referenceForms stays the single owner of the brace pattern.
    expect(modelSource).not.toMatch(/ALLOWED_TOKEN|ENV\|DATA\|CRED/)
  })
})
