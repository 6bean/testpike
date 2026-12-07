/**
 * Admin-bridge message-key locale coverage contract (owner-door refusals).
 *
 * The admin bridge emits a stable `message_key` beside the English fallback
 * `msg` for its refusal sentences. The single-source frontend resolver
 * (`resolveBizMessage`) looks the key up under the `errors.` tree of the
 * active locale; a key that only exists in one locale (or under a different
 * path) silently degrades the Chinese UI to the English backend text, which
 * breaks the content-language split rule for user-visible copy.
 *
 * The checks walk the admin backend source instead of a hand-kept list, so a
 * new keyed refusal cannot land without its zh/en pair. The explore-owner
 * sentence is additionally pinned to its rendered zh/en wording because the
 * report ticket observed the English fallback on a zh session.
 */
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { resolveBizMessage } from '@/utils/bizErrorLocale'
import { setLocale } from '@/utils/i18n'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'
import { collectMessageKeysFromJava, findUnresolvedLocaleKeys, flattenLocaleKeys } from './messageKeyScan'

const here = path.dirname(fileURLToPath(import.meta.url))
const repoRoot = path.resolve(here, '../../..')
const adminRoot = path.join(repoRoot, 'admin/src/main/java')

const backendKeys = [...collectMessageKeysFromJava(adminRoot, /withMessageKey\("([^"]+)"/g)].sort()
const FALLBACK = 'fallback-sentinel'
const PARAMS = ['alpha', 'beta', 'gamma', 'delta', 'epsilon', 'zeta']
const OWNER_KEY = 'admin.exploreCancelNeedsOwner'

describe('admin message-key locale coverage', () => {
  it('scans a non-empty admin key set including the explore owner door', () => {
    expect(backendKeys.length).toBeGreaterThanOrEqual(57)
    expect(backendKeys).toContain(OWNER_KEY)
  })

  it('resolves every admin key through the errors tree in zh-CN', () => {
    setLocale('zh-CN')
    const misses = findUnresolvedLocaleKeys(backendKeys, FALLBACK, PARAMS)
    expect(misses).toEqual([])
  })

  it('resolves every admin key through the errors tree in en-US', () => {
    setLocale('en-US')
    const misses = findUnresolvedLocaleKeys(backendKeys, FALLBACK, PARAMS)
    expect(misses).toEqual([])
  })

  it('keeps the errors.admin subtree key sets identical across locales', () => {
    const zhKeys = flattenLocaleKeys((zhLocale as { errors: Record<string, unknown> }).errors.admin as Record<string, unknown>).sort()
    const enKeys = flattenLocaleKeys((enLocale as { errors: Record<string, unknown> }).errors.admin as Record<string, unknown>).sort()
    expect(enKeys).toEqual(zhKeys)
    // The admin bridge may also emit keys owned by other subtrees (they live
    // beside the service that defines them); only the admin.* family is
    // accounted against this subtree here.
    const adminFamily = backendKeys.filter((k) => k.startsWith('admin.'))
    expect(adminFamily.length).toBeGreaterThanOrEqual(1)
    const misses = adminFamily.filter((k) => !zhKeys.includes(k.slice('admin.'.length)))
    expect(misses).toEqual([])
  })

  it('renders the explore owner refusal as Chinese prose on a zh session', () => {
    setLocale('zh-CN')
    const zh = resolveBizMessage(
      { message_key: OWNER_KEY, msg: 'Only the creator of an exploration session' },
      'fallback',
    )
    // The rendered screen copy itself must be Chinese prose on a zh session.
    expect(zh).toContain('仅探索会话的创建人') // no-cjk-keep: zh screen-copy assertion
    expect(zh).toMatch(/[\u4e00-\u9fff]/)
    expect(zh).not.toContain('Only the creator')
  })

  it('renders the explore owner refusal as English prose on an en session', () => {
    setLocale('en-US')
    const en = resolveBizMessage(
      { message_key: OWNER_KEY, msg: 'fallback-ignored-because-key-resolves' },
      'fallback',
    )
    expect(en).toContain('creator')
    expect(en).toContain('Role Management')
  })
})
