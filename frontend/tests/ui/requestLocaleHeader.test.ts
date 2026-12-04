import { describe, expect, it } from 'vitest'
import { AxiosHeaders } from 'axios'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { applyLocaleHeader, localeStampedHeaders } from '@/api/request'
import { setLocale } from '@/utils/i18n'

const ROOT = fileURLToPath(new URL('../../', import.meta.url))

/**
 * Every axios road must stamp X-Locale with the live UI locale so the
 * backend renders refusals/errors in the same language (the server-side
 * localized rendering channel consumes payloads keyed by this header).
 */
describe('request locale header contract', () => {
  function stamped(): string | undefined {
    const config = { headers: new AxiosHeaders() } as never as Parameters<typeof applyLocaleHeader>[0]
    return applyLocaleHeader(config).headers['X-Locale'] as string | undefined
  }

  it('carries the current UI locale', () => {
    expect(setLocale('en-US')).toBe(true)
    expect(stamped()).toBe('en-US')
    expect(setLocale('zh-CN')).toBe(true)
    expect(stamped()).toBe('zh-CN')
  })

  it('reads the live value per request, not a one-time snapshot', () => {
    setLocale('zh-CN')
    const first = stamped()
    setLocale('en-US')
    const second = stamped()
    setLocale('zh-CN')
    expect(first).toBe('zh-CN')
    expect(second).toBe('en-US')
  })
})

/**
 * The bare-fetch doors (chat stream POST, task-event tail SSE GET) bypass
 * the axios interceptor, so they must stamp X-Locale through the shared
 * localeStampedHeaders piece — wiring is pinned by source scan, mirroring
 * the value-face guard precedent (no second header literal per call site).
 */
describe('bare-fetch doors stamp the locale header from the shared piece', () => {
  it('localeStampedHeaders carries the live locale and keeps the other headers', () => {
    setLocale('en-US')
    expect(localeStampedHeaders({ Authorization: '***' })).toEqual({
      Authorization: '***',
      'X-Locale': 'en-US',
    })
    setLocale('zh-CN')
    expect(localeStampedHeaders()['X-Locale']).toBe('zh-CN')
    setLocale('en-US')
  })

  it.each(['src/api/aiChat.ts', 'src/api/taskEvents.ts'])(
    '%s builds its door headers via localeStampedHeaders',
    (file) => {
      const source = readFileSync(new URL('../../' + file, import.meta.url), 'utf8')
      expect(source).toContain('localeStampedHeaders(')
    },
  )
})
