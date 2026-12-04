// Project model binding dangling-notice contract: the project detail
// "model" tab must surface a dangling binding (project still references a
// deleted model config row) with the three-element error guidance shape —
// reason naming the bound id, a fix entry that is actually on this screen,
// and a one-click focus action on the selector. Also pins the
// read-projection flag plumbing from the admin DTO through the api module
// into the view state, and the zh/en locale pair for the notice.
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { lookupLocale } from '../_localeLookup'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const SRC = join(dirname(fileURLToPath(import.meta.url)), '../../src')

function read(rel: string): string {
  return readFileSync(join(SRC, rel), 'utf-8')
}

describe('project model binding dangling notice', () => {
  const apiText = read('api/llmConfig.ts')
  const vueText = read('views/project/ProjectDetailView.vue')

  it('exposes configRowMissing on the project binding view type', () => {
    const block = apiText.slice(
      apiText.indexOf('export interface ProjectLlmConfigView'),
      apiText.indexOf('export interface ProjectLlmConfigView') + 400
    )
    expect(block).toMatch(/configRowMissing:\s*boolean/)
  })

  it('mirrors the projection flag into view state on load and on save', () => {
    expect(vueText).toMatch(/llmConfigMissing\.value\s*=\s*view\.configRowMissing\s*===\s*true/)
    // Both read paths (load + save receipt) must refresh the flag.
    const assignments = vueText.match(/llmConfigMissing\.value\s*=\s*view\.configRowMissing\s*===\s*true/g) || []
    expect(assignments.length).toBeGreaterThanOrEqual(2)
  })

  it('renders a dangling notice anchored for E2E and names the bound id', () => {
    expect(vueText).toContain('data-test="llm-config-dangling"')
    const branch = vueText.slice(
      vueText.indexOf('data-test="llm-config-dangling"'),
      vueText.indexOf('data-test="llm-config-dangling"') + 400
    )
    expect(branch).toContain("t('project.llmDangling'")
    expect(branch).toMatch(/llmConfigId/)
  })

  it('offers a one-click fix action that focuses the selector', () => {
    expect(vueText).toContain('data-test="llm-config-dangling-fix"')
    expect(vueText).toMatch(/llmSelectRef/)
    expect(vueText).toMatch(/\.focus\(\)/)
  })

  it('keeps the normal selected-model branch ahead of the dangling branch', () => {
    const normalIdx = vueText.indexOf('data-test="llm-config-name"')
    const danglingIdx = vueText.indexOf('data-test="llm-config-dangling"')
    const noneIdx = vueText.indexOf("t('project.llmNotSelected')")
    expect(normalIdx).toBeGreaterThan(-1)
    expect(danglingIdx).toBeGreaterThan(normalIdx)
    expect(noneIdx).toBeGreaterThan(danglingIdx)
  })

  it('carries the notice copy in both locales with the id placeholder', () => {
    const zh = lookupLocale(zhCN, 'project.llmDangling')
    const en = lookupLocale(enUS, 'project.llmDangling')
    expect(typeof zh).toBe('string')
    expect(typeof en).toBe('string')
    expect(zh as string).toContain('{id}')
    expect(en as string).toContain('{id}')
    // The fix entry must be named on screen (selector + save button), not
    // left as a bare error statement.
    expect(zh as string).toContain('下拉框')  // no-cjk-keep: asserts the zh notice names the on-screen fix entry
    expect((en as string).toLowerCase()).toContain('dropdown')
  })
})
