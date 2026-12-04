/**
 * Survey probe guidance card contract.
 *
 * The try-one result card must tell the operator WHY the request did not pass
 * and WHERE to fix it (three-part refusal copy), plus whether an expired
 * login state was retried once. The backend mirrors three fields
 * (guidanceKey / guidance / authRetried) verbatim; the card renders the
 * sentence from the locale track keyed by guidanceKey and falls back to the
 * server sentence when this build does not know the key. Both languages must
 * carry every family with the same placeholder set.
 */
import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'

const REPO_ROOT = resolve(__dirname, '../../..')
const VIEW = resolve(REPO_ROOT, 'frontend/src/views/webelement/WebElementLedgerView.vue')
const API = resolve(REPO_ROOT, 'frontend/src/api/webElements.ts')

const FAMILIES = ['accepted', 'auth_expired', 'refused', 'server', 'timeout', 'unreachable']

function guidance(tree: unknown): Record<string, string> {
  const survey = (tree as Record<string, never>).webElement.survey as Record<string, never>
  return survey.guidance as unknown as Record<string, string>
}

function placeholders(text: string): string[] {
  return [...new Set([...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]))].sort()
}

describe('survey probe guidance card', () => {
  const view = readFileSync(VIEW, 'utf-8')
  const api = readFileSync(API, 'utf-8')

  it('mirrors the three core fields into the browser contract', () => {
    expect(api).toContain('guidanceKey: string')
    expect(api).toContain('guidance: string')
    expect(api).toContain('authRetried: boolean')
  })

  it('renders guidance, the retry mark and the ledger way out', () => {
    expect(view).toContain('data-test="ledger-survey-probe-guidance"')
    expect(view).toContain('data-test="ledger-survey-probe-retried"')
    expect(view).toContain('data-test="ledger-survey-probe-ledger"')
    // The action button is offered exactly for the families fixed in the ledger.
    expect(view).toContain("['auth_expired', 'refused'].includes(probeGuidanceSuffix.value)")
    expect(view).toContain("router.push('/login-states')")
  })

  it('falls back to the server sentence instead of a blank line', () => {
    expect(view).toContain('probeResult.value?.guidanceKey')
    expect(view).toContain('return text === key ? r.guidance : text')
  })

  it('carries every family in both languages with the same placeholders', () => {
    const zh = guidance(zhLocale)
    const en = guidance(enLocale)
    for (const family of FAMILIES) {
      expect(typeof zh[family], `zh ${family}`).toBe('string')
      expect(typeof en[family], `en ${family}`).toBe('string')
      expect(placeholders(zh[family]), `zh ${family} placeholders`).toEqual(placeholders(en[family]))
      expect(zh[family].length).toBeGreaterThan(20)
      expect(en[family].length).toBeGreaterThan(20)
    }
  })

  it('keeps the retry and ledger labels in both languages', () => {
    for (const tree of [zhLocale, enLocale]) {
      const survey = (tree as Record<string, never>).webElement.survey as Record<string, string>
      expect(survey.probeRetried).toBeTruthy()
      expect(survey.probeOpenLedger).toBeTruthy()
    }
  })
})

describe('survey probe failure to case draft', () => {
  const view = readFileSync(VIEW, 'utf-8')
  const api = readFileSync(API, 'utf-8')

  it('mirrors the draft door with the observed answer as a parameter', () => {
    expect(api).toContain('export function toCaseDraftFromSurveyProbe')
    expect(api).toContain('/web-elements/survey/${sessionId}/draft')
    expect(api).toContain('observedStatus')
    expect(api).toContain('draftId: number')
  })

  it('offers the conversion only on a failed try and keeps it single flight', () => {
    expect(view).toContain('data-test="ledger-survey-probe-to-draft"')
    expect(view).toContain('v-if="probeFailed" class="probe-actions"')
    expect(view).toContain('if (!id || !result || probeDrafting.value) return')
    expect(view).toContain('toCaseDraftFromSurveyProbe(id, result.statusCode)')
  })

  it('names the confirmation step in both languages', () => {
    for (const tree of [zhLocale, enLocale]) {
      const survey = (tree as Record<string, never>).webElement.survey as Record<string, string>
      expect(survey.probeToDraft).toBeTruthy()
      expect(survey.probeToDraftOk).toBeTruthy()
      expect(survey.probeToDraftFailed).toBeTruthy()
    }
    const zh = (zhLocale as unknown as Record<string, never>).webElement.survey as Record<string, string>
    expect(zh.probeToDraftOk).toContain('确认') // no-cjk-keep: asserts the Chinese card copy names the confirmation step
  })
})
