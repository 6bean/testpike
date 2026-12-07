/**
 * Appauto message-key locale coverage contract.
 *
 * Every `withMessageKey("appauto...")` literal the backend can emit must be
 * renderable by the single-source frontend resolver: `resolveBizMessage` looks
 * the key up under the `errors.` tree in the active locale and otherwise falls
 * back to the backend message. A key that only exists at the root locale tree
 * (or nowhere) silently degrades the Chinese UI to the English backend text.
 *
 * The checks below walk the backend source instead of a hand-kept list so a new
 * key cannot land without its zh/en pair.
 */
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { setLocale } from '@/utils/i18n'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'
import { collectMessageKeysFromJava, findUnresolvedLocaleKeys, flattenLocaleKeys } from './messageKeyScan'

const here = path.dirname(fileURLToPath(import.meta.url))
const repoRoot = path.resolve(here, '../../..')
const backendRoot = path.join(repoRoot, 'core/src/main/java')

const backendKeys = [...collectMessageKeysFromJava(backendRoot, /withMessageKey\("(appauto\.[^"]+)"/g)].sort()
const FALLBACK = 'fallback-sentinel'
const PARAMS = ['alpha', 'beta', 'gamma', 'delta', 'epsilon', 'zeta']

describe('appauto message-key locale coverage', () => {
  it('scans a non-empty backend key set', () => {
    expect(backendKeys.length).toBeGreaterThanOrEqual(168)
  })

  it('resolves every backend key through the errors tree in zh-CN', () => {
    setLocale('zh-CN')
    const misses = findUnresolvedLocaleKeys(backendKeys, FALLBACK, PARAMS)
    expect(misses).toEqual([])
  })

  it('resolves every backend key through the errors tree in en-US', () => {
    setLocale('en-US')
    const misses = findUnresolvedLocaleKeys(backendKeys, FALLBACK, PARAMS)
    expect(misses).toEqual([])
  })

  it('keeps the errors.appauto subtree key sets identical across locales', () => {
    const zhKeys = flattenLocaleKeys((zhLocale as { errors: Record<string, unknown> }).errors.appauto as Record<string, unknown>).sort()
    const enKeys = flattenLocaleKeys((enLocale as { errors: Record<string, unknown> }).errors.appauto as Record<string, unknown>).sort()
    expect(enKeys).toEqual(zhKeys)
    expect(zhKeys.length).toBeGreaterThanOrEqual(backendKeys.length)
  })
})
