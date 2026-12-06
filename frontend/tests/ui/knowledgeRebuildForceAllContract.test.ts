/**
 * Force-full-rebuild contract: the rebuild entry must offer one explicit
 * "force all" switch (off by default), spell out its cost when ticked, carry
 * the flag through the launch call, and keep the skipped-unchanged count on
 * screen even when it is zero.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const page = readFileSync(new URL('../../src/views/knowledge/KnowledgeDocListView.vue', import.meta.url), 'utf8')
const api = readFileSync(new URL('../../src/api/knowledge.ts', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

describe('knowledge rebuild force-all switch', () => {
  it('api model carries the force flag and the skipped-unchanged count', () => {
    expect(api).toContain('skippedUnchanged: number')
    expect(api).toContain('export function startKnowledgeRebuild(forceAll = false)')
    expect(api).toContain('params: { forceAll }')
  })

  it('confirm dialog offers the switch, off by default, and names its cost', () => {
    expect(page).toContain('data-test="kb-rebuild-confirm-dialog"')
    expect(page).toContain('data-test="kb-rebuild-force-all"')
    expect(page).toContain("t('knowledge.rebuildForceAllLabel')")
    expect(page).toContain("t('knowledge.rebuildForceAllHint')")
    // the switch starts unticked on every open
    expect(page).toContain('forceAll.value = false')
    expect(page).toContain('startKnowledgeRebuild(forceAll.value)')
    // the plain message-box confirm is replaced by the dialog above
    expect(page).not.toContain('ElMessageBox.confirm(')
  })

  it('result dialog shows the skipped-unchanged row even at zero', () => {
    expect(page).toContain('data-test="kb-rebuild-skipped-unchanged"')
    expect(page).toContain("t('knowledge.rebuildSkippedUnchanged')")
    expect(page).toContain('result.skippedUnchanged ?? 0')
  })

  it('result dialog reports documents skipped because their project was deleted', () => {
    expect(api).toContain('orphanSkipped: number')
    expect(page).toContain('data-test="kb-rebuild-orphan-skipped"')
    expect(page).toContain("t('knowledge.rebuildOrphanSkipped')")
    expect(zh).toContain('rebuildOrphanSkipped')
    expect(en).toContain('rebuildOrphanSkipped')
  })

  it('both locales carry the three keys', () => {
    for (const dict of [zh, en]) {
      expect(dict).toContain('rebuildForceAllLabel:')
      expect(dict).toContain('rebuildForceAllHint:')
      expect(dict).toContain('rebuildSkippedUnchanged:')
    }
  })
})
