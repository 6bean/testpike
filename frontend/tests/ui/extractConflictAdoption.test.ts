/**
 * Conflict adoption door wiring contract (source-as-text).
 *
 * Pinned rules (cross-document joint-run conflict cards, adoption door):
 *  - the api mirror carries both new preview keys verbatim (ambiguity list,
 *    conflict card list with resolvedDocumentId) — a dropped key would make
 *    booked cards invisible to the reviewer;
 *  - the adopt action posts the card title plus the chosen document id through
 *    the admin adoption door; the server rewrites every row carrying that title
 *    and pins the card closed;
 *  - a booked card answers with exactly one click per face (no wizard), and a
 *    double click can never fire two POSTs (single in-flight gate);
 *  - an already-adopted card reads a closed mark and offers no further button;
 *  - ambiguity spans echo as a per-row marker so the reviewer sees which
 *    expressions the extraction flagged for a second look;
 *  - after a successful adoption the preview re-reads silently (no manual
 *    refresh instruction on screen), and the toast names the closed card.
 */
import { describe, expect, it } from 'vitest'
import apiRaw from '@/api/document.ts?raw'
import viewRaw from '@/views/ai/ExtractPreviewDialog.vue?raw'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const lookup = lookupLocale

describe('conflict adoption door wiring', () => {
  it('api layer mirrors both booked keys and the clash faces', () => {
    expect(apiRaw).toMatch(/export interface ExtractionConflictClash \{[^}]*documentId/)
    expect(apiRaw).toMatch(/export interface ExtractionConflictCard \{[^}]*resolvedDocumentId/)
    expect(apiRaw).toMatch(/ambiguity\?: string\[\] \| null/)
    expect(apiRaw).toMatch(/conflict\?: ExtractionConflictCard\[\] \| null/)
  })

  it('adoption door posts title plus chosen document id through the admin route', () => {
    expect(apiRaw).toMatch(/export function resolveExtractionConflict\(/)
    expect(apiRaw).toContain('/extraction/resolve-conflict')
    expect(apiRaw).toMatch(/data: \{ cardTitle, chosenDocumentId \}/)
  })

  it('dialog books one adopt click per pending face and a closed mark per resolved card', () => {
    expect(viewRaw).toContain('data-test="extract-conflict-card"')
    expect(viewRaw).toContain('data-test="extract-conflict-adopt"')
    expect(viewRaw).toContain('data-test="extract-conflict-adopted"')
    expect(viewRaw).toContain('data-test="extract-ambiguity-tag"')
  })

  it('in-flight gate blocks a second adoption submit and the preview re-reads after success', () => {
    expect(viewRaw).toMatch(/conflictResolving\.value !== null/)
    expect(viewRaw).toMatch(/:disabled="conflictResolving !== null"/)
    expect(viewRaw).toMatch(/await resolveExtractionConflict\(/)
    expect(viewRaw).toMatch(/await loadPreview\(page\.value\)/)
  })

  it('adoption outcome toasts name the card and exist in both locales', () => {
    expect(viewRaw).toMatch(/t\('document\.extractConflictAdoptedToast', \{ title: card\.title \}\)/)
    const keys = [
      'document.extractColConflict',
      'document.extractAmbiguityChip',
      'document.extractConflictAdopt',
      'document.extractConflictAdopted',
      'document.extractConflictAdoptedToast',
      'document.extractConflictAdoptFailed',
    ]
    for (const key of keys) {
      expect(lookup(zhCN, key), `zh missing ${key}`).toBeTruthy()
      expect(lookup(enUS, key), `en missing ${key}`).toBeTruthy()
    }
    expect(String(lookup(zhCN, 'document.extractColConflict'))).toContain('矛盾')
  })
})
