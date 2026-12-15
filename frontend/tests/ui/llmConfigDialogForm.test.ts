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
    expect(zhSrc).toContain("groupOptional: '连接与上限'") // no-cjk-keep: literal group caption screen wording under test
    expect(enSrc).toContain("groupOptional: 'Connection and limits'")
  })

  it('prompt-limit hint is a stable block so the field row does not reflow', () => {
    expect(dialog).toMatch(/class="hint-text hint-block[^"]*" data-test="llm-prompt-limit-hint"/)
    expect(dialog).toContain('class="llm-num-stable"')
  })

  it('toolbar keeps business entries and the view-state control on one line without a divider', () => {
    const toolbar = viewSrc.slice(viewSrc.indexOf('toolbar-right'), viewSrc.indexOf('batch-bar'))
    const ledgerAt = toolbar.indexOf('golden-ledger-open')
    const settingsAt = toolbar.indexOf('<ColumnSettings')
    expect(ledgerAt).toBeGreaterThan(-1)
    expect(toolbar, 'semantic-free vertical divider must stay removed').not.toContain('llm-toolbar-view-divider')
    expect(settingsAt, 'column settings right after the business entries').toBeGreaterThan(ledgerAt)
    expect(viewSrc, 'dead divider style block removed with the element').not.toContain('.toolbar-view-divider')
  })
})

/**
 * Stage-two remediation contracts from the model-access rescore
 * (findings D2/D3/D5): the dialog must never print a raw locale key as a
 * placeholder, the embedding type reads as the zh industry term everywhere,
 * and the default switch names what happens to the previous default.
 */
describe('model-access stage-two contracts', () => {
  it('every dialog placeholder binding translates through t()', () => {
    const dialog = dialogBlock()
    for (const m of dialog.matchAll(/:placeholder="([^"]+)"/g)) {
      expect(m[1], `placeholder binding "${m[1]}" must wrap the value in t()`).toContain('t(')
    }
  })

  it('embedding type reads as the zh term with no hardcoded label in the view', () => {
    expect(viewSrc, 'no literal Embedding strings may stay in the view').not.toMatch(/'Embedding'|"Embedding"|>Embedding</)
    expect(viewSrc).toContain(`t('llmConfig.typeEmbedShort')`)
    expect(viewSrc).toContain(`:label="t('llmConfig.typeEmbed')"`)
    expect(viewSrc).toContain(`{{ t('llmConfig.typeEmbed') }}`)
    expect(zhSrc).toContain("typeEmbed: '嵌入模型'") // no-cjk-keep: locale value under test
    expect(zhSrc).toContain("typeEmbedShort: '嵌入'") // no-cjk-keep: locale value under test
    expect(enSrc).toContain("typeEmbed: 'Embedding'")
    expect(enSrc).toContain("typeEmbedShort: 'Embed'")
    expect(zhSrc).toContain("hintTypeEmbed: '嵌入模型供知识库向量化使用'") // no-cjk-keep: locale value under test
  })

  it('default switch helper names the consequence for the previous default', () => {
    expect(zhSrc).toContain("hintDefaultPerType: '每种类型至多一个默认模型；设为默认将取消同类型的原默认'") // no-cjk-keep: locale value under test
    expect(enSrc).toContain("hintDefaultPerType: 'Only one default model per type — setting one clears the previous default of this type'")
  })
})

/**
 * Dialog form remediation (dialog face): top-group caption, single
 * helper-text form, footer action-cluster position and the unsaved-changes
 * leave guard.
 */
