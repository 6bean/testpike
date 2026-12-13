/**
 * Stop-door ledger id resolution contract.
 *
 * A live pending turn only learns its assistant message id from the terminal
 * usage frame — while an answer is still streaming that field is null. The
 * dock's stop button must therefore resolve the id through the active-turn
 * door before calling abort: skipping the abort would freeze the view while
 * the run keeps burning model rounds and the ledger row stays "streaming"
 * forever (a fake door — measured live: the r1987 clarify ledger spectrum
 * clicked stop mid-run and no /abort request left the page at all).
 *
 * - the id already named by the stream wins (no redundant probe);
 * - an unsealed active row supplies the id mid-run;
 * - terminal rows (done/error/aborted) are never re-aborted;
 * - nothing resolvable yields null (the caller closes the view honestly,
 *   never invents an id).
 */
import { describe, expect, it } from 'vitest'
import { resolveStopDoorMessageId } from '@/composables/chatDockReducer'
import panelRaw from '@/components/ChatPanel.vue?raw'

describe('stop-door ledger id resolution', () => {
  it('prefers the id the terminal frame already named', () => {
    expect(resolveStopDoorMessageId(123, { id: 456, status: 'streaming' })).toBe(123)
    expect(resolveStopDoorMessageId(123, null)).toBe(123)
  })
  it('falls back to the active-turn row while the run is still streaming', () => {
    expect(resolveStopDoorMessageId(null, { id: 456, status: 'streaming' })).toBe(456)
    expect(resolveStopDoorMessageId(null, { id: 456, status: 'pending' })).toBe(456)
  })
  it('never re-aborts a terminal row and never invents an id', () => {
    expect(resolveStopDoorMessageId(null, { id: 456, status: 'done' })).toBeNull()
    expect(resolveStopDoorMessageId(null, { id: 456, status: 'error' })).toBeNull()
    expect(resolveStopDoorMessageId(null, { id: 456, status: 'aborted' })).toBeNull()
    expect(resolveStopDoorMessageId(null, null)).toBeNull()
    expect(resolveStopDoorMessageId(undefined, undefined)).toBeNull()
  })
  it('the dock stop button resolves through the active door before aborting', () => {
    const start = panelRaw.indexOf('async function stopStreaming')
    expect(start).toBeGreaterThanOrEqual(0)
    const body = panelRaw.slice(start)
    expect(body).toContain('resolveStopDoorMessageId')
    expect(body).toContain('getChatActiveTurn')
    expect(body).toContain('abortChatMessage')
  })
})
