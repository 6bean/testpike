// Handoff guidance after a contract upload succeeds (R63).
// The apiInventory uploadOk receipt must name the on-screen destination where
// endpoints become runnable requests, using the literal labels the user sees
// ("API Test" nav, "Import from API Doc" wizard entry). Guarded here so the
// sentence can never drift out of the locale single source, and pinned against
// a second hardcoded copy source inside the view.
import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const zh = ((zhCN as Record<string, unknown>).apiInventory as Record<string, string>).uploadOk
const en = ((enUS as Record<string, unknown>).apiInventory as Record<string, string>).uploadOk

const VIEW = readFileSync(
  join(__dirname, '..', '..', 'src', 'views', 'apitest', 'ApiInventoryView.vue'),
  'utf8',
)

describe('uploadOk handoff guidance (API Test -> Import from API Doc)', () => {
  it('zh receipt keeps the parse result and names the destination literals', () => {
    expect(zh).toContain('解析完成')
    expect(zh).toContain('{n}')
    expect(zh).toContain('「API 测试」')
    expect(zh).toContain('「从接口文档导入」')
    expect(zh).toContain('接口集')
  })

  it('en receipt mirrors the same journey with its on-screen literals', () => {
    expect(en).toContain('parsed')
    expect(en).toContain('{n}')
    expect(en).toContain('API Test')
    expect(en).toContain('Import from API Doc')
  })

  it('view consumes the locale key and carries no second copy source', () => {
    expect((VIEW.match(/apiInventory\.uploadOk/g) ?? []).length).toBe(2)
    expect(VIEW).not.toMatch(/解析完成/)
    expect(VIEW).not.toMatch(/从接口文档导入/)
  })
})
