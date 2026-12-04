import { describe, expect, it, vi } from 'vitest'

const req = vi.hoisted(() => ({ request: vi.fn() }))
vi.mock('@/api/request', () => ({
  request: req.request,
  BizError: class BizError extends Error {},
}))

import { latestClarifyAsk, latestClarifyAskForScope } from '@/utils/clarifyAsk'
import { answerAiTaskAsk, AI_TASK_STATUS } from '@/api/ai'
import viewRaw from '@/views/ai/AiGenerateView.vue?raw'
import aiApiRaw from '@/api/ai.ts?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

interface Row {
  cursor: number
  level: string
  summary: string
  detail: string | null
  landedAt: string
  scope?: string
}

function row(over: Partial<Row> = {}): Row {
  return { cursor: 1, level: 'step', summary: 'step landed', detail: null, landedAt: '', ...over }
}

function askRow(cursor: number, payload: Record<string, unknown> | string, scope?: string): Row {
  const detail = typeof payload === 'string' ? payload : JSON.stringify(payload)
  return row({ cursor, level: 'ask', summary: 'the run parked on a question', detail, scope })
}

const askPayload = {
  kind: 'clarify-ask',
  question: 'Which environment should the generated case target?',
  options: ['staging', 'production'],
  slot: 'envId',
}

describe('generation clarify ask folding', () => {
  it('folds the parked ask frame into the card shape', () => {
    expect(latestClarifyAsk([row(), askRow(3, askPayload)])).toEqual({
      question: 'Which environment should the generated case target?',
      options: ['staging', 'production'],
      missingSlot: 'envId',
    })
  })

  it('clears the card once the answer frame landed', () => {
    const answered = row({ cursor: 6, summary: 'clarify-answer' })
    expect(latestClarifyAsk([askRow(4, askPayload), answered])).toBeNull()
  })

  it('reads a drifted or broken detail as no card', () => {
    expect(latestClarifyAsk([])).toBeNull()
    expect(latestClarifyAsk([askRow(2, '{not json')])).toBeNull()
    expect(latestClarifyAsk([row({ level: 'step', detail: JSON.stringify(askPayload) })])).toBeNull()
    expect(latestClarifyAsk([askRow(2, { ...askPayload, options: ['only-one'] })])).toBeNull()
  })

  it('folds one task out of an aggregate ledger without leaking a neighbour', () => {
    const events = [
      askRow(2, askPayload, '4101'),
      askRow(3, { ...askPayload, question: 'Other task question', options: ['a', 'b'] }, '4102'),
      row({ cursor: 4, scope: '4102', summary: 'clarify-answer' }),
    ]
    expect(latestClarifyAskForScope(events, 4101)?.question).toBe(
      'Which environment should the generated case target?',
    )
    expect(latestClarifyAskForScope(events, 4102)).toBeNull()
    expect(latestClarifyAskForScope(events, 4999)).toBeNull()
  })

  it('posts the answer to the task answer door', async () => {
    req.request.mockResolvedValueOnce(true)
    await expect(answerAiTaskAsk(4101, 'staging')).resolves.toBe(true)
    expect(req.request).toHaveBeenCalledWith({
      url: '/ai/tasks/4101/answer',
      method: 'post',
      data: { answer: 'staging' },
    })
  })

  it('gives the parked status a labelled, warning-toned entry', () => {
    expect(AI_TASK_STATUS[6]).toBeDefined()
    expect(AI_TASK_STATUS[6].type).toBe('warning')
    expect(aiApiRaw).toContain("td('dict.ai.task.awaiting')")
    expect(zhRaw).toContain("awaiting: '等待回答'")
    expect(enRaw).toContain("awaiting: 'Awaiting answer'")
  })

  it('wires the card and the answer door into both generation faces', () => {
    expect(viewRaw).toContain('ChatClarifyCard')
    expect(viewRaw).toContain('answerAiTaskAsk')
    expect(viewRaw).toContain('latestClarifyAsk')
    expect(viewRaw).toContain('latestClarifyAskForScope')
    expect(viewRaw).toContain('ai-gen-ask-card')
    expect(viewRaw).toContain('ai-gen-batch-ask-card')
  })
})
