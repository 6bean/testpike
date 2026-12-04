/**
 * Error-contract locale rendering single source (user-facing i18n round one).
 *
 * The backend now emits an optional stable `message_key` plus positional
 * `params` next to the legacy `msg` fallback. One choke point in the api
 * layer resolves them: a locale hit renders the current-language sentence
 * with interpolated values, a miss (unknown key or absent field) must fall
 * back to the backend message unchanged so old endpoints keep working with
 * zero drift.
 */
import { describe, expect, it } from 'vitest'
import { resolveBizMessage } from '@/utils/bizErrorLocale'
import { setLocale } from '@/utils/i18n'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'

describe('bizErrorLocale single-source rendering', () => {
  it('renders an en-US hit with interpolated params', () => {
    setLocale('en-US')
    const text = resolveBizMessage(
      { message_key: 'http.param.missing', params: ['page'], msg: '缺少必填参数: page' },  // no-cjk-keep: bilingual zh fallback of the keyed error contract
      '请求失败',  // no-cjk-keep: bilingual zh fallback of the keyed error contract
    )
    expect(text).toContain('page')
    expect(text).toBe('Required parameter is missing: page; fill in this field in the submit form and send again (example: send "demo" for a name field)')
  })

  it('renders the zh-CN side of the same key', () => {
    setLocale('zh-CN')
    const text = resolveBizMessage(
      // no-cjk-keep: zh locale corpus assertion
      { message_key: 'http.param.missing', params: ['page'], msg: '缺少必填参数: page' }, // no-cjk-keep: zh locale corpus
      '请求失败', // no-cjk-keep: zh locale corpus
    )
    expect(text).toBe('缺少必填参数: page：请在提交表单中补填该字段后重新提交（字段名见冒号后取值，正确写法示例：名称字段传 "demo"）') // no-cjk-keep: zh locale corpus
  })

  it('resolves a label key parameter in the reader language', () => {
    // A field label or screen name travels as { key: "fields.*" } so a Chinese
    // sentence never carries an English label (and vice versa).
    setLocale('en-US')
    const en = resolveBizMessage(
      {
        message_key: 'mock.field.too_long',
        params: [{ key: 'fields.mock.rule_name' }, 120, 141],
        msg: 'Rule name carries 141 characters, above the limit of 120',
      },
      'Request failed',
    )
    expect(en).toContain('Rule name')
    expect(en).toContain('141')
    expect(en).toContain('120')
    expect(en).not.toContain('fields.')

    setLocale('zh-CN')
    const zh = resolveBizMessage(
      {
        message_key: 'mock.field.too_long',
        params: [{ key: 'fields.mock.rule_name' }, 120, 141],
        msg: 'Rule name carries 141 characters, above the limit of 120',
      },
      '请求失败',  // no-cjk-keep: zh locale corpus
    )
    expect(zh).toContain('规则名称')  // no-cjk-keep: zh locale corpus
    expect(zh).toContain('141')
    expect(zh).not.toContain('fields.')
  })

  it('renders the label key in plain form when the dictionary lacks it', () => {
    setLocale('en-US')
    const text = resolveBizMessage(
      {
        message_key: 'mock.field.blank_required',
        params: [{ key: 'fields.mock.absent_label' }, { key: 'fields.entry.mock_spaces' }],
        msg: 'absent label cannot be empty',
      },
      'Request failed',
    )
    expect(text).toContain('absent label')
    expect(text).toContain('the Mock Spaces page')
    expect(text).not.toContain('fields.')
  })

  it('falls back to the backend msg when the key is unknown', () => {
    setLocale('en-US')
    const text = resolveBizMessage(
      { message_key: 'some.domain.notSeeded', params: [], msg: '后端原文提示' }, // no-cjk-keep: backend fallback corpus
      '请求失败', // no-cjk-keep: zh locale corpus
    )
    expect(text).toBe('后端原文提示') // no-cjk-keep: backend fallback corpus
  })

  it('resolves a nested keyed reason parameter in the reader language', () => {
    // Composed refusals (an outer sentence that wraps a cause) travel as
    // { key, params } so the cause itself is localized instead of falling back
    // to the backend English sentence inside a Chinese wrapper.
    setLocale('zh-CN')
    const zh = resolveBizMessage(
      {
        message_key: 'sessionState.keepaliveRuleInvalid',
        params: [{ key: 'errors.sessionState.keepaliveRuleTypeUnsupported', params: [3, 'magic'] }],
        msg: 'Keep-alive verdict rule cannot be saved: Row 3 ...',
      },
      'fallback',
    )
    expect(zh).toContain('第 3 行')  // no-cjk-keep: zh locale corpus
    expect(zh).toContain('magic')
    expect(zh).not.toContain('errors.')
    expect(zh).not.toContain('{0}')

    setLocale('en-US')
    const en = resolveBizMessage(
      {
        message_key: 'sessionState.keepaliveRuleInvalid',
        params: [{ key: 'errors.sessionState.keepaliveRuleTypeUnsupported', params: [3, 'magic'] }],
        msg: 'Keep-alive verdict rule cannot be saved: Row 3 ...',
      },
      'fallback',
    )
    expect(en).toContain('row 3')
    expect(en).toContain('magic')
    expect(en).not.toContain('errors.')
  })

  it('keeps the legacy shape untouched when no key is present', () => {
    setLocale('en-US')
    expect(resolveBizMessage({ msg: 'Legacy business failure' }, 'fallback')).toBe('Legacy business failure')
    expect(resolveBizMessage({}, 'fallback')).toBe('fallback')
  })

  it('seeds the config.write family in both locales with identical key sets', () => {
    const zhKeys = Object.keys(zhLocale.errors.config.write).sort()
    const enKeys = Object.keys(enLocale.errors.config.write).sort()
    expect(enKeys).toEqual(zhKeys)
    expect(zhKeys.length).toBeGreaterThanOrEqual(20)
  })

  it('renders config.write.outOfRange with positional params on both sides', () => {
    setLocale('en-US')
    const en = resolveBizMessage(
      {
        message_key: 'config.write.outOfRange',
        params: ['ai.doc.summary-ratio', 0.05, 0.9, 5000],
        msg: '摘要比例必须在 0.05~0.9 区间（当前 5000）', // no-cjk-keep: legacy backend fallback corpus
      },
      'fallback',
    )
    expect(en).toContain('ai.doc.summary-ratio')
    expect(en).toContain('0.05~0.9')
    setLocale('zh-CN')
    const zhText = resolveBizMessage(
      {
        message_key: 'config.write.duplicateKey',
        params: ['ai.gen.switch'],
        msg: '配置项 ai.gen.switch 已存在', // no-cjk-keep: zh locale corpus
      },
      'fallback',
    )
    expect(zhText).toContain('ai.gen.switch')
    expect(zhText).toContain('系统配置') // no-cjk-keep: zh locale corpus assertion
  })
})
