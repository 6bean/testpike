/**
 * Batch progress buckets on the AI generation page: a row parked on a clarify
 * card (status 6) must land in its own awaiting bucket. The server publishes
 * the bucket and the page renders it; the page never derives the count by
 * subtraction, and both locale tracks carry the caption.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const view = readFileSync(new URL('../../src/views/ai/AiGenerateView.vue', import.meta.url), 'utf8')
const api = readFileSync(new URL('../../src/api/ai.ts', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

describe('batch progress awaiting bucket', () => {
  it('mirrors the server awaiting count on the batch aggregate', () => {
    const batchBlock = api.slice(api.indexOf('export interface AiBatch {'), api.indexOf('items: AiBatchItem[]'))
    expect(batchBlock).toMatch(/awaiting:\s*number/)
  })

  it('renders the awaiting count from the server field', () => {
    expect(view).toContain('data-test="ai-gen-batch-awaiting-count"')
    expect(view).toContain('t(\'aiGenerate.awaitingCount\', { n: batch.awaiting })')
    // no second copy of the bucket arithmetic on this page
    expect(view).not.toMatch(/total\s*-\s*\(batch\.done/)
  })

  it('carries the caption on both language tracks', () => {
    for (const track of [zh, en]) {
      expect(track).toMatch(/awaitingCount:\s*'[^']*\{n\}[^']*'/)
    }
  })
})
