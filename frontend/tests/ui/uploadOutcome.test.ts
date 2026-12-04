/**
 * Upload read-back outcome contract: the server parses asynchronously, so a
 * freshly accepted row is parked at status 0 (parsing) and only later turns
 * into 1 (parsed) or 2 (failed). Reading "not parsed yet" as failure made the
 * page toast a bogus "parsing failed: unknown reason" the moment a healthy
 * upload landed. The split lives here once and both the single-file and the
 * batch branches consume it (no second ladder on the page).
 */
import { describe, expect, it } from 'vitest'

import { classifyUploadOutcome } from '@/utils/uploadOutcome'

describe('uploadOutcome', () => {
  it('treats a parsing row as in progress, never as a failure', () => {
    const outcome = classifyUploadOutcome([{ name: 'a.md', status: 0, errorMsg: null }])
    expect(outcome.parsing.map((d) => d.name)).toEqual(['a.md'])
    expect(outcome.failed).toHaveLength(0)
    expect(outcome.landed).toHaveLength(0)
  })

  it('keeps landed rows silent', () => {
    const outcome = classifyUploadOutcome([{ name: 'b.pdf', status: 1, errorMsg: null }])
    expect(outcome.landed.map((d) => d.name)).toEqual(['b.pdf'])
    expect(outcome.parsing).toHaveLength(0)
    expect(outcome.failed).toHaveLength(0)
  })

  it('keeps real failures with their own reason, naming a blank when absent', () => {
    const outcome = classifyUploadOutcome([
      { name: 'c.docx', status: 2, errorMsg: 'legacy doc format refused' },
      { name: 'd.docx', status: 2, errorMsg: null },
    ])
    expect(outcome.failed.map((f) => [f.name, f.reason])).toEqual([
      ['c.docx', 'legacy doc format refused'],
      ['d.docx', ''],
    ])
  })

  it('splits a mixed batch without dropping any row', () => {
    const outcome = classifyUploadOutcome([
      { name: 'e.md', status: 0 },
      { name: 'f.md', status: 1 },
      { name: 'g.md', status: 2, errorMsg: 'too large' },
    ])
    expect(outcome.parsing).toHaveLength(1)
    expect(outcome.landed).toHaveLength(1)
    expect(outcome.failed).toHaveLength(1)
    expect(outcome.parsing.length + outcome.landed.length + outcome.failed.length).toBe(3)
  })
})