describe('llm config dialog remediation slice C', () => {
  const dialog = dialogBlock()

  it('required block opens with its own divider captioned in both locales', () => {
    const reqAt = dialog.indexOf('data-test="llm-required-divider"')
    const typeAt = dialog.indexOf('data-test="llm-type-radio"')
    const optAt = dialog.indexOf('data-test="llm-optional-divider"')
    expect(reqAt, 'required divider missing').toBeGreaterThan(-1)
    expect(reqAt, 'required divider must precede the first field').toBeLessThan(typeAt)
    expect(reqAt, 'required divider must precede the optional divider').toBeLessThan(optAt)
    expect(dialog).toContain("t('llmConfig.groupRequired')")
    expect(zhSrc).toContain("groupRequired: '基本信息'") // no-cjk-keep: literal group caption screen wording under test
    expect(enSrc).toContain("groupRequired: 'Basic information'")
  })

  it('every helper text uses the one below-field form (no inline variant)', () => {
    expect(dialog, 'inline helper text remains').not.toContain('class="hint-text"')
    expect(dialog).toContain(
      "<span class=\"hint-text hint-block\" data-test=\"llm-dim-hint\">{{ t('llmConfig.hintEmbedDim') }}</span>",
    )
  })

  it('connection test sits inside the right-aligned footer action cluster', () => {
    const footer = dialog.slice(dialog.indexOf('<template #footer>'))
    expect(footer.length).toBeLessThan(dialog.length)
    const spacerAt = footer.indexOf('llm-dialog-footer-spacer')
    const probeAt = footer.indexOf('data-test="llm-probe"')
    const cancelAt = footer.indexOf("t('common.cancel')")
    const saveAt = footer.indexOf('data-test="llm-save"')
    expect(spacerAt).toBeGreaterThan(-1)
    expect(probeAt, 'probe stranded on the footer left edge').toBeGreaterThan(spacerAt)
    expect(probeAt).toBeLessThan(cancelAt)
    expect(cancelAt).toBeLessThan(saveAt)
  })

  it('leaving an edited but unsaved dialog is confirmed before discarding', () => {
    expect(viewSrc).toContain(':before-close="guardClose"')
    expect(dialog).toContain('@click="guardClose"')
    expect(dialog).not.toContain('@click="dialogVisible = false"')
    expect(viewSrc).toContain('function guardClose(')
    expect(viewSrc).toContain('function formDirty(')
    expect(viewSrc).toContain("t('llmConfig.dirtyCloseText')")
    expect(zhSrc).toContain("dirtyCloseOk: '仍要退出'") // no-cjk-keep: literal confirm button caption under test
    expect(enSrc).toContain("dirtyCloseOk: 'Exit anyway'")
    expect(enSrc).toContain("dirtyCloseCancel: 'Keep editing'")
  })
})

/**
 * Dialog hint remediation (segment D): placeholders keep only the input example,
 * the encrypted-storage / endpoint / per-type-default declarations move to
 * below-field helper texts, the token cap reads ungrouped exactly like the
 * input shows it, and the same-row helper keeps a positive left gap instead
 * of hugging the stepper.
 */
describe('llm config dialog hint remediation segment D', () => {
  const dialog = dialogBlock()

  it('api-key placeholders stay short and the encrypted note sits under the field', () => {
    expect(dialog).toContain('data-test="llm-key-hint"')
    expect(zhSrc).toContain("keyPhCreate: '请输入密钥'") // no-cjk-keep: locale value under test
    expect(zhSrc).toContain("keyPhEditing: '留空保留原密钥'") // no-cjk-keep: locale value under test
    expect(zhSrc).toContain("hintApiKeyEnc: '加密存储，保存后不再明文回显'") // no-cjk-keep: locale value under test
    expect(enSrc).toContain("keyPhCreate: 'Enter the API key'")
    expect(enSrc).toContain("keyPhEditing: 'Leave empty to keep the current key'")
    expect(enSrc).toContain("hintApiKeyEnc: 'Stored encrypted; never shown in plain text after saving'")
  })

  it('base-url placeholder keeps only the example and the compat note moves under the field', () => {
    expect(dialog).toContain('data-test="llm-baseurl-hint"')
    expect(zhSrc).toContain("baseUrlPh: '如 https://api.deepseek.com/v1'") // no-cjk-keep: locale value under test
    expect(zhSrc).toContain("hintBaseUrl: '须为 OpenAI 兼容端点的基址'") // no-cjk-keep: locale value under test
    expect(enSrc).toContain("baseUrlPh: 'e.g. https://api.deepseek.com/v1'")
    expect(enSrc).toContain("hintBaseUrl: 'Base URL of an OpenAI-compatible endpoint'")
  })

  it('prompt-limit hint and column render the raw ungrouped number', () => {
    expect(zhSrc).toContain('默认 1048576') // no-cjk-keep: locale value under test
    expect(zhSrc).not.toContain('1,048,576')
    expect(enSrc).not.toContain('1,048,576')
    expect(zhSrc).toContain('仍超限会报错') // no-cjk-keep: locale value under test
    expect(enSrc).toContain('errors if still over')
    expect(viewSrc).not.toContain('promptLimitTokens?.toLocaleString()')
    expect(viewSrc).toContain("{{ row.promptLimitTokens ?? '—' }}")
  })

  it('same-row helper keeps a positive left gap', () => {
    expect(dialog).toMatch(/class="hint-text hint-block hint-row-gap" data-test="llm-prompt-limit-hint"/)
    expect(viewSrc).toContain('.hint-block.hint-row-gap')
  })

  it('per-type default sentence moves to the default switch helper', () => {
    expect(dialog).toContain('data-test="llm-default-hint"')
    // The wording itself (rule plus consequence) is pinned once in the
    // stage-two contracts below; this test only pins where it renders.
  })

  it('list width budget recovers the 1280 tail', () => {
    expect(viewSrc).toContain("{ key: 'provider', labelKey: 'llmConfig.colProvider', width: 94 }")
    // Segment F widened the counter column so the bilingual header keeps its
    // (tokens) unit on one line; the total budget stays inside the fit contract's <=1120 check.
    expect(viewSrc).toContain("{ key: 'promptLimitTokens', labelKey: 'llmConfig.colPromptLimit', width: 196 }")
  })
})

