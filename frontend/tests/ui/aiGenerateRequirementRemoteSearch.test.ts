/**
 * Requirement-point select on the generate page must search on the server.
 *
 * The old shape loaded one fixed page (size 100) and filtered locally, so a
 * project with more requirement points silently lost the tail of the list.
 * Pins under test:
 *  - the remote-search option merge keeps the currently selected row visible
 *    even when the fresh server page no longer contains it;
 *  - the option list never duplicates an id;
 *  - the generate view wires the select to a server-side keyword search and
 *    shows the "no requirement points" hint from the project total, not from
 *    the length of the loaded page.
 */
import { describe, expect, it } from 'vitest'
import aiGenerateRaw from '@/views/ai/AiGenerateView.vue?raw'
import { mergeRemoteOptions } from '@/utils/selectorRemote'

const option = (id: number, title = `req-${id}`) => ({ id, title })

describe('mergeRemoteOptions', () => {
  it('keeps the selected row first when the fresh page does not contain it', () => {
    const merged = mergeRemoteOptions([option(5), option(6)], 1, [option(1), option(2)])
    expect(merged.map((o) => o.id)).toEqual([1, 5, 6])
  })

  it('never duplicates the selected row when the page already carries it', () => {
    const merged = mergeRemoteOptions([option(5), option(1)], 1, [option(1)])
    expect(merged.map((o) => o.id)).toEqual([5, 1])
  })

  it('returns the incoming page untouched when nothing is selected', () => {
    const merged = mergeRemoteOptions([option(5), option(6)], null, [option(1)])
    expect(merged.map((o) => o.id)).toEqual([5, 6])
  })

  it('invents no row when the selected id is in neither page', () => {
    const merged = mergeRemoteOptions([option(5)], 9, [option(1)])
    expect(merged.map((o) => o.id)).toEqual([5])
  })

  it('drops duplicate ids inside the incoming page', () => {
    const merged = mergeRemoteOptions([option(5), option(5), option(6)], null)
    expect(merged.map((o) => o.id)).toEqual([5, 6])
  })
})

describe('generate view requirement select wiring', () => {
  const anchor = aiGenerateRaw.indexOf('data-test="ai-gen-requirement-select"')
  const selectBlock = aiGenerateRaw.slice(anchor - 400, anchor + 700)

  it('binds the select to a remote search method', () => {
    expect(selectBlock).toContain(':remote-method="onRequirementRemote"')
    expect(selectBlock).toContain(':loading="requirementLoading"')
  })

  it('searches with a server-side keyword instead of one fixed page', () => {
    expect(aiGenerateRaw).toMatch(/listRequirements\(\{[^}]*status: 1,[^}]*keyword/)
    expect(aiGenerateRaw).not.toMatch(/listRequirements\(\{ projectId: projectId\.value, status: 1, size: 100 \}\)/)
  })

  it('drives the empty hint from the project total, not the loaded page', () => {
    expect(selectBlock).toMatch(/requirementTotal === 0/)
  })

  it('resolves a prefilled requirement id that the first page does not carry', () => {
    expect(aiGenerateRaw).toMatch(/ids: \[id\]/)
  })
})
