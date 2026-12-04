/**
 * Bulk data-enrichment loop contract (report ⑦: "the contract-version picker
 * in the AI data enrichment · bulk dialog is unusable").
 *
 * The picker is only the visible end of the chain, so this suite pins the whole
 * closure — not just "the select has options":
 *  1. the dialog preselects the newest contract version of the space's project
 *     and never renders a bare disabled picker (empty project → empty state with
 *     the contract-import door that lives on the same page);
 *  2. filing carries the chosen contract version to the job door;
 *  3. the run's process tail is on screen while it runs, and its terminal frame
 *     hands off to the artifact (drafts-ready) or re-opens the same filing
 *     (failure seal);
 *  4. the human confirm gate is per row: refused drafts are named and re-ticked
 *     so the retry re-submits exactly them (core lands each row in its own
 *     transaction and returns that receipt);
 *  5. every new user-facing sentence exists on BOTH locale tracks (no English
 *     hard-coded on screen, no Chinese-only key).
 */
import { describe, expect, it } from 'vitest'

import docsRaw from '@/views/mock/MockDocsView.vue?raw'
import mockApiRaw from '@/api/mock.ts?raw'
import specApiRaw from '@/api/apiSpec.ts?raw'
import wireRaw from '@/utils/serverTextWire.ts?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'
import { pickLatestSpecVersion } from '@/api/apiSpec'
import { isMockEnrichFailureRow, isMockEnrichReadyRow, isMockEnrichTerminalRow } from '@/api/mock'

describe('bulk enrichment: newest contract version is the default pick', () => {
  it('picks the highest specVersion regardless of list order', () => {
    const rows = [
      { id: 11, specVersion: 1 },
      { id: 12, specVersion: 3 },
      { id: 13, specVersion: 2 },
    ]
    expect(pickLatestSpecVersion(rows)?.id).toBe(12)
  })

  it('breaks a version tie by the newest row id so the answer is deterministic', () => {
    const rows = [
      { id: 21, specVersion: 4 },
      { id: 25, specVersion: 4 },
    ]
    expect(pickLatestSpecVersion(rows)?.id).toBe(25)
  })

  it('answers null on an empty project (the dialog then shows the empty state)', () => {
    expect(pickLatestSpecVersion([])).toBeNull()
  })
})

describe('bulk enrichment: dialog is never a bare disabled picker', () => {
  it('renders a loading beat, an empty state with the import door, then the picker', () => {
    expect(docsRaw).toContain('mock-ai-bulk-loading')
    expect(docsRaw).toContain('mock-ai-bulk-spec-empty')
    expect(docsRaw).toContain('mockAi.bulkSpecEmpty')
    expect(docsRaw).toContain('mockAi.bulkGoImport')
    // the empty state's door opens the wizard mounted on this very page
    expect(docsRaw).toMatch(/@action="gotoContractImport"/)
    expect(docsRaw).toMatch(/function gotoContractImport\(\)[\s\S]{0,120}stubDirectOpen\.value = true/)
  })

  it('preselects the version this operator filed last, else the newest one', () => {
    expect(docsRaw).toContain('pickLatestSpecVersion')
    expect(docsRaw).toMatch(/lastBulkSpecId/)
    // the remember-first rule: a retry opens on the same contract
    expect(docsRaw).toMatch(/rows\.find\(\(row\) => row\.id === lastBulkSpecId\.value\)[\s\S]{0,120}pickLatestSpecVersion/)
  })

  it('sorts the picker newest first and shows the endpoint count of the choice', () => {
    expect(docsRaw).toMatch(/function sortSpecVersionsNewestFirst[\s\S]{0,160}b\.specVersion - a\.specVersion/)
    expect(docsRaw).toContain('bulkSpecLabel')
    expect(docsRaw).toContain('mock-ai-bulk-spec-summary')
    expect(docsRaw).toContain('mockAi.bulkSpecSummary')
  })

  it('stops the submit before the round-trip when there is nothing to file', () => {
    expect(docsRaw).toMatch(/:disabled="!bulkSpecRows\.length \|\| bulkSpecId === null"/)
    expect(docsRaw).toContain('mockAi.bulkNeedsSpec')
  })

  it('files the picked contract version through the spec-enrich job door', () => {
    expect(docsRaw).toMatch(/jobType: 'spec-enrich'/)
    expect(docsRaw).toMatch(/specId: bulkSpecId\.value/)
  })
})

