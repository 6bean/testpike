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
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { resolveBizMessage } from '@/utils/bizErrorLocale'
import { setLocale } from '@/utils/i18n'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'

const here = path.dirname(fileURLToPath(import.meta.url))
const repoRoot = path.resolve(here, '../../..')
const backendRoot = path.join(repoRoot, 'core/src/main/java')

function collectBackendKeys(dir: string, acc: Set<string> = new Set()): Set<string> {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) {
      collectBackendKeys(full, acc)
      continue
    }
    if (!entry.name.endsWith('.java')) continue
    const text = fs.readFileSync(full, 'utf8')
    for (const match of text.matchAll(/withMessageKey\("(appauto\.[^"]+)"/g)) {
      acc.add(match[1])
    }
  }
  return acc
}

function flatten(node: Record<string, unknown>, prefix = '', acc: string[] = []): string[] {
  for (const [key, value] of Object.entries(node)) {
    const next = prefix ? `${prefix}.${key}` : key
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      flatten(value as Record<string, unknown>, next, acc)
    } else {
      acc.push(next)
    }
  }
  return acc
}

const backendKeys = [...collectBackendKeys(backendRoot)].sort()
const FALLBACK = 'fallback-sentinel'
const PARAMS = ['alpha', 'beta', 'gamma', 'delta', 'epsilon', 'zeta']

describe('appauto message-key locale coverage', () => {
  it('scans a non-empty backend key set', () => {
    expect(backendKeys.length).toBeGreaterThanOrEqual(168)
  })

  it('resolves every backend key through the errors tree in zh-CN', () => {
    setLocale('zh-CN')
    const misses = backendKeys.filter((key) => {
      const text = resolveBizMessage(
        { message_key: key, params: PARAMS, msg: FALLBACK },
        FALLBACK,
      )
      return text === FALLBACK || text.includes('{0}')
    })
    expect(misses).toEqual([])
  })

  it('resolves every backend key through the errors tree in en-US', () => {
    setLocale('en-US')
    const misses = backendKeys.filter((key) => {
      const text = resolveBizMessage(
        { message_key: key, params: PARAMS, msg: FALLBACK },
        FALLBACK,
      )
      return text === FALLBACK || text.includes('{0}')
    })
    expect(misses).toEqual([])
  })

  it('keeps the errors.appauto subtree key sets identical across locales', () => {
    const zhKeys = flatten((zhLocale as { errors: Record<string, unknown> }).errors.appauto as Record<string, unknown>).sort()
    const enKeys = flatten((enLocale as { errors: Record<string, unknown> }).errors.appauto as Record<string, unknown>).sort()
    expect(enKeys).toEqual(zhKeys)
    expect(zhKeys.length).toBeGreaterThanOrEqual(backendKeys.length)
  })
})
