/**
 * Whitelist and approval management doors on the perf wizard.
 *
 * The wizard used to expose create-only forms: the api layer mirrored the list /
 * delete / approve / reject endpoints, but no screen consumed them (backend had
 * the doors, the page had none). This contract pins the closing half:
 * 1. both dialogs load their registered rows every time they open;
 * 2. the whitelist list retires a row behind a named confirmation;
 * 3. pending approval tickets carry approve / reject in place, handled rows keep
 *    their outcome visible;
 * 4. both locale files ship the key family (dual-track, no hard-coded Chinese in
 *    the component source).
 */
import { describe, expect, it } from 'vitest'
import wizardRaw from '@/views/perf/PerfScenarioWizard.vue?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

describe('perf wizard whitelist / approval management', () => {
  it('consumes the five management doors of the perf api layer', () => {
    for (const fn of [
      'listPerfWhitelist',
      'deletePerfWhitelist',
      'listPerfApprovals',
      'approvePerfApproval',
      'rejectPerfApproval',
    ]) {
      expect(wizardRaw).toContain(fn)
    }
  })

  it('refreshes both registered-row lists on dialog open', () => {
    expect(wizardRaw).toMatch(/watch\(wlDialog, \(open\) => \{\s*if \(open\) void loadWhitelist\(\)/)
    expect(wizardRaw).toMatch(/watch\(apDialog, \(open\) => \{\s*if \(open\) void loadApprovals\(\)/)
  })

  it('renders the whitelist registered rows with a retire action', () => {
    expect(wizardRaw).toContain('data-test="pw-wl-rows"')
    expect(wizardRaw).toContain('data-test="pw-wl-delete"')
    expect(wizardRaw).toContain('removeWhitelist(row)')
    // deletion re-runs the precheck so the gate ladder tracks the new ceiling
    expect(wizardRaw).toMatch(/async function removeWhitelist[\s\S]{0,900}runPrecheck\(\)/)
  })

  it('renders approval tickets with in-place decisions and the outcome column', () => {
    expect(wizardRaw).toContain('data-test="pw-ap-rows"')
    expect(wizardRaw).toContain('data-test="pw-ap-approve"')
    expect(wizardRaw).toContain('data-test="pw-ap-reject"')
    expect(wizardRaw).toContain('data-test="pw-ap-state"')
    expect(wizardRaw).toContain('row.reject_reason || row.auto_launch_note || row.reason')
    // reject demands a reason before the server is called
    expect(wizardRaw).toMatch(/rejectRequired/)
  })

  it('ships the key family in both locale files', () => {
    for (const key of [
      'rowsTitle:',
      'rowsEmpty:',
      'colCap:',
      'colState:',
      'colNote:',
      'listFail:',
      'approve:',
      'approved:',
      'reject:',
      'rejected:',
      'rejectRequired:',
      'delete:',
      'deleteConfirm:',
      'deleted:',
    ]) {
      expect(zhRaw).toContain(key)
      expect(enRaw).toContain(key)
    }
    expect(zhRaw).toContain('已备案行')
    expect(enRaw).toContain('Approval tickets')
  })
})