describe('bulk enrichment: tail terminal hand-off and per-row confirm', () => {
  it('judges the terminal frames through the exported wire predicates only', () => {
    expect(isMockEnrichReadyRow({ summary: '草稿就绪：共 12 条完善草稿待人工勾选确认' })).toBe(true)
    expect(isMockEnrichReadyRow({ summary: '执行失败：模型超时' })).toBe(false)
    expect(isMockEnrichFailureRow({ summary: '执行失败：模型超时' })).toBe(true)
    expect(isMockEnrichFailureRow({ summary: '草稿就绪：共 12 条' })).toBe(false)
    // both are terminal rows, so the shared tail still closes on either seal
    expect(isMockEnrichTerminalRow({ summary: '执行失败：模型超时' })).toBe(true)
    // the literals stay single-sourced in serverTextWire (emitter contract)
    expect(wireRaw).toContain("export const MOCK_ENRICH_TERMINAL_PREFIXES")
    expect(mockApiRaw).toMatch(/startsWith\(MOCK_ENRICH_TERMINAL_PREFIXES\[0\]\)/)
    expect(mockApiRaw).toMatch(/startsWith\(MOCK_ENRICH_TERMINAL_PREFIXES\[1\]\)/)
  })

  it('offers the artifact on drafts-ready and the re-file on the failure seal', () => {
    expect(docsRaw).toContain('mock-ai-enrich-open-artifact')
    expect(docsRaw).toContain('mockAi.enrichOpenArtifact')
    expect(docsRaw).toContain('mock-ai-enrich-refile')
    expect(docsRaw).toContain('mockAi.enrichRefile')
    expect(docsRaw).toMatch(/const tailReady = computed\(\(\) => jobTailEvents\.value\.some\(isMockEnrichReadyRow\)\)/)
    expect(docsRaw).toMatch(/const tailFailed = computed\(\(\) => jobTailEvents\.value\.some\(isMockEnrichFailureRow\)\)/)
    // opening the artifact re-reads the job when the card is stale, so the
    // drawer's read-only posture follows the real status
    expect(docsRaw).toMatch(/function openTailArtifact[\s\S]{0,400}getAiJob\(jobId\)/)
  })

  it('keeps the terminal hand-off standing after the shared tail closes itself', () => {
    // the tail component closes on the terminal frame (dwell); the artifact
    // door must outlive it or the operator finds a vanished button
    expect(docsRaw).toMatch(/const tailPanelOpen = computed\(\s*\(\) => jobTailOpen\.value/)
    expect(docsRaw).toMatch(/<div v-if="tailPanelOpen" class="enrich-tail-panel"/)
    expect(docsRaw).toMatch(/<TaskTailDrawer\s+v-if="jobTailOpen"/)
    expect(docsRaw).toContain('mock-ai-enrich-dismiss')
    expect(docsRaw).toContain('mockAi.enrichDismiss')
  })

  it('names refused rows and re-ticks exactly them for the retry', () => {
    expect(mockApiRaw).toContain('export interface MockAiJobConfirmFailure')
    expect(mockApiRaw).toContain('export interface MockAiJobConfirmResult')
    expect(mockApiRaw).toMatch(/Promise<MockAiJobConfirmResult>/)
    expect(docsRaw).toContain('mock-ai-confirm-failures')
    expect(docsRaw).toContain('mock-ai-confirm-failure-row')
    expect(docsRaw).toContain('mockAi.confirmFailedTitle')
    expect(docsRaw).toContain('mockAi.confirmRetryFailed')
    // the receipt index maps back to the submitted tick positions
    expect(docsRaw).toMatch(/const submitted = \[\.\.\.aiTicked\.value\]/)
    expect(docsRaw).toMatch(/failures\s*\n?\s*\.map\(\(row\) => submitted\[row\.index\]\)/)
  })
})

describe('bulk enrichment: locale tracks carry every new sentence', () => {
  const keys = [
    'bulkLoading',
    'bulkSpecEmpty',
    'bulkSpecEmptyHint',
    'bulkGoImport',
    'bulkSpecSummary',
    'bulkTailTitle',
    'enrichOpenArtifact',
    'enrichRefile',
    'enrichDismiss',
    'confirmFailedTitle',
    'confirmFailNoName',
    'confirmFailNoReason',
    'confirmRetryFailed',
    'confirmPartial',
  ]

  it('zh-CN carries the bulk-enrichment key family', () => {
    const block = zhRaw.slice(zhRaw.indexOf('    bulkEntry:'))
    for (const key of keys) expect(block).toContain(`${key}:`)
  })

  it('en-US carries the same key family (no English falls back to Chinese)', () => {
    const block = enRaw.slice(enRaw.indexOf('    bulkEntry:'))
    for (const key of keys) expect(block).toContain(`${key}:`)
  })
})
