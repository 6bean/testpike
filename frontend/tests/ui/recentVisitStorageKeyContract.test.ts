/**
 * Recent-visit ledger key contract.
 *
 * The composable shipped with the display mask as its localStorage key (the
 * open-source scrub had replaced the literal), which reads as redacted data and
 * breaks the tp_ namespacing every other local store follows. This pins the
 * repaired shape: a namespaced key plus a one-time move off the masked key, so a
 * future scrub or rename cannot silently drop a user's recent list.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const src = readFileSync(
  resolve(__dirname, '../../src/composables/useRecentVisits.ts'),
  'utf8',
)

describe('recent visit storage key', () => {
  it('uses a namespaced literal, never the mask', () => {
    const key = src.match(/const STORAGE_KEY = '([^']*)'/)
    expect(key, 'STORAGE_KEY literal missing').not.toBeNull()
    expect(key![1]).toMatch(/^tp_[a-z][a-z0-9_]*$/)
    expect(key![1].includes('*')).toBe(false)
  })

  it('keeps the masked legacy key out of the shipped literal and migrates once', () => {
    const legacy = src.match(/const LEGACY_MASK_KEY = ([^\n]+)/)
    expect(legacy, 'legacy mask constant missing').not.toBeNull()
    expect(legacy![1]).toContain('repeat(3)')
    expect(src).toContain('migrateLegacyKey()')
    // The move must be guarded: an existing ledger is never overwritten.
    expect(src).toMatch(/if \(!current\) localStorage\.setItem\(STORAGE_KEY, legacy\)/)
  })
})
