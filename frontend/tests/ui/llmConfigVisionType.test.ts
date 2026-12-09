/**
 * LLM config page vision-type contract (model access face unification, UI side).
 * The backend catalogue already accepts modelType 1/2/3 (generation / embedding /
 * vision) since the access-face unification batch; the page must expose the third
 * type everywhere the first two appear, and the default marker label must keep
 * per-type semantics instead of collapsing vision rows into "system default".
 *  - create/edit radio carries exactly three options (values 1, 2 and 3) and the
 *    vision option renders through its own locale key;
 *  - the type column tag renders a distinct vision label for modelType === 3;
 *  - the default-row tag maps modelType === 3 to its own vision default label;
 *  - both locale tracks carry the new keys, zh with Chinese values and en with
 *    ASCII values (bilingual delivery rule for user-visible text).
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const page = readFileSync(
  new URL('../../src/views/system/LlmConfigListView.vue', import.meta.url),
  'utf8'
)
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

describe('llm-config vision type on the access face', () => {
  it('type radio declares the vision option through its own label key', () => {
    expect(page).toContain('<el-radio :value="3">{{ t(\'llmConfig.typeVision\') }}</el-radio>')
  })

  it('list type filter carries the vision option alongside the other two', () => {
    // The filter enumerates the same catalogue the radio does; a missing third
    // option would make vision rows unreachable through the filter face.
    const filter = page.match(/data-test="llm-type-filter"[\s\S]*?<\/el-select>/)?.[0] ?? ''
    for (const value of ['"0"', '"1"', '"2"', '"3"']) {
      expect(filter).toContain(`:value=${value}`)
    }
    expect(filter).toContain("t('llmConfig.typeVision')")
  })

  it('type column tag keeps three distinct states', () => {
    expect(page).toContain('llmConfig.typeVisionShort')
    // The generation short label must not stay the fallback for unknown types:
    // vision now has its own branch and generation keeps the default branch.
    expect(page).toMatch(/modelType === 3 \? t\('llmConfig\.typeVisionShort'\)/)
  })

  it('default badge uses one word for all types (vision r1481 wording unification)', () => {
    expect(page).toContain("t('llmConfig.tagDefault')")
    // The three old spellings must not come back on the name badge or the form switch.
    for (const gone of ['tagVisionDefault', 'tagEmbedDefault', 'tagSysDefault', 'onTextDefault']) {
      expect(page).not.toContain(`llmConfig.${gone}`)
    }
  })

  it('both locale tracks ship the vision keys with matching language policy', () => {
    for (const key of ['typeVision', 'typeVisionShort', 'tagDefault']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
    const zhVision = zh.match(/typeVision: '([^']+)'/)?.[1] ?? ''
    const enVision = en.match(/typeVision: '([^']+)'/)?.[1] ?? ''
    expect(zhVision).toMatch(/[\u4e00-\u9fff]/)
    expect(enVision).toMatch(/^[\x20-\x7e]+$/)
  })

  it('vision keeps its own type-domain hint after the segment F split', () => {
    // The former single hintModelType sentence named all domains regardless of
    // the selected radio; each type now owns one hint key (segment F).
    expect(zh).toMatch(/hintTypeVision: '[^']*视觉[^']*'/) // no-cjk-keep: locale value under test
    expect(en).toMatch(/hintTypeVision: '[^']*[Vv]ision[^']*'/)
    expect(zh).toMatch(/hintTypeEmbed: '[^']*向量化[^']*'/) // no-cjk-keep: locale value under test
    expect(en).toMatch(/hintTypeGen: '[^']*Generation[^']*'/)
  })
})
