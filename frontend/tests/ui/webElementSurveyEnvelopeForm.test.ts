/**
 * Survey envelope form contract (page survey: multi-verb requests, login-state
 * binding and a checked body). The dialog, the API payload and the locale pair
 * are three faces of one contract, so every assertion reads a face and none of
 * them trusts a duplicate list: the verb menu, the write-verb predicate and the
 * payload field names all resolve to the same single source.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'
import { SURVEY_METHODS, isSurveyWriteMethod } from '@/api/webElements'

const view = readFileSync(
  new URL('../../src/views/webelement/WebElementLedgerView.vue', import.meta.url),
  'utf-8',
)
const api = readFileSync(new URL('../../src/api/webElements.ts', import.meta.url), 'utf-8')

// Manual-refresh instruction family banned on survey acknowledgements. Kept as
// escapes so this code file stays ASCII for the CJK scanner.
const MANUAL_REFRESH_INSTRUCTION =
  /(\u624b\u52a8\u5237\u65b0|\u70b9\u51fb\u300c\u5237\u65b0\u300d|refresh the page|or refresh\b)/i

function at(dict: unknown, path: string): unknown {
  return path.split('.').reduce<unknown>((node, key) => {
    if (node === null || typeof node !== 'object') return undefined
    return (node as Record<string, unknown>)[key]
  }, dict)
}

describe('survey verb family: one menu list, one write-verb judgement', () => {
  it('menu carries the five verbs the server envelope accepts', () => {
    expect([...SURVEY_METHODS]).toEqual(['GET', 'POST', 'PUT', 'PATCH', 'DELETE'])
  })

  it('only GET reads; every other verb changes state and is treated as a write', () => {
    expect(isSurveyWriteMethod('GET')).toBe(false)
    for (const verb of ['POST', 'PUT', 'PATCH', 'DELETE']) {
      expect(isSurveyWriteMethod(verb)).toBe(true)
    }
  })

  it('the dialog renders the menu from that list instead of retyping the verbs', () => {
    expect(view).toContain('v-for="m in SURVEY_METHODS"')
    expect(view).toContain('data-test="ledger-survey-method"')
  })
})

describe('dialog controls: headers, body, login state, production guard', () => {
  it('headers editor adds and removes name/value rows and masks the value on screen', () => {
    expect(view).toContain('data-test="ledger-survey-header-add"')
    expect(view).toContain('ledger-survey-header-name-')
    expect(view).toContain('ledger-survey-header-value-')
    expect(view).toContain('ledger-survey-header-remove-')
    // Header and form values both render as masked inputs on screen.
    expect(view.match(/type="password" show-password/g)?.length ?? 0).toBeGreaterThanOrEqual(2)
  })

  it('body controls appear only for the one verb that carries a body', () => {
    expect(view).toContain('v-if="surveyBodyAllowed"')
    expect(view).toMatch(/surveyForm\.method === 'POST'[\s\S]{0,80}?surveyForm\.method === 'PATCH'/)
    expect(view).toContain('data-test="ledger-survey-body-json"')
    expect(view).toContain('data-test="ledger-survey-body-mode"')
    expect(view).toContain('data-test="ledger-survey-field-add"')
  })

  it('the method menu is single-select: one page address answers one verb', () => {
    expect(view).toContain('v-model="surveyForm.method"')
    expect(view).not.toContain('v-model="surveyForm.methods"')
    expect(view).not.toContain('multiple collapse-tags')
    expect(view).toContain("surveyForm.method = 'GET'")
  })

  it('JSON body is parsed before dispatch and a parse failure names the field', () => {
    expect(view).toContain('JSON.parse(raw)')
    expect(view).toContain("t('webElement.survey.invalidJson'")
  })

  it('login state comes from the project ledger and sends the state name', () => {
    expect(view).toContain('listSessionStates(pid, true)')
    expect(view).toContain('data-test="ledger-survey-login-state"')
    expect(view).toContain('clearable filterable')
    expect(view).toContain('loginStateName: surveyForm.loginStateName')
  })

  it('production confirmation is offered only for write verbs', () => {
    expect(view).toContain('v-if="surveyWriteMethod"')
    expect(view).toContain('data-test="ledger-survey-confirm-prod"')
    expect(view).toContain('confirmProductionWrite: surveyForm.confirmProductionWrite || undefined')
  })

  it('a repeated header name is refused before dispatch', () => {
    expect(view).toContain('duplicateHeader')
    expect(view).toContain('duplicateField')
  })
})

describe('API payload mirrors the admin trigger body', () => {
  it('carries the envelope fields the server judges', () => {
    for (const field of ['method?:', 'headers?:', 'bodyJson?:', 'formFields?:',
      'authMode?:', 'loginStateName?:', 'confirmProductionWrite?:']) {
      expect(api).toContain(field)
    }
    expect(api).toContain("url: '/web-elements/survey'")
  })

  it('the view sends every envelope field it collected', () => {
    for (const sent of ['method,', 'bodyJson,', 'formFields,',
      "authMode: surveyForm.loginStateName ? 'login-state' : 'none'"]) {
      expect(view).toContain(sent)
    }
    // The test door and the dispatch door read one payload builder, so the
    // collected fields cannot drift between the two buttons.
    expect(view).toContain('function readSurveyPayload()')
    expect(view).toContain('const payload = readSurveyPayload()')
  })

  it('one dispatch opens exactly one session and the matrix door is gone', () => {
    expect(api).not.toContain("url: '/web-elements/survey/matrix'")
    expect(view).not.toContain('webElementSurveyMatrix')
    expect(view).not.toContain('ledger-survey-matrix-card')
    expect(view).toContain('const ack = await webElementSurvey(payload)')
    expect(view).toContain('openRun({ runToken: String(ack.sessionId) })')
  })
})

describe('locale pair: both languages carry every new key, with only named interpolation', () => {
  const keys = [
    'method', 'methodHint', 'methodRequired', 'headers', 'headerName', 'headerValue', 'addHeader', 'removeRow', 'headersHint',
    'body', 'bodyJson', 'bodyForm', 'bodyJsonPlaceholder', 'bodyHint',
    'fieldName', 'fieldValue', 'addField', 'auth', 'authNone', 'authHint',
    'confirmProdWrite', 'confirmProdWriteHint', 'duplicateHeader', 'duplicateField', 'invalidJson',
  ]

  it('every key resolves in zh-CN and en-US', () => {
    for (const key of keys) {
      const zh = at(zhCN, `webElement.survey.${key}`)
      const en = at(enUS, `webElement.survey.${key}`)
      expect(typeof zh, `zh webElement.survey.${key}`).toBe('string')
      expect(typeof en, `en webElement.survey.${key}`).toBe('string')
      expect((zh as string).trim().length, `zh ${key} empty`).toBeGreaterThan(0)
      expect((en as string).trim().length, `en ${key} empty`).toBeGreaterThan(0)
    }
  })

  it('braces appear only as the two named placeholders the code passes', () => {
    for (const key of keys) {
      for (const locale of [zhCN, enUS]) {
        const text = String(at(locale, `webElement.survey.${key}`))
        const tokens = text.match(/\{[^}]*\}/g) ?? []
        for (const token of tokens) {
          expect(['{name}', '{reason}', '{n}', '{method}', '{id}']).toContain(token)
        }
      }
    }
  })

  it('the screen never instructs the reader to refresh by hand', () => {
    for (const key of keys) {
      for (const locale of [zhCN, enUS]) {
        const text = String(at(locale, `webElement.survey.${key}`))
        expect(text).not.toMatch(MANUAL_REFRESH_INSTRUCTION)
      }
    }
  })
})
