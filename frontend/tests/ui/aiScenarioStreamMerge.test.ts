import { describe, expect, it } from 'vitest'
import {
  mergeStreamedPreviewRows,
  scenarioSelectionKey,
  type ScenarioPreviewRow,
} from '../../src/utils/aiScenarioSelection'

function row(id: number, seq: number, scenarioCount: number): ScenarioPreviewRow {
  return {
    id,
    batchId: 1,
    seq,
    projectId: 1,
    requirementText: `requirement ${seq}`,
    priority: 1,
    expansionEnabled: true,
    scenarios: Array.from({ length: scenarioCount }, (_, index) => ({
      kind: 'main-flow',
      title: `scenario ${index}`,
      anchor: 'anchor text',
    })),
    roundsUsed: 1,
    modelCalls: 2,
    converged: true,
  }
}

describe('streamed preview read-back merge', () => {
  it('selects the scenario cells of a row that just landed', () => {
    const first = mergeStreamedPreviewRows([], [row(11, 0, 2)], new Set())
    expect(first.rows.map((r) => r.id)).toEqual([11])
    expect([...first.selected].sort()).toEqual(
      [scenarioSelectionKey(11, 0), scenarioSelectionKey(11, 1)].sort(),
    )
  })

  it('keeps the operator ticks on rows that stay and only auto-selects the newcomer', () => {
    const before = [row(11, 0, 2)]
    const kept = new Set([scenarioSelectionKey(11, 0)])
    const merged = mergeStreamedPreviewRows(before, [row(11, 0, 2), row(12, 1, 1)], kept)
    expect(merged.rows.map((r) => r.id)).toEqual([11, 12])
    expect(merged.selected.has(scenarioSelectionKey(11, 0))).toBe(true)
    expect(merged.selected.has(scenarioSelectionKey(11, 1))).toBe(false)
    expect(merged.selected.has(scenarioSelectionKey(12, 0))).toBe(true)
  })

  it('drops a tick whose row is gone from the server list instead of inventing work', () => {
    const before = [row(11, 0, 1), row(12, 1, 1)]
    const kept = new Set([scenarioSelectionKey(11, 0), scenarioSelectionKey(12, 0)])
    const merged = mergeStreamedPreviewRows(before, [row(11, 0, 1)], kept)
    expect(merged.rows.map((r) => r.id)).toEqual([11])
    expect(merged.selected.has(scenarioSelectionKey(12, 0))).toBe(false)
    expect(merged.selected.has(scenarioSelectionKey(11, 0))).toBe(true)
  })

  it('adopts the server order rather than the arrival order', () => {
    const before = [row(11, 0, 1)]
    const merged = mergeStreamedPreviewRows(before, [row(11, 0, 1), row(12, 1, 1), row(13, 2, 0)], new Set())
    expect(merged.rows.map((r) => r.seq)).toEqual([0, 1, 2])
    // only the newcomer is auto-selected; the row already on screen follows the operator's set
    expect([...merged.selected]).toEqual([scenarioSelectionKey(12, 0)])
  })
})
