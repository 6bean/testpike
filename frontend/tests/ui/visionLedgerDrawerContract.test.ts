/**
 * Vision analysis ledger drawer contract: the drawer reads the admin ledger
 * bridge through the one api mirror, offers a re-run only for a face the
 * registry marks re-runnable, translates the server reason keys into user
 * words in both locales, and keeps constant geometry (capped inner list, no
 * bleed margins that would push a phantom scrollbar).
 *
 * Source-level assertions only: the wiring is what regresses first (a second
 * ledger path, a re-run button that stays enabled on a face without a door, a
 * locale group added to one language only). Behaviour on a real page is
 * covered by the browser journey of the picture confirmation queue.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

const ROOT = join(__dirname, '..', '..')
const read = (rel: string): string => readFileSync(join(ROOT, rel), 'utf8')

const apiSource = read('src/api/vision.ts')
const drawerSource = read('src/components/VisionRunLedgerDrawer.vue')
const hostSource = read('src/components/ImageLinkQueueDialog.vue')
const zhSource = read('src/utils/locales/zh-CN.ts')
const enSource = read('src/utils/locales/en-US.ts')

const FACE_TOKENS = [
  'prototype-summary',
  'verbatim-transcript',
  'failure-screenshot',
  'user-image',
  'visual-locate',
  'popup-learn',
  'failure-attribution',
]

const REASON_KEYS = [
  'chat_material_missing',
  'execution_material_missing',
  'popup_material_missing',
  'transcript_document_level',
]

describe('vision analysis ledger drawer', () => {
  it('mirrors the four admin ledger doors and invents no second path', () => {
    expect(apiSource).toContain("url: '/vision/features'")
    expect(apiSource).toContain("url: '/vision/runs'")
    expect(apiSource).toContain('url: `/vision/runs/${runId}`')
    expect(apiSource).toContain('url: `/vision/runs/${runId}/rerun`')
    expect(apiSource).toMatch(/export function listVisionFeatures\(/)
    expect(apiSource).toMatch(/export function listVisionRuns\(/)
    expect(apiSource).toMatch(/export function getVisionRun\(/)
    expect(apiSource).toMatch(/export function rerunVisionRun\(/)
    // every request goes through the shared client, never a bare fetch
    expect(apiSource).not.toMatch(/\bfetch\(/)
  })

  it('offers re-run only for a face the registry marks re-runnable, and explains the rest', () => {
    expect(drawerSource).toContain('faceRerunnable(row.feature)')
    expect(drawerSource).toContain('featureReasonKey(row.feature)')
    expect(drawerSource).toContain("rerunnable === true")
    // the disabled branch names the reason instead of leaving a dead button
    expect(drawerSource).toContain(':content="reasonText(featureReasonKey(row.feature))"')
    // write gate is stated, not silently ignored
    expect(drawerSource).toContain('v-if="!canRerun"')
    expect(drawerSource).toContain("t('document.visionLedger.gateHint')")
  })

  it('translates server reason keys and shows the existing door by name', () => {
    expect(drawerSource).toContain("key.startsWith('vision.rerun.')")
    expect(drawerSource).toContain('document.visionLedger.reason.${short}')
    expect(drawerSource).toContain('receipt.door')
    expect(drawerSource).toContain('doorImageRetranscribe')
    // a face without a door answers with its reason, never a fabricated path
    expect(drawerSource).toContain('t(\'document.visionLedger.rerunNoDoor\'')
  })

  it('keeps constant geometry: capped inner list and no bleed margins', () => {
    // width rides the theme md tier literal (480/720/1080) instead of an ad-hoc value
    expect(drawerSource).toContain('size="720px"')
    expect(drawerSource).toContain('max-height="440"')
    expect(drawerSource).not.toMatch(/margin:\s*-/)
    expect(drawerSource).not.toMatch(/margin-(top|bottom|left|right):\s*-/)
  })

  it('is wired into the picture confirmation queue for the current document', () => {
    expect(hostSource).toContain("import VisionRunLedgerDrawer from '@/components/VisionRunLedgerDrawer.vue'")
    expect(hostSource).toContain('target-type="document-image"')
    expect(hostSource).toContain(':target-id="docId"')
    expect(hostSource).toContain('data-test="img-queue-vision-ledger-btn"')
  })

  it('carries the same locale keys in both languages', () => {
    for (const source of [zhSource, enSource]) {
      expect(source).toContain('visionLedger: {')
      for (const token of FACE_TOKENS) {
        expect(source).toContain(`'${token}': `)
      }
      for (const reason of REASON_KEYS) {
        expect(source).toContain(`${reason}: `)
      }
      for (const key of ['entry', 'title', 'empty', 'rerunBtn', 'gateHint', 'rerunDoor', 'rerunNoDoor',
        'rerunReplayed', 'reasonMaterialMissing', 'reasonMaterialTooLarge', 'reasonRerunFailed',
        'loadFail', 'rerunFail']) {
        expect(source).toContain(`${key}: `)
      }
    }
  })

  it('tells the replayed answer apart from the existing-door and the refusal answers', () => {
    expect(drawerSource).toContain("receipt.outcome === 'replayed'")
    expect(drawerSource).toContain("t('document.visionLedger.rerunReplayed'")
    expect(drawerSource).toContain("'vision.rerun.material_missing': 'reasonMaterialMissing'")
    expect(drawerSource).toContain("'vision.rerun.material_too_large': 'reasonMaterialTooLarge'")
    expect(drawerSource).toContain("'vision.rerun.failed': 'reasonRerunFailed'")
  })
})
