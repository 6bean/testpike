/**
 * Upgrade center parked-version surface contract.
 *
 * A component that keeps landing the new version while the host still reports
 * the old one is parked by the platform and awaits a human decision. The
 * panorama must say so in place (pending marker + reason) and offer the
 * one-click rollback entry right on the row; the rollback plan itself is built
 * server-side, so the page must consume the api bridge instead of composing
 * its own request path.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const api = readFileSync(new URL('../../src/api/cluster.ts', import.meta.url), 'utf8')
const page = readFileSync(new URL('../../src/views/cluster/UpgradeCenterView.vue', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

const LOCALE_KEYS = ['colParked', 'parkedTag', 'parkedHint', 'actRollback', 'toastRollbackPlan']

describe('upgrade center parked-version surface', () => {
  it('the component row mirrors the parked state fields', () => {
    expect(api).toMatch(/export interface ClusterComponentRow \{[\s\S]*startupFailureStreak[\s\S]*pendingConfirmationAt[\s\S]*\}/)
  })

  it('the api bridge owns the rollback request path', () => {
    expect(api).toContain("url: '/cluster/upgrade-plans/rollback'")
    expect(api).toContain('export function createRollbackPlan(')
    expect(page).toContain("import {")
    expect(page).toContain('createRollbackPlan,')
    expect(page).not.toContain("'/cluster/upgrade-plans/rollback'")
  })

  it('the panorama renders the pending marker with its reason and a row-level rollback', () => {
    expect(page).toContain('row.pendingConfirmationAt')
    expect(page).toContain('parkedHint(row)')
    expect(page).toContain(':data-test="`upgrade-parked-${row.id}`"')
    expect(page).toContain(':data-test="`upgrade-rollback-${row.id}`"')
    expect(page).toContain(':loading="rollingBackId === row.id"')
    expect(page).toContain('async function rollbackFromMatrix(')
  })

  it('the rollback lands on the existing plan detail instead of a second view', () => {
    expect(page).toContain('const plan = await createRollbackPlan()')
    expect(page).toContain("activeTab.value = 'plans'")
    expect(page).toContain('await openPlan(plan)')
  })

  it('the reason names the time and the failure streak, bilingual', () => {
    expect(page).toMatch(/t\('upgrade\.parkedHint',\s*\{\s*time: formatTime\(row\.pendingConfirmationAt\),\s*streak:/)
    for (const key of LOCALE_KEYS) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
    expect(zh).toMatch(/parkedHint: '[^']*\{time\}[^']*\{streak\}/)
    expect(en).toMatch(/parkedHint: '[^']*\{time\}[^']*\{streak\}/)
  })
})
