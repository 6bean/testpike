/**
 * Vision ledger face entries contract: the three business surfaces that carry
 * vision analysis (execution failure detail, popup rule learning, chat thread)
 * each open the ONE shared ledger drawer, pre-narrowed to their own face and
 * business object, so a user never has to guess a filter in the picture queue.
 *
 * Source-level wiring assertions: what regresses first is a second ledger path,
 * a missing business-object binding (the drawer then lists foreign rows) or an
 * entry label that lands in one language only. Browser reachability of the
 * three entries is covered by the ledger entries journey.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')

const execSource = read('src/components/ExecTaskResultView.vue')
const popupSource = read('src/views/appauto/PopupRuleApprovalView.vue')
const chatActionsSource = read('src/components/ChatThreadActions.vue')
const drawerSource = read('src/components/VisionRunLedgerDrawer.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')

describe('vision ledger face entries', () => {
  it('execution failure detail opens the ledger narrowed to this task attribution face', () => {
    expect(execSource).toContain('data-test="exec-vision-ledger-btn"')
    expect(execSource).toContain('target-type="execution-failure"')
    // Archived rows on this face are keyed `task-<id>` (locate and attribution both),
    // so the door must carry that same key or the drawer lists nothing.
    expect(execSource).toContain(':target-id="`task-${task.id}`"')
    expect(execSource).toContain('feature="failure-attribution"')
    // re-run stays permission-gated: the entry passes the real permission, not true
    expect(execSource).toContain("perm:document:vision-run:rerun")
  })

  it('popup rule learning page opens the ledger narrowed to the popup learn face', () => {
    expect(popupSource).toContain('data-test="popup-rule-vision-ledger-btn"')
    expect(popupSource).toContain('target-type="popup-rule"')
    expect(popupSource).toContain('feature="popup-learn"')
    expect(popupSource).toContain('VisionRunLedgerDrawer')
  })

  it('chat thread actions open the ledger for this session pictures', () => {
    expect(chatActionsSource).toContain('data-test="chat-vision-ledger-btn"')
    expect(chatActionsSource).toContain('target-type="chat-turn"')
    expect(chatActionsSource).toContain('`session-${sessionId}`')
    expect(chatActionsSource).toContain('feature="user-image"')
    expect(chatActionsSource).toContain('VisionRunLedgerDrawer')
  })

  it('drawer accepts an initial face prefilter without hiding the wider list', () => {
    expect(drawerSource).toMatch(/feature\?: string \| null/)
    expect(drawerSource).toContain('props.feature')
    // the select stays clearable: a prefiltered entry can still widen to all faces
    expect(drawerSource).toContain('clearable')
  })

  it('entry labels exist in both locales', () => {
    for (const token of ['visionLedgerEntry:', 'visionLedgerBtn:']) {
      expect(zhSource).toContain(token)
      expect(enSource).toContain(token)
    }
  })
})
