/**
 * path-1 contract (RED-first, ?raw source-scan following the
 * authEditorT372 precedent): the login-state auth selector.
 * Pins:
 * - utils/authForm carries the single template builder — every session kind
 *   (token / cookie_set / storage_state) becomes the same core-only selector
 *   block {type:'session-state', state}; kind translation happens at dispatch
 *   through SessionStateSupport, so the picker never emits a secret and the
 *   save gate never sees a raw vault payload;
 * - the generated shape passes the save-gate mirror (validateAuth null), and a
 *   blank name is refused with the ledger remedy sentence;
 * - the read-only preview names the header the dispatch will add and counts the
 *   combined-session headers;
 * - AuthFormEditor consumes that builder (no second template copy), loads the
 *   project ledger through the admin bridge and renders a searchable picker
 *   with an explicit label association;
 * - ApiTestView passes the project segment id to BOTH editor instances
 *   (request form + collection defaults);
 * - the bridge mirrors admin GET /api/v1/session-states with
 *   projectId + enabledOnly params;
 * - i18n dual track for the picker and preview keys (zh and en).
 */
import { describe, expect, it } from 'vitest'
import {
  sessionStateAuthTemplate,
  sessionStateHeaderPreview,
  isConsumableSessionState,
  validateAuth,
} from '@/utils/authForm'

import editorRaw from '@/views/apitest/AuthFormEditor.vue?raw'
import apiTestRaw from '@/views/apitest/ApiTestView.vue?raw'
import bridgeRaw from '@/api/sessionState.ts?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

describe('login-state auth template: one selector shape for every session kind', () => {
  it('token state names the ledger row (dispatch folds Authorization: Bearer)', () => {
    expect(
      sessionStateAuthTemplate({ stateName: 'sso-prod', kind: 'token', credKey: 'session_abc' }),
    ).toEqual({ type: 'session-state', state: 'sso-prod' })
  })

  it('cookie_set state names the ledger row (dispatch folds the Cookie line)', () => {
    expect(
      sessionStateAuthTemplate({ stateName: 'bff', kind: 'cookie_set', credKey: 'k1' }),
    ).toEqual({ type: 'session-state', state: 'bff' })
  })

  it('storage_state snapshots are consumable too (dispatch folds their cookies)', () => {
    expect(
      sessionStateAuthTemplate({ stateName: 'snap', kind: 'storage_state', credKey: 'k' }),
    ).toEqual({ type: 'session-state', state: 'snap' })
    expect(isConsumableSessionState({ stateName: 'snap', kind: 'storage_state' })).toBe(true)
  })

  it('a row without a name or with an unknown kind offers no template', () => {
    expect(sessionStateAuthTemplate({ stateName: '  ', kind: 'token', credKey: 'k' })).toBeNull()
    expect(sessionStateAuthTemplate({ stateName: 's', kind: 'bogus', credKey: 'k' })).toBeNull()
    expect(isConsumableSessionState({ stateName: 's', kind: 'cookie_set', credKey: 'k' })).toBe(true)
  })

  it('the generated shape passes the save-gate mirror (picker never emits a refused row)', () => {
    expect(validateAuth(sessionStateAuthTemplate({ stateName: 's', kind: 'token', credKey: 'k' }))).toBeNull()
    expect(validateAuth(sessionStateAuthTemplate({ stateName: 's', kind: 'cookie_set', credKey: 'k' }))).toBeNull()
    expect(validateAuth({ type: 'session-state' })).toContain('缺少登录态名称')
  })

  it('preview names the dispatched header and counts the combined headers', () => {
    expect(
      sessionStateHeaderPreview({ stateName: 's', kind: 'token', extraAuthRefs: [{}, {}] }),
    ).toEqual({ headerName: 'Authorization', extraCount: 2 })
    expect(sessionStateHeaderPreview({ stateName: 's', kind: 'cookie_set' }))
      .toEqual({ headerName: 'Cookie', extraCount: 0 })
  })
})

describe('AuthFormEditor wires the shared builder, no second copy', () => {
  it('imports the template builder and the ledger bridge', () => {
    expect(editorRaw).toMatch(/sessionStateAuthTemplate[\s\S]*from '@\/utils\/authForm'/)
    expect(editorRaw).toMatch(/isConsumableSessionState[\s\S]*from '@\/utils\/authForm'/)
    expect(editorRaw).toContain("import { listSessionStates } from '@/api/sessionState'")
  })

  it('renders a searchable labelled picker anchored for the SE digest', () => {
    expect(editorRaw).toContain('data-test="session-state-picker"')
    expect(editorRaw).toMatch(/data-test="session-state-picker"[^>]*filterable/s)
    expect(editorRaw).toContain('label for="af-session-ref"')
  })

  it('renders the read-only session-header preview line', () => {
    expect(editorRaw).toContain('data-test="auth-session-head-preview"')
    expect(editorRaw).toMatch(/sessionStatePreview/)
  })

  it('loads the picker only when a project slice id is present', () => {
    expect(editorRaw).toMatch(/props\.projectId/)
    expect(editorRaw).toMatch(/listSessionStates\(/)
  })
})

describe('ApiTestView feeds both editor instances the project slice id', () => {
  it('both AuthFormEditor bindings carry :project-id', () => {
    const bound = apiTestRaw.match(/<AuthFormEditor[\s\S]*?:project-id="projectId"[\s\S]*?\/>/g) ?? []
    expect(bound.length).toBe(2)
  })
})

describe('session-state bridge mirrors the admin ledger list', () => {
  it('GET /session-states with projectId + enabledOnly', () => {
    expect(bridgeRaw).toContain("url: '/session-states'")
    expect(bridgeRaw).toMatch(/method:\s*'get'/)
    expect(bridgeRaw).toMatch(/params:\s*\{\s*projectId,\s*enabledOnly\s*\}/)
  })

  it('carries no secret field comment claiming otherwise (metadata view only)', () => {
    expect(bridgeRaw).toMatch(/stateName/)
    expect(bridgeRaw).toMatch(/credKey/)
    expect(bridgeRaw).toMatch(/expiresAt/)
  })
})

describe('i18n dual track for the picker and preview', () => {
  it('sessionRef / preview keys exist in both locales', () => {
    expect(zhRaw).toMatch(/sessionRef:/)
    expect(zhRaw).toMatch(/sessionRefPh:/)
    expect(zhRaw).toMatch(/sessionStatePreview:/)
    expect(zhRaw).toMatch(/sessionStateExtra:/)
    expect(enRaw).toMatch(/sessionRef:/)
    expect(enRaw).toMatch(/sessionRefPh:/)
    expect(enRaw).toMatch(/sessionStatePreview:/)
    expect(enRaw).toMatch(/sessionStateExtra:/)
  })
})
