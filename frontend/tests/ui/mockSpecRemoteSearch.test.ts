import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { mergeRemoteOptions } from '@/utils/selectorRemote'

/**
 * Contract-version pickers search on the server.
 *
 * Both doors (the shared stub wizard's contract table and the bulk
 * data-enrichment dialog's version picker) used to read one fixed first page,
 * so a contract version that fell outside it could not be reached at all. The
 * list door now takes a name keyword, and the two pickers must send it while
 * typing — this contract pins the wiring plus the two behaviours a narrowed
 * page must keep: the picked row survives (label never vanishes) and stale
 * responses never overwrite a newer page.
 */

const root = resolve(__dirname, '../../src')
const wizardSrc = readFileSync(resolve(root, 'components/mock/MockStubDirectWizard.vue'), 'utf8')
const docsSrc = readFileSync(resolve(root, 'views/mock/MockDocsView.vue'), 'utf8')
const apiSrc = readFileSync(resolve(root, 'api/apiSpec.ts'), 'utf8')
const zhSrc = readFileSync(resolve(root, 'utils/locales/zh-CN.ts'), 'utf8')
const enSrc = readFileSync(resolve(root, 'utils/locales/en-US.ts'), 'utf8')

/** segment out one nested locale object by key, so tests can pin which block a key lives in. */
function blockOf(src: string, key: string): string {
  const open = new RegExp(`\\n(\\s+)${key}: \\{\\n`).exec(src)
  if (open === null) return ''
  const indent = open[1]
  const start = open.index
  const end = src.indexOf(`\n${indent}},`, start)
  return src.slice(start, end < 0 ? src.length : end)
}

describe('contract version remote search wiring', () => {
  it('the list door carries the name keyword to the server', () => {
    expect(apiSrc).toContain('keyword?: string')
    expect(apiSrc).toContain('/api-specs')
  })

  it('stub wizard sends the keyword, guards response order and merges the pick', () => {
    expect(wizardSrc).toContain('import { mergeRemoteOptions }')
    expect(wizardSrc).toContain('keyword: specKeyword.value.trim() || undefined')
    expect(wizardSrc).toContain('if (seq !== specSearchSeq) return')
    expect(wizardSrc).toContain('mergeRemoteOptions(page.list, pickedSpecId.value, specs.value)')
    expect(wizardSrc).toContain('data-test="stub-direct-spec-search"')
    expect(wizardSrc).toContain('data-test="stub-direct-spec-no-match"')
  })

  it('bulk dialog picker searches remotely and keeps the empty door honest', () => {
    expect(docsSrc).toContain('import { mergeRemoteOptions }')
    expect(docsSrc).toContain('keyword: keyword.trim() || undefined')
    expect(docsSrc).toContain(':remote-method="onBulkSpecRemote"')
    expect(docsSrc).toContain('mergeRemoteOptions(rows, bulkSpecId.value, bulkSpecRows.value)')
    // A narrowed keyword yielding zero hits is not "this project has no
    // contract": the repair door keys off the open-time availability flag.
    expect(docsSrc).toContain('v-else-if="!bulkSpecHasRows"')
    expect(docsSrc).not.toContain('v-else-if="!bulkSpecRows.length"')
  })

  it('both locales carry the search copy under the door that renders it', () => {
    // Presence alone is not enough: the keys once landed under `specImport`
    // while the stub wizard reads `stubImport`, so the screen showed raw key
    // paths at runtime while this test stayed green. Pin the owning block.
    for (const [label, src] of [['zh', zhSrc], ['en', enSrc]] as const) {
      const stubBlock = blockOf(src, 'stubImport')
      expect(stubBlock, `${label} missing stubImport block`).not.toBe('')
      for (const key of ['specSearchPh', 'specSearchNoMatch']) {
        expect(stubBlock, `${label} stubImport missing ${key}`).toContain(`${key}:`)
        expect(blockOf(src, 'specImport'), `${label} specImport must not carry ${key}`).not.toContain(
          `${key}:`,
        )
      }
      expect(blockOf(src, 'mockAi'), `${label} mockAi missing bulkSpecNoMatch`).toContain(
        'bulkSpecNoMatch:',
      )
    }
  })
})

describe('narrowed page keeps the picked contract', () => {
  interface SpecRow {
    id: number
    name: string
  }
  const rows: SpecRow[] = [
    { id: 1, name: 'order-service' },
    { id: 2, name: 'pay-service' },
  ]

  it('carries the selected row in front when the narrowed page omits it', () => {
    const merged = mergeRemoteOptions<SpecRow>([{ id: 9, name: 'order-service-v2' }], 2, rows)
    expect(merged.map((r) => r.id)).toEqual([2, 9])
  })

  it('does not invent a row for an unknown selection and keeps ids unique', () => {
    const merged = mergeRemoteOptions<SpecRow>(
      [{ id: 3, name: 'a' }, { id: 3, name: 'a-dup' }],
      77,
      rows,
    )
    expect(merged.map((r) => r.id)).toEqual([3])
  })
})
