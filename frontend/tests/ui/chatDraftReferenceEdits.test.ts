/**
 * Case-draft card reference-edit door contract.
 *
 * The AI auto-completes reference tokens inside proposed step text and lists
 * ambiguous tokens for a human pick; the card is the only place the human can
 * undo an auto-added reference or choose a canonical form BEFORE the confirm
 * ticket is asked. Mirrors the checked-subset door precedent: edits write
 * back first, a refused edit costs no ticket, an untouched card writes
 * nothing (R28), and the card face silently re-syncs to the server-confirmed
 * state without a history reload (the persisted payload carries the same
 * flags, so the next full read shows identical shapes).
 *
 * Pinned rules:
 * - the api mirror PATCHes /ai/chat/drafts/{id}/reference-edits with exactly
 *   the two server fields (revokedRefIds, confirmations);
 * - the step/reference reading fold lives single-sourced in
 *   chatCaseWriteFold (card never parses autoRefs inline);
 * - a server-undone reference shows a plain tag with no second undo button
 *   (the door refuses a repeat undo — no fake control);
 * - candidates fold into revocable entries after a write-back succeeds;
 * - both locales carry the same key set with non-empty values.
 */
import { describe, expect, it } from 'vitest'
import cardRaw from '@/components/ChatDraftCard.vue?raw'
import foldRaw from '@/composables/chatCaseWriteFold.ts?raw'
import apiRaw from '@/api/aiChat.ts?raw'
import { lookupLocale } from '../_localeLookup'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

const lookup = lookupLocale

const DRAFT_KEYS = [
  'layout.chatDock.draft.refZoneTitle',
  'layout.chatDock.draft.refUndo',
  'layout.chatDock.draft.refRestore',
  'layout.chatDock.draft.refUndoneTag',
  'layout.chatDock.draft.refCandidatesHint',
  'layout.chatDock.draft.refPick',
  'layout.chatDock.draft.refPicked',
]

describe('case-draft reference edits (undo + one-click form)', () => {
  it('api mirror PATCHes the reference-edits door with the server field names', () => {
    expect(apiRaw).toContain('export function updateDraftReferenceEdits(')
    expect(apiRaw).toMatch(/url: `\/ai\/chat\/drafts\/\$\{draftId\}\/reference-edits`,[\s\S]{0,40}method: 'patch'/)
    expect(apiRaw).toMatch(/data: \{ revokedRefIds, confirmations \}/)
  })

  it('reads both snapshot shapes through the shared fold (no inline parse in the card)', () => {
    expect(foldRaw).toContain('export function readReferenceSnapshot(')
    expect(foldRaw).toContain("'autoRefs'")
    expect(foldRaw).toContain("'refCandidates'")
    expect(cardRaw).toContain('readReferenceSnapshot')
    expect(cardRaw).not.toContain("JSON.parse(props.card.actionJson) as { steps")
  })

  it('renders an undo control per live auto-completed reference on step lines', () => {
    expect(cardRaw).toContain('data-test="chat-draft-ref-undo"')
    expect(cardRaw).toContain('toggleRefUndo(ref.id)')
    // server-undone entries are honest tags, never a dead second button
    expect(cardRaw).toContain('data-test="chat-draft-ref-undone"')
  })

  it('renders one-click form picks for ambiguous candidates', () => {
    expect(cardRaw).toContain('data-test="chat-draft-ref-candidates"')
    expect(cardRaw).toContain('data-test="chat-draft-ref-pick"')
    expect(cardRaw).toContain('chooseRefForm(cand.token, proposal)')
  })

  it('writes edits back strictly BEFORE the confirm ticket and only when dirty', () => {
    const writeAt = cardRaw.indexOf('updateDraftReferenceEdits(')
    const ticketAt = cardRaw.indexOf('await requestDraftConfirmTicket(')
    expect(writeAt).toBeGreaterThan(-1)
    expect(ticketAt).toBeGreaterThan(-1)
    expect(writeAt).toBeLessThan(ticketAt)
    expect(cardRaw).toContain('refEditsDirty.value')
    // empty edits never ride the wire (R28 no-op)
    expect(cardRaw).toContain('&& refEditsDirty.value)')
  })

  it('silently re-syncs the card face after a accepted write-back', () => {
    // baseline moves to the local edits (no spinner, no history reload) and
    // confirmed candidates fold into revocable entries
    expect(cardRaw).toContain('commitReferenceEditsLocal()')
  })

  it('both locales carry the same reference-edit keys with plain operational wording', () => {
    for (const key of DRAFT_KEYS) {
      const zh = lookup(zhCN, key)
      const en = lookup(enUS, key)
      expect(zh, `zh missing ${key}`).toBeTruthy()
      expect(en, `en missing ${key}`).toBeTruthy()
      // screen values must stay operational wording; the project term_lint
      // fifth gate owns the governance-word scan over locale value lines,
      // so no banned literals are quoted here (code face stays CJK-free).
    }
  })
})
