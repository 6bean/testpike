import { request } from './request'
import { getContentLang } from '@/utils/i18n'

export interface HelpDocItem {
  id: number

  domainCode: string
  title: string

  bodyMd: string | null
  sortNo: number

  version: string
  updatedAt: string
}

/**
 * Help content doors always carry the live UI locale explicitly (?lang=), so
 * a language switch re-reads the matching track immediately. The server also
 * resolves the X-Locale header as a fallback for callers that omit the
 * parameter — one resolver rule on each side, no third channel.
 */
export function listHelpDocs(): Promise<HelpDocItem[]> {
  return request<HelpDocItem[]>({ url: '/help/docs', method: 'get', params: { lang: getContentLang() } })
}

export function getHelpDomainDocs(domainCode: string): Promise<HelpDocItem[]> {
  return request<HelpDocItem[]>({
    url: `/help/docs/${encodeURIComponent(domainCode)}`,
    method: 'get',
    params: { lang: getContentLang() },
  })
}
