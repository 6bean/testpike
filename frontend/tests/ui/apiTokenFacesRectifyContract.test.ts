/**
 * API-token faces rectification contract (vision review closure, round 2).
 * Locks the structural facts behind the current rectification list:
 * - the detail drawer is one bare-list shape across all three sections: the
 *   nested usage card frame is gone, divider lines under the section headers
 *   carry the grouping, and every label column sits on one shared token;
 * - multi-value chip faces wrap with a row gap instead of squeezing one line;
 * - the create/edit dialog keeps one field pitch (24px) and the hint stays
 *   8px under its own control without trailing margin, so helper copy cannot
 *   stretch the field rhythm;
 * - the expiry field names its default rule below the control (the required
 *   star rule stays honest);
 * - the rotate/revoke confirmations name the keep-side action on the
 *   secondary button, speak of external systems (not bare integrations) and
 *   keep the full API-token appellation in the lead;
 * - the rotate confirmation still emphasizes its irreversible clauses
 *   through escaped HTML segments (single-source escape helper, bilingual
 *   parity, full sentence reconstructable from the fragments).
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const page = readFileSync(new URL('../../src/views/token/ApiTokenView.vue', import.meta.url), 'utf8')
const theme = readFileSync(new URL('../../src/styles/theme.scss', import.meta.url), 'utf8')

const zh = (zhCN as Record<string, Record<string, string>>).apiToken
const en = (enUS as Record<string, Record<string, string>>).apiToken

describe('api token faces rectification contract', () => {
  it('drawer sections share one bare-list shape with no nested card frame', () => {
    expect(page).toContain('class="token-detail"')
    expect(page).not.toContain('token-detail__grid--fill')
    expect(page).not.toContain('token-detail__hint--fill')
    expect(page).not.toMatch(/\.token-detail__grid--fill \{/)
    expect(page).not.toMatch(/\.token-detail__hint--fill \{/)
    // three grids render under divider-topped section headers
    expect(page.match(/class="token-detail__grid"/g)?.length).toBe(3)
    expect(page).toMatch(/\.token-detail__sub \{[^}]*border-top: 1px solid var\(--el-border-color-lighter\);/)
    // the leading header must be excluded by a compound selector (same-specificity
    // order alone loses the cascade, proven by the r2264 live geometry probe)
    expect(page).toMatch(/\.token-detail__sub\.token-detail__sub--first \{[^}]*border-top: none;/)
    expect(page).toMatch(/\.token-detail \{[^}]*display: flex;[^}]*flex-direction: column;(?![^}]*min-height: 100%;)/)
    expect(page).toContain('data-test="token-detail-footer"')
    expect(page).toContain('data-test="token-detail-copy-fp"')
    expect(page).toContain('data-test="token-detail-close"')
  })

  it('label column shares one token, values keep one baseline, labels never wrap', () => {
    expect(theme).toContain('--tp-token-label-col')
    expect(page).toMatch(/\.token-detail__grid \{[^}]*grid-template-columns: var\(--tp-token-label-col[^}]*align-items: baseline;/)
    expect(page).toMatch(/\.token-detail__grid dt \{[^}]*white-space: nowrap;/)
  })

  it('chip faces wrap with a row gap at worst scale', () => {
    expect(page).toMatch(/\.chip-wrap \{[^}]*flex-wrap: wrap;[^}]*gap: 6px;/)
    // table cells and both drawer rows carry the wrap container
    expect(page.match(/class="chip-wrap"/g)?.length).toBe(4)
  })

  it('dialog keeps one field pitch and the hint stays tied, not trailing', () => {
    expect(page).toContain('<el-form class="token-form"')
    expect(page).toMatch(/\.token-form :deep\(\.el-form-item\) \{[^}]*margin-bottom: 24px;/)
    expect(page).toMatch(/\.scope-help \{[^}]*margin-top: 8px;[^}]*margin-bottom: 0;/)
    expect(page).not.toMatch(/\.scope-help \{[^}]*margin-bottom: 12px;/)
  })

  it('expiry field names its default rule below the control', () => {
    expect(page).toContain('data-test="token-expires-hint"')
    for (const track of [zh, en]) {
      expect(typeof track.expiresHint).toBe('string')
      expect(track.expiresHint.length).toBeGreaterThan(0)
    }
    expect(zh.expiresHint).toContain('永久')
    expect(en.expiresHint.toLowerCase()).toContain('never expires')
  })

  it('irreversible confirmations name the keep-side and the external systems', () => {
    expect(page.match(/cancelButtonText: t\('apiToken\.keepTokenBtn'\)/g)?.length).toBe(2)
    expect(page).not.toMatch(/apiToken\.rotateConfirmBtn'\), cancelButtonText: t\('common\.cancel'\)/)
    for (const track of [zh, en]) {
      expect(track.keepTokenBtn.length).toBeGreaterThan(0)
      expect(track.revokeConfirm).not.toContain('取消')
      expect(track.rotateConfirmTail).toContain(track.keepTokenBtn)
    }
    expect(zh.revokeConfirm).toContain('外部系统')
    expect(zh.revokeConfirm).not.toContain('外部接入')
    expect(zh.rotateConfirmTail).not.toContain('外部接入')
    expect(en.revokeConfirm.toLowerCase()).toContain('external systems')
    expect(en.revokeConfirm).not.toContain('external integrations')
    // full appellation in the lead of both confirmations and the result titles
    expect(zh.rotateConfirmLead).toContain('API Token')
    expect(zh.revokeConfirm).toContain('API Token')
    expect(en.rotateConfirmLead).toContain('API token')
    expect(zh.plainTitle).toContain('API Token')
    expect(zh.plainTitleRotate).toContain('API Token')
  })

  it('helper copy stays short so the dialog density holds', () => {
    expect(zh.projectScopeHintUnset.length).toBeLessThanOrEqual(70)
    expect(zh.projectScopeHintUnset).toContain('受限项目')
    expect(zh.projectScopeHintUnset).toContain('随时调整')
    expect(en.projectScopeHintUnset).toContain('Restricted projects')
  })

  it('rotate confirmation emphasizes the irreversible clauses through escaped html', () => {
    expect(page).toContain('dangerouslyUseHTMLString: true')
    expect(page).toContain("from '@/utils/errorGuidance'")
    expect(page).toContain("seg('rotateConfirmKey1')")
    expect(page).toContain("seg('rotateConfirmKey2')")
  })

  it('bilingual fragments reconstruct the full sentence and the old monolith is gone', () => {
    for (const track of [zh, en]) {
      expect(track.rotateConfirm).toBeUndefined()
      for (const key of [
        'rotateConfirmLead', 'rotateConfirmKey1', 'rotateConfirmMid',
        'rotateConfirmKey2', 'rotateConfirmTail', 'copyFingerprint', 'detailDone',
      ]) {
        expect(typeof track[key]).toBe('string')
        expect(track[key].length).toBeGreaterThan(0)
      }
    }
    const zhFull = zh.rotateConfirmLead + zh.rotateConfirmKey1 + zh.rotateConfirmMid
      + zh.rotateConfirmKey2 + zh.rotateConfirmTail
    expect(zhFull).toContain('确定轮换 API Token「{name}」（{fp}）吗？轮换会立即作废旧明文')
    expect(zhFull).toContain('关闭后无法再次查看，请立即复制保存')
    const enFull = en.rotateConfirmLead + en.rotateConfirmKey1 + en.rotateConfirmMid
      + en.rotateConfirmKey2 + en.rotateConfirmTail
    expect(enFull).toContain('Rotation invalidates the old plaintext immediately and issues a new one.')
    expect(enFull).toContain('it cannot be viewed again. Every external system')
  })
})
