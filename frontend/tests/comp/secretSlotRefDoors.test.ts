/**
 * Wiring contract for the last two typed reference entry points that consume
 * the shared insert-reference door (single-source component, never a copy):
 *  1) the per-request auth editor — its four secret slots (bearer token,
 *     basic password, header value, api-key value) may only hold credential
 *     references, so the door opens narrowed to the CRED tab and the emitted
 *     token lands in the slot the user last targeted;
 *  2) the login-state ledger's extra-header rows — the value template slot
 *     takes the shared {{CRED:key}} grammar only, so the door is narrowed to
 *     CRED and inserts into the row that owns the trigger.
 * Both hosts reuse the referencePicker.trigger label (no new locale keys)
 * and keep the door honest when no slot has been targeted yet.
 */
import { describe, expect, it } from 'vitest'

import authEditor from '@/views/apitest/AuthFormEditor.vue?raw'
import loginStates from '@/views/session/LoginStateListView.vue?raw'

describe('auth editor secret slots consume the shared reference door', () => {
  it('mounts the shared door narrowed to credential references only', () => {
    expect(authEditor).toContain("import ReferencePicker from '@/components/ReferencePicker.vue'")
    expect(authEditor).toContain("const AUTH_REF_SOURCES: ReferenceSource[] = ['CRED']")
    expect(authEditor).toContain(':sources="AUTH_REF_SOURCES"')
    // the door never offers namespaces the auth contract would refuse
    expect(authEditor).not.toContain(":sources=\"['ENV'")
  })

  it('routes the insertion to the last targeted secret slot and stays honest without one', () => {
    expect(authEditor).toContain(':target-ready=')
    expect(authEditor).toContain('@insert=')
    // every secret slot marks itself as the insertion target on focus
    for (const slot of ['auth-token', 'auth-password', 'auth-header-value', 'auth-key-value']) {
      const at = authEditor.indexOf(`data-test="${slot}"`)
      expect(at, `slot ${slot} is rendered`).toBeGreaterThan(-1)
      const lineEnd = authEditor.indexOf('\n', at)
      expect(authEditor.slice(at, lineEnd), `slot ${slot} tracks focus`).toMatch(/@focus=/)
    }
    // one trigger per secret slot, all sharing the reused locale key
    expect(authEditor.split("t('referencePicker.trigger')").length - 1).toBeGreaterThanOrEqual(4)
    for (const btn of ['auth-token-ref-btn', 'auth-password-ref-btn', 'auth-header-value-ref-btn', 'auth-key-value-ref-btn']) {
      expect(authEditor, `trigger ${btn} exists`).toContain(`data-test="${btn}"`)
    }
  })
})

describe('login-state extra header rows consume the shared reference door', () => {
  it('mounts the shared door narrowed to credential references', () => {
    expect(loginStates).toContain("import ReferencePicker from '@/components/ReferencePicker.vue'")
    expect(loginStates).toContain("const EXTRA_REF_SOURCES: ReferenceSource[] = ['CRED']")
    expect(loginStates).toContain(':sources="EXTRA_REF_SOURCES"')
  })

  it('targets the value template slot of the owning row', () => {
    const at = loginStates.indexOf('data-test="`login-state-extra-ref-template-${idx}`"')
    expect(at, 'template input renders per row').toBeGreaterThan(-1)
    const lineEnd = loginStates.indexOf('\n', at)
    expect(loginStates.slice(at, lineEnd)).toMatch(/@focus=/)
    expect(loginStates).toContain('data-test="`login-state-extra-ref-pick-${idx}`"')
    expect(loginStates).toContain(':target-ready=')
    expect(loginStates).toContain('@insert=')
    expect(loginStates).toContain("t('referencePicker.trigger')")
  })
})
