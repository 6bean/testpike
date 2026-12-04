import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

const read = (p: string) => readFileSync(resolve(process.cwd(), p), 'utf8')

/**
 * The generator function registry grows with the platform, so both pickers
 * (step tree insert menu and tool form function select) must narrow on the
 * server through one shared keyword channel instead of shipping the whole
 * catalog to every dropdown open.
 */
describe('genkit catalog remote search', () => {
  it('api forwards a trimmed keyword and omits blanks', () => {
    const src = read('src/api/dataFactory.ts')
    expect(src).toContain('export function getGenkitCatalog(keyword?: string)')
    expect(src).toContain('params.keyword = needle')
    expect(src).toContain("url: '/data-factories/genkit-catalog'")
  })

  it('tool function picker narrows remotely and keeps the chosen hint', () => {
    const src = read('src/views/tool/ToolListView.vue')
    expect(src).toContain(':remote-method="searchGenkitCatalog"')
    expect(src).toContain('await getGenkitCatalog(keyword)')
    expect(src).toContain('selectedFnRow.value && selectedFnRow.value.name === name')
  })

  it('step tree generator picker shares the same narrowing channel', () => {
    const src = read('src/components/StepTree.vue')
    expect(src).toContain(':remote-method="searchGenCatalog"')
    expect(src).toContain('await getGenkitCatalog(keyword)')
  })
})
