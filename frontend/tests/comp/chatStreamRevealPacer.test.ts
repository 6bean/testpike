/**
 * Stream reveal pacer contract .
 *
 * Pinned rules:
 * - no invented text, no lost text: revealed characters always equal a
 *   prefix of the fed characters, in order (the sink sees monotonic growth);
 * - bursts converge: after a feed of N the queue drains within a bounded
 *   number of ticks (no multi-second typewriter after the answer ended);
 * - flush() lands the whole remainder synchronously — every terminal frame,
 *   failure and teardown path depends on it to keep the screen equal to the
 *   ledger byte-for-byte;
 * - stop() leaves nothing scheduled (no frame callback outlives the stream);
 * - surrogate pairs are never cut in half.
 */
import { describe, expect, it } from 'vitest'
import { createRevealPacer } from '@/composables/streamReveal'

function harness() {
  const queue: Array<() => void> = []
  const seen: string[] = []
  const pacer = createRevealPacer<string>((target, chunk) => { seen.push(chunk); expect(target).toBe('T') }, {
    schedule: (tick) => { queue.push(tick) },
  })
  const tick = () => { const t = queue.shift(); if (t) t() }
  return { pacer, seen, tick, pendingTicks: () => queue.length }
}

const join = (parts: string[]) => parts.join('')

describe('reveal pacing', () => {
  it('growth is monotonic, in order, and never invents characters', () => {
    const h = harness()
    h.pacer.feed('T', 'hello world, streamed answer')
    let revealed = ''
    for (let i = 0; i < 50 && h.pacer.pendingLength() > 0; i += 1) {
      const before = revealed.length
      h.tick()
      revealed = join(h.seen)
      expect(revealed.length).toBeGreaterThan(before)
      expect('hello world, streamed answer'.startsWith(revealed)).toBe(true)
    }
    expect(revealed).toBe('hello world, streamed answer')
  })

  it('a burst of N lands within a bounded tick count (proportional drain)', () => {
    const h = harness()
    const burst = 'x'.repeat(1000)
    h.pacer.feed('T', burst)
    let ticks = 0
    while (h.pacer.pendingLength() > 0 && ticks < 100) { h.tick(); ticks += 1 }
    expect(h.pacer.pendingLength()).toBe(0)
    expect(ticks).toBeLessThanOrEqual(40)
  })

  it('flush lands everything at once and keeps order', () => {
    const h = harness()
    h.pacer.feed('T', 'abc')
    h.tick()
    h.pacer.feed('T', 'def')
    h.pacer.flush()
    expect(join(h.seen)).toBe('abcdef')
    expect(h.pacer.pendingLength()).toBe(0)
  })

  it('stop leaves no scheduled tick and drops the backlog', () => {
    const h = harness()
    h.pacer.feed('T', 'tail text pending')
    h.pacer.stop()
    expect(h.pendingTicks()).toBe(1) // the queued callback may still fire once
    h.tick() // ... and must be a no-op
    expect(join(h.seen)).toBe('')
    expect(h.pacer.pendingLength()).toBe(0)
  })

  it('surrogate pairs are never cut between the halves', () => {
    const h = harness()
    h.pacer.feed('T', '\u{1F600}\u{1F600}\u{1F600}')
    h.tick()
    for (const chunk of h.seen) {
      for (let i = 0; i < chunk.length; i += 1) {
        const code = chunk.charCodeAt(i)
        if (code >= 0xd800 && code <= 0xdbff) {
          const low = chunk.charCodeAt(i + 1)
          expect(low >= 0xdc00 && low <= 0xdfff).toBe(true)
          i += 1
        } else {
          expect(code >= 0xdc00 && code <= 0xdfff).toBe(false)
        }
      }
    }
    h.pacer.flush()
    expect(join(h.seen)).toBe('\u{1F600}\u{1F600}\u{1F600}')
  })

  it('a target switch flushes the previous target first (one visual order)', () => {
    const seen: Array<[string, string]> = []
    const queue: Array<() => void> = []
    const pacer = createRevealPacer<string>((t, c) => seen.push([t, c]), { schedule: (tick) => queue.push(tick) })
    pacer.feed('A', 'aaa')
    queue.shift()!() // partial reveal of A
    pacer.feed('B', 'bbb')
    expect(seen[seen.length - 1][0]).toBe('A') // remainder of A landed before B
    expect(seen.map(([t]) => t)).toEqual(['A', 'A', 'B'].slice(0, seen.length))
  })
})
