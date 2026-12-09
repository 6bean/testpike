/**
 * Favorites empty-state truth contract (model-access rescore finding D11, R63).
 *
 * The dashboard hint may only name pages that really exist as sidebar leaves
 * (menuStructure is the single source) and really host the star control, so
 * following the words on screen cannot dead-end the user. The Requirement
 * Points page keeps the favorite entity type in the API but ships no star on
 * its list, so it must stay out of the guide sentence until it does.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const root = resolve(__dirname, '../..')
const zhSrc = readFileSync(resolve(root, 'src/utils/locales/zh-CN.ts'), 'utf8')
const enSrc = readFileSync(resolve(root, 'src/utils/locales/en-US.ts'), 'utf8')
const menuSrc = readFileSync(resolve(root, 'src/config/menuStructure.ts'), 'utf8')

/** Direct string keys of a top-level locale section (depth-aware, no nested tips). */
function sectionDirectKeys(src: string, section: string): Record<string, string> {
  const start = src.match(new RegExp(`\\n  ${section}: \\{`))
  if (!start || start.index === undefined) throw new Error(`${section} section not found`)
  let i = start.index + start[0].length
  let depth = 1
  const out: Record<string, string> = {}
  while (i < src.length && depth > 0) {
    const c = src[i]
    if (c === '{') depth += 1
    else if (c === '}') depth -= 1
    else if (depth === 1 && c === '\n') {
      const m = src.slice(i).match(/^\s*(\w+): '([^']*)'/)
      if (m) out[m[1]] = m[2]
    }
    i += 1
  }
  return out
}

const zhLayout = sectionDirectKeys(zhSrc, 'layout')
const enLayout = sectionDirectKeys(enSrc, 'layout')
const leafTitlesZh = new Set(
  [...menuSrc.matchAll(/titleKey: 'layout\.(\w+)'/g)].map((m) => zhLayout[m[1]]).filter(Boolean),
)
const leafTitlesEn = new Set(
  [...menuSrc.matchAll(/titleKey: 'layout\.(\w+)'/g)].map((m) => enLayout[m[1]]).filter(Boolean),
)

const zhHint = zhSrc.match(/noFavoriteHint: '([^']*)'/)![1]
const enHint = enSrc.match(/noFavoriteHint: '([^']*)'/)![1]

describe('favorite empty-state guide tells the truth', () => {
  it('every zh page quoted in the hint is a real sidebar leaf name', () => {
    const quoted = [...zhHint.matchAll(/\u300c([^\u300d]+)\u300d/g)].map((m) => m[1])
    expect(quoted.length).toBeGreaterThanOrEqual(3)
    for (const name of quoted) expect(leafTitlesZh.has(name), `${name} is not a menu leaf`).toBe(true)
  })

  it('the requirement page stays out until its list actually ships a star', () => {
    const reqList = readFileSync(resolve(root, 'src/views/requirement/RequirementListView.vue'), 'utf8')
    expect(reqList, 'star must really exist before the guide can name this page').not.toContain('FavoriteButton')
    expect(zhHint).not.toContain('需求点管理') // no-cjk-keep: quoted page name under test
    expect(enHint).not.toContain('Requirements')
  })

  it('the pages the hint names do host the star control', () => {
    expect(zhHint).toContain('项目管理') // no-cjk-keep: quoted page name under test
    expect(zhHint).toContain('缺陷库') // no-cjk-keep: quoted page name under test
    expect(zhHint).toContain('用例管理') // no-cjk-keep: quoted page name under test
    expect(enHint).toContain('Projects')
    expect(enHint).toContain('Defects')
    expect(enHint).toContain('Test Cases')
    for (const f of [
      'src/views/project/ProjectListView.vue',
      'src/views/defect/DefectListView.vue',
      'src/views/case/CaseDetailView.vue',
    ]) {
      expect(readFileSync(resolve(root, f), 'utf8'), f).toContain('FavoriteButton')
    }
  })
})
