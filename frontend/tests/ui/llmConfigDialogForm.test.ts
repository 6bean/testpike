/**
 * Model-access dialog form contract (vision remediation, dialog face).
 *
 * Pins the eight formerly flagged shapes: the save button names its object,
 * both toggle rows use a bare switch plus a state caption (knob alignment and
 * no link-colored off text), the model-type help sits on its own line, the
 * optional block is separated from the required fields, the golden replay
 * ledger button reads as a business entry with the view-state control behind
 * one separator, and the two new locale keys exist symmetrically in zh/en.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const root = resolve(__dirname, '../..')
const viewSrc = readFileSync(resolve(root, 'src/views/system/LlmConfigListView.vue'), 'utf8')
const zhSrc = readFileSync(resolve(root, 'src/utils/locales/zh-CN.ts'), 'utf8')
const enSrc = readFileSync(resolve(root, 'src/utils/locales/en-US.ts'), 'utf8')

/** Cut the dialog template out of the view so negative checks stay scoped. */
function dialogBlock(): string {
  const start = viewSrc.indexOf('data-test="llm-dialog"')
  const end = viewSrc.indexOf('data-test="golden-ledger-dialog"')
  expect(start, 'dialog anchor not found').toBeGreaterThan(-1)
  expect(end, 'ledger dialog anchor not found').toBeGreaterThan(start)
  return viewSrc.slice(start, end)
}

describe('llm config dialog form shape', () => {
  const dialog = dialogBlock()

  it('save button carries a verb plus its object in both locales', () => {
    expect(dialog).toContain("data-test=\"llm-save\" @click=\"onSave\">{{ t('llmConfig.saveBtn') }}")
    expect(zhSrc).toContain("saveBtn: '保存模型'") // no-cjk-keep: asserted copy is the user-visible zh button wording itself
    expect(enSrc).toContain("saveBtn: 'Save model'")
    expect(dialog).not.toContain("{{ t('common.confirm') }}")
  })

  it('no switch inside the dialog renders built-on active or inactive texts', () => {
    const dialogWithoutLedger = dialog
    expect(dialogWithoutLedger).not.toContain(':active-text=')
    expect(dialogWithoutLedger).not.toContain(':inactive-text=')
    for (const anchor of ['llm-status-caption', 'llm-default-caption']) {
      expect(dialogWithoutLedger, `caption anchor ${anchor}`).toContain(`data-test="${anchor}"`)
    }
    expect(dialogWithoutLedger).toContain("form.status === 1 ? t('llmConfig.statusOn') : t('llmConfig.statusOff')")
    expect(dialogWithoutLedger).toContain("form.isDefault === 1 ? t('llmConfig.tagDefault') : t('llmConfig.offTextDefault')")
    expect(dialogWithoutLedger).toContain('class="llm-toggle-row"')
  })

  it('model-type help sits on its own line under the radios', () => {
    expect(dialog).toContain('data-test="llm-type-hint"')
    expect(dialog).toMatch(/data-test="llm-type-hint"[^>]*>/)
    expect(dialog).toContain('<div class="llm-type-block">')
    expect(dialog).toMatch(/class="hint-text hint-block" data-test="llm-type-hint"/)
  })

  it('optional fields are grouped behind one labeled divider', () => {
    const dividerAt = dialog.indexOf('data-test="llm-optional-divider"')
    const keyAt = dialog.indexOf('data-test="llm-key-input"')
    expect(dividerAt, 'optional divider missing').toBeGreaterThan(-1)
    expect(keyAt, 'api key field missing').toBeGreaterThan(dividerAt)
    expect(dialog).toContain("t('llmConfig.groupOptional')")
    expect(zhSrc).toContain("groupOptional: '连接与上限（选填）'") // no-cjk-keep: literal group caption screen wording under test
    expect(enSrc).toContain("groupOptional: 'Connection and limits (optional)'")
  })

  it('prompt-limit hint is a stable block so the field row does not reflow', () => {
    expect(dialog).toMatch(/class="hint-text hint-block" data-test="llm-prompt-limit-hint"/)
    expect(dialog).toContain('class="llm-num-stable"')
  })

  it('toolbar groups business entries apart from the view-state control', () => {
    const toolbar = viewSrc.slice(viewSrc.indexOf('toolbar-right'), viewSrc.indexOf('batch-bar'))
    const ledgerAt = toolbar.indexOf('golden-ledger-open')
    const dividerAt = toolbar.indexOf('llm-toolbar-view-divider')
    const settingsAt = toolbar.indexOf('<ColumnSettings')
    expect(ledgerAt).toBeGreaterThan(-1)
    expect(dividerAt, 'separator between actions and view state').toBeGreaterThan(ledgerAt)
    expect(settingsAt, 'column settings after separator').toBeGreaterThan(dividerAt)
  })
})
