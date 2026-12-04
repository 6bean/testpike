/**
 * Help content doors must carry the live UI language on every read (?lang=),
 * so a top-bar language switch re-reads the matching tp_help_doc track
 * instead of serving stale text in the previous language. Call-shape contract
 * against a mocked request module (same discipline as the other door specs);
 * the rendered follow is judged end-to-end in tests/e2e.
 */
import { describe, expect, it, vi, beforeEach } from 'vitest'

const calls: Array<{ url: string; params?: Record<string, string> }> = []

import { localeStampedHeadersMock } from '../fixtures/requestMock'
vi.mock('@/api/request', () => ({
  ...localeStampedHeadersMock,
  request: (opts: { url: string; params?: Record<string, string> }) => {
    calls.push({ url: opts.url, params: opts.params })
    return Promise.resolve([])
  },
}))

let currentContentLang = 'zh'
vi.mock('@/utils/i18n', () => ({
  getContentLang: () => currentContentLang,
}))

describe('help doors carry the live content language', () => {
  beforeEach(() => {
    calls.length = 0
    currentContentLang = 'zh'
  })

  it('index door passes the current bare language tag', async () => {
    const { listHelpDocs } = await import('@/api/help')
    await listHelpDocs()
    expect(calls[0].url).toBe('/help/docs')
    expect(calls[0].params).toEqual({ lang: 'zh' })

    currentContentLang = 'en'
    await listHelpDocs()
    expect(calls[1].params).toEqual({ lang: 'en' })
  })

  it('domain chapter door passes the current bare language tag', async () => {
    const { getHelpDomainDocs } = await import('@/api/help')
    currentContentLang = 'en'
    await getHelpDomainDocs('case-management')
    expect(calls[0].url).toBe('/help/docs/case-management')
    expect(calls[0].params).toEqual({ lang: 'en' })
  })
})