/**
 * Dialog grouping remediation (segment E, rescore finding): the status,
 * default-model and description rows used to render under the connection
 * divider caption, so the group claimed fields it does not own. They now sit
 * behind a second divider that names them, and the connection group stops
 * covering them.
 */
describe('llm config dialog grouping segment E', () => {
  const dialog = dialogBlock()

  it('state and notes rows move behind their own divider', () => {
    const promptAt = dialog.indexOf('data-test="llm-prompt-limit-hint"')
    const stateAt = dialog.indexOf('data-test="llm-state-divider"')
    const statusAt = dialog.indexOf('data-test="llm-status-switch"')
    const descAt = dialog.indexOf('data-test="llm-desc-input"')
    expect(promptAt, 'prompt limit helper missing').toBeGreaterThan(-1)
    expect(stateAt, 'state divider missing').toBeGreaterThan(promptAt)
    expect(stateAt, 'divider must precede the status row').toBeLessThan(statusAt)
    expect(descAt, 'description field after divider').toBeGreaterThan(stateAt)
    expect(dialog).toContain("t('llmConfig.groupState')")
  })

  it('state divider caption exists symmetrically in both locales', () => {
    expect(zhSrc).toContain("groupState: '状态与说明'") // no-cjk-keep: literal group caption screen wording under test
    expect(enSrc).toContain("groupState: 'Status and notes'")
  })
})

/**
 * Dialog wording remediation (segment F, rescore finding): three dialog strings
 * ignored the current selection or named state by negation — the off-side
 * default caption read as the negation "non-default" instead of the role the
 * row actually has, the model-type helper recited the embedding and vision
 * domains no matter which radio was selected, and the model-id placeholder
 * mixed examples from two vendors regardless of the provider picked. All
 * three now follow the form state.
 */
