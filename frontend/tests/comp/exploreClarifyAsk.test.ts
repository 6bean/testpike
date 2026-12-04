import { describe, expect, it, vi } from 'vitest'

const req = vi.hoisted(() => ({ request: vi.fn() }))
vi.mock('@/api/request', () => ({
  request: req.request,
  BizError: class BizError extends Error {},
}))

import { latestExploreAsk, EXPLORE_ANSWER_FRAME_SUMMARY } from '@/views/explore/exploreAsk'
import { postExploreAnswer } from '@/api/explore'
import viewRaw from '@/views/explore/ExploreDetailView.vue?raw'
import cardRaw from '@/components/ChatClarifyCard.vue?raw'

interface Row {
  cursor: number
  level: string
  summary: string
  detail: string | null
  landedAt: string
}

function row(over: Partial<Row> = {}): Row {
  return { cursor: 1, level: 'step', summary: 'step landed', detail: null, landedAt: '', ...over }
}

function askRow(cursor: number, payload: Record<string, unknown> | string): Row {
  const detail = typeof payload === 'string' ? payload : JSON.stringify(payload)
  return row({ cursor, level: 'ask', summary: 'the run parked on a question', detail })
}

const askPayload = {
  kind: 'clarify-ask',
  question: 'Which environment should the run target?',
  options: ['staging', 'production'],
  slot: 'envId',
  stepSeq: 7,
}

describe('explore clarify ask frame folding', () => {
  it('folds the parked ask frame into the card shape', () => {
    const card = latestExploreAsk([row(), askRow(3, askPayload)])
    expect(card).toEqual({
      question: 'Which environment should the run target?',
      options: ['staging', 'production'],
      missingSlot: 'envId',
    })
  })

  it('keeps only the newest ask and drops the older one', () => {
    const older = askPayload
    const newer = { ...askPayload, question: 'Which browser profile?', options: ['a', 'b'], slot: '' }
    const card = latestExploreAsk([askRow(2, older), row({ cursor: 3 }), askRow(5, newer)])
    expect(card?.question).toBe('Which browser profile?')
    expect(card?.missingSlot).toBe('')
  })

  it('reports no card once the answer frame landed after the ask', () => {
    const answered = row({
      cursor: 9,
      level: 'step',
      summary: EXPLORE_ANSWER_FRAME_SUMMARY,
      detail: JSON.stringify({ kind: 'clarify-answer', answer: 'staging' }),
    })
    expect(latestExploreAsk([askRow(4, askPayload), answered])).toBeNull()
  })

  it('ignores broken detail text and non-ask levels instead of guessing', () => {
    expect(latestExploreAsk([askRow(2, '{not json')])).toBeNull()
    expect(latestExploreAsk([row({ level: 'step', detail: JSON.stringify(askPayload) })])).toBeNull()
    expect(latestExploreAsk([askRow(2, { ...askPayload, options: ['only-one'] })])).toBeNull()
    expect(latestExploreAsk([askRow(2, { ...askPayload, question: '  ' })])).toBeNull()
    expect(latestExploreAsk([])).toBeNull()
  })

  it('posts the answer to the session answer door with the chosen option', async () => {
    req.request.mockResolvedValueOnce({ session: { id: 12 }, dispatched: true })
    await postExploreAnswer(12, { answer: 'staging', slot: 'envId', optionIndex: 0 })
    expect(req.request).toHaveBeenCalledWith({
      url: '/explore/sessions/12/answers',
      method: 'post',
      data: { answer: 'staging', slot: 'envId', optionIndex: 0 },
    })
  })

  it('wires the card into the detail page instead of leaving the helper orphaned', () => {
    expect(viewRaw).toContain('latestExploreAsk')
    expect(viewRaw).toContain('postExploreAnswer')
    expect(viewRaw).toContain('ChatClarifyCard')
    expect(cardRaw).toContain('showHint')
  })
})
