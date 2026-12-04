/**
 * Monitor target edit door.
 *
 * The monitor api layer mirrored find + update for targets, but the page could
 * only create, toggle, silence and delete — an existing target could not be
 * renamed or re-pointed without deleting and recreating it (backend had the
 * doors, the page had none). This contract pins the closing half:
 * 1. the wizard consumes the find and update doors;
 * 2. a tile edit action opens the wizard with the row id;
 * 3. saving in edit mode goes through the update endpoint (create path stays);
 * 4. both locale files ship the key family (dual-track, no hard-coded Chinese).
 */
import { describe, expect, it } from 'vitest'
import wizardRaw from '@/views/monitor/TargetCreateWizard.vue?raw'
import viewRaw from '@/views/monitor/MonitorView.vue?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

describe('monitor target edit door', () => {
  it('consumes the find and update doors of the monitor api layer', () => {
    expect(wizardRaw).toContain('findMonitorTarget')
    expect(wizardRaw).toContain('updateMonitorTarget')
  })

  it('opens the wizard with the row id from a tile edit action', () => {
    expect(viewRaw).toContain('data-test="tile-edit"')
    expect(viewRaw).toMatch(/function editTarget[^}]{0,200}openWizard\(tg\.id\)/)
    expect(wizardRaw).toMatch(/function openWizard\(id\?: number\)/)
  })

  it('saves edit mode through the update door and keeps the create path', () => {
    expect(wizardRaw).toMatch(/if \(editingId\.value !== null\) \{[\s\S]{0,200}updateMonitorTarget\(editingId\.value, buildPayload\(\)\)/)
    expect(wizardRaw).toContain('createMonitorTarget(buildPayload())')
    expect(wizardRaw).toContain("emit('updated')")
  })

  it('hydrates the probe config of the edited row back into the wizard form', () => {
    expect(wizardRaw).toMatch(/function applyDetail\(item: MonitorTargetItem\)/)
    expect(wizardRaw).toContain('JSON.parse(item.probeConfigJson)')
    expect(wizardRaw).toContain("replace(/^@cred\\//, '')")
  })

  it('ships the key family in both locale files', () => {
    for (const key of ['editTitle:', 'step4Edit:', 'updatedOk:', 'updateFail:', 'save:', "edit: '"]) {
      expect(zhRaw).toContain(key)
      expect(enRaw).toContain(key)
    }
    expect(zhRaw).toContain('编辑监控目标')
    expect(enRaw).toContain('Edit monitor target')
  })
})