describe('llm config dialog wording segment F', () => {
  const dialog = dialogBlock()
  const script = viewSrc.slice(viewSrc.indexOf('<script'))

  it('off-side default caption states the role instead of the negation', () => {
    expect(dialog).toContain("form.isDefault === 1 ? t('llmConfig.tagDefault') : t('llmConfig.offTextDefault')")
    expect(zhSrc).toContain("offTextDefault: '普通模型'") // no-cjk-keep: locale value under test is the screen caption itself
    expect(enSrc).toContain("offTextDefault: 'Standard model'")
    expect(zhSrc).not.toContain("offTextDefault: '非默认'") // no-cjk-keep: retired zh caption literal asserted absent
    expect(enSrc).not.toContain("offTextDefault: 'Not default'")
  })

  it('model-type helper follows the selected radio instead of reciting all types', () => {
    expect(dialog).toMatch(/data-test="llm-type-hint"[^>]*>\{\{ t\(activeTypeHintKey\) \}\}/)
    expect(script).toContain("1: 'llmConfig.hintTypeGen'")
    expect(script).toContain("2: 'llmConfig.hintTypeEmbed'")
    expect(script).toContain("3: 'llmConfig.hintTypeVision'")
    // The old all-types sentence leaves every face (view plus both locale tracks).
    expect(viewSrc).not.toContain('hintModelType')
    expect(zhSrc).not.toContain('hintModelType:')
    expect(enSrc).not.toContain('hintModelType:')
  })

  it('three type hints each name their own domain in both locales', () => {
    const zhGen = zhSrc.match(/hintTypeGen: '([^']+)'/)?.[1] ?? ''
    const zhEmbed = zhSrc.match(/hintTypeEmbed: '([^']+)'/)?.[1] ?? ''
    const zhVision = zhSrc.match(/hintTypeVision: '([^']+)'/)?.[1] ?? ''
    expect(zhGen).toMatch(/生成/) // no-cjk-keep: locale value under test
    expect(zhEmbed).toMatch(/向量化/) // no-cjk-keep: locale value under test
    expect(zhVision).toMatch(/视觉/) // no-cjk-keep: locale value under test
    expect(enSrc).toMatch(/hintTypeGen: '[^']*Generation[^']*'/)
    expect(enSrc).toMatch(/hintTypeEmbed: '[^']*[Ee]mbedding[^']*'/)
    expect(enSrc).toMatch(/hintTypeVision: '[^']*[Vv]ision[^']*'/)
  })

  it('model-id placeholder switches with the provider and covers every catalogue entry', () => {
    expect(dialog).toContain(':placeholder="t(modelPhByProvider)"')
    const declared = viewSrc.match(/const PROVIDERS = \[([^\]]+)\]/)?.[1] ?? ''
    const providers = [...declared.matchAll(/'([^']+)'/g)].map((m) => m[1])
    // Derived shape guards, no literal count (a frozen number rots on every
    // vendor added to the suggestions).
    expect(new Set(providers).size, 'provider suggestions must not duplicate').toBe(providers.length)
    for (const must of ['openai', 'dashscope-compatible', 'volcengine-ark', 'custom']) {
      expect(providers, `suggestion list must cover ${must}`).toContain(must)
    }
    const mapBody = viewSrc.match(/const MODEL_PH_KEYS[^=]+=\s*\{([\s\S]*?)\n\}/)?.[1] ?? ''
    const mapKeys = [...mapBody.matchAll(/^\s*'?([\w-]+)'?\s*:/gm)].map((m) => m[1])
    expect(mapKeys.sort()).toEqual([...providers].sort())
    expect(script).toContain('const modelPhByProvider = computed')
    for (const key of ['modelNamePhOpenai', 'modelNamePhDeepseek', 'modelNamePhQwen',
      'modelNamePhDashscope', 'modelNamePhVolcengine', 'modelNamePhCustom']) {
      expect(zhSrc, `zh ${key}`).toContain(`${key}:`)
      expect(enSrc, `en ${key}`).toContain(`${key}:`)
    }
    // The cross-vendor static string is retired from the view and both tracks.
    expect(viewSrc).not.toContain("t('llmConfig.modelNamePh')")
    expect(zhSrc).not.toContain('modelNamePh:')
    expect(enSrc).not.toContain('modelNamePh:')
    const zhOpenai = zhSrc.match(/modelNamePhOpenai: '([^']+)'/)?.[1] ?? ''
    const zhDeepseek = zhSrc.match(/modelNamePhDeepseek: '([^']+)'/)?.[1] ?? ''
    expect(zhOpenai).toContain('gpt-4o')
    expect(zhOpenai).not.toContain('deepseek')
    expect(zhDeepseek).toContain('deepseek')
    expect(zhDeepseek).not.toContain('gpt')
  })
})

describe('embedding probe dimension contract (dim-probe slice)', () => {
  it('probe draft forwards the declared vector width', () => {
    const probeAt = viewSrc.indexOf('async function onProbe')
    expect(probeAt).toBeGreaterThan(-1)
    const probeBlock = viewSrc.slice(probeAt, viewSrc.indexOf('function probeRepairText'))
    expect(probeBlock).toContain(
      'embeddingDimension: form.modelType === 2 ? form.embeddingDimension ?? null : null')
  })

  it('every probe error token maps to a repair key defined in both locales', () => {
    const mapAt = viewSrc.indexOf('const PROBE_REPAIR_KEYS')
    expect(mapAt).toBeGreaterThan(-1)
    const mapBlock = viewSrc.slice(mapAt, viewSrc.indexOf('\n}', mapAt))
    for (const token of ['connect_refused', 'timeout', 'auth_failed', 'account_blocked',
      'model_not_found', 'rate_limited', 'provider_error', 'invalid_config', 'dim_mismatch']) {
      expect(mapBlock, `token ${token} must map to a repair key`).toContain(`${token}: '`)
    }
    const keys = [...mapBlock.matchAll(/:\s*'([^']+)'/g)].map((m) => m[1])
    expect(keys.length).toBeGreaterThanOrEqual(9)
    for (const key of keys) {
      expect(zhSrc, `zh repair key ${key}`).toContain(`${key}: '`)
      expect(enSrc, `en repair key ${key}`).toContain(`${key}: '`)
    }
  })

  it('provider select is editable so mainstream vendors need no code release', () => {
    expect(viewSrc).toMatch(/filterable[\s\S]{0,120}llm-provider-input/)
    expect(viewSrc).toMatch(/allow-create[\s\S]{0,120}llm-provider-input/)
    expect(viewSrc).toContain("'volcengine-ark'")
  })
})
