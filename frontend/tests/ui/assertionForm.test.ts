
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { ASSERTION_TYPE_META, validateAssertionRow } from '@/utils/assertionForm'

const here = dirname(fileURLToPath(import.meta.url))
const shared = JSON.parse(
  readFileSync(resolve(here, '../../../shared/assertion_form_cases.json'), 'utf-8'),
)

describe('assertionForm：正向断言行全部放行（与 core 保存闸同口径）', () => {
  for (const c of shared.positives) {
    it(`放行 ${JSON.stringify(c.row)}`, () => {
      expect(validateAssertionRow(c.row, c.protocol ?? 'http')).toBe(null)
    })
  }
})

describe('assertionForm：负向断言行逐条人话点名（判定文案单源直取，禁二套）', () => {
  for (const c of shared.negatives) {
    it(`拒绝 ${JSON.stringify(c.row)}（${c.why}）`, () => {
      const v = validateAssertionRow(c.row, c.protocol ?? 'http')
      expect(typeof v, '应给出违例人话文案').toBe('string')
      // Trajectory rows are locale-owned on the UI face (frontend renders the
      // locale sentence; the backend keeps the keyed English fallback).
      const anchors = Array.isArray(c.errorIncludesFe) ? c.errorIncludesFe : c.errorIncludes
      for (const anchor of anchors) {
        expect(v as string, `违例文案应含「${anchor}」`).toContain(anchor)
      }
    })
  }
})

describe('assertionForm：WS2 表单元数据（下拉+灰字示例，与 core 保存闸同口径）', () => {
  it('type 下拉=六枚举（含 schema 结构校验），禁自由表达式与脚本断言', () => {
    expect(Object.keys(ASSERTION_TYPE_META).sort()).toEqual(
      ['body', 'call_count_max', 'call_order', 'duration', 'extract', 'header',
        'schema', 'status', 'terminal_closed', 'tool_called',
        'ws.frequency', 'ws.order', 'ws.receive'],
    )
  })
  it('每型带灰字示例与 op 候选（status/extract/schema 无 op）', () => {
    for (const [type, meta] of Object.entries(ASSERTION_TYPE_META)) {
      expect(meta.example, `${type} 缺灰字示例`).not.toBe('')
      if (type === 'status' || type === 'extract' || type === 'schema'
        || type === 'ws.order' || type === 'ws.frequency'
        // trajectory rows are judged by the executor kernel, not the op grammar
        || type === 'tool_called' || type === 'call_order'
        || type === 'call_count_max' || type === 'terminal_closed') {
        expect(meta.ops).toEqual([])
      } else {
        expect(meta.ops.length, `${type} 缺 op 候选`).toBeGreaterThan(0)
      }
    }
  })
})

describe('assertionForm: trajectory violation bilingual track (zh/en keys complete)', () => {
  it('the nine errors.trajAssert keys exist and are non-empty in both locale resources', async () => {
    const zh = (await import('@/utils/locales/zh-CN')).default
    const en = (await import('@/utils/locales/en-US')).default
    const keys = ['toolMissing', 'orderBadMode', 'orderMissing', 'orderEmptyArray',
      'orderBadItem', 'orderBadShape', 'boundMissing', 'boundNotWhole', 'boundNegative']
    for (const k of keys) {
      expect(((zh as any).errors?.trajAssert?.[k]) ?? '', "zh errors.trajAssert." + k + " missing").not.toBe('')
      expect(((en as any).errors?.trajAssert?.[k]) ?? '', "en errors.trajAssert." + k + " missing").not.toBe('')
    }
    expect((zh as any).errors.trajAssert.boundNotWhole).toContain('必须是不小于 0 的整数') // no-cjk-keep: rendered zh locale sentence is the assertion subject
    expect((zh as any).errors.trajAssert.boundNotWhole).toContain('{0}')
  })
  it('extract metadata carries locale keys (no technical vocabulary on the label face); terminal_closed takes no operand', async () => {
    const zh = (await import('@/utils/locales/zh-CN')).default
    expect(ASSERTION_TYPE_META.extract.label).toBe('apitest.assertionType.extract.label')
    expect(((zh as any).apitest.assertionType.extract.label)).toBe('变量提取') // no-cjk-keep: the zh locale label is the assertion subject
    expect(((zh as any).apitest.assertionType.extract.label)).not.toContain('saveAs')
    expect(ASSERTION_TYPE_META.terminal_closed.noOperand).toBe(true)
  })
})
