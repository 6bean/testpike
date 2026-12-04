/**
 * Material-import door contract (spec import wizard, traffic capture source).
 *
 * The admin door POST /api/v1/api-specs/import-material is live and proven by
 * the L3 journey, but the user-facing entrance was missing: a captured HAR /
 * curl / Postman file had no way in. This contract pins the whole chain shut:
 * 1. the api mirror sends the multipart exactly like the server controller
 *    (part "file" + projectId/name params, explicit long timeout);
 * 2. the import wizard carries a dedicated material tab (its own wording —
 *    traffic material, not the OpenAPI contract upload door) with an R71
 *    compliant file slot: echo, remove, whole-container drop, global
 *    navigation guard while open;
 * 3. the inventory page exposes the standing entrance and mounts the wizard;
 * 4. both locale tracks carry the copy (screen text never lives in code).
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it, vi } from 'vitest'

const multipartCalls: Array<{ url: string; file: File; extra: Record<string, string> | undefined; timeout?: number }> = []
import { localeStampedHeadersMock } from '../fixtures/requestMock'
vi.mock('@/api/request', () => ({
  ...localeStampedHeadersMock,
  request: vi.fn(() => Promise.resolve(null)),
  postMultipart: vi.fn((url: string, file: File, extra?: Record<string, string>, _onProgress?: unknown, timeout?: number) => {
    multipartCalls.push({ url, file, extra, timeout })
    return Promise.resolve({ id: 1 })
  }),
}))

import { importApiSpecMaterial } from '@/api/apiSpec'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'

function src(rel: string): string {
  return readFileSync(fileURLToPath(new URL(`../../src/${rel}`, import.meta.url)), 'utf8')
}

describe('material import api mirror', () => {
  it('posts the multipart to the import-material door with project and name', async () => {
    const file = new File(['{"log":{"entries":[]}}'], 'capture.har', { type: 'application/json' })
    await importApiSpecMaterial(7, 'prod-har', file)
    expect(multipartCalls).toHaveLength(1)
    const call = multipartCalls[0]
    expect(call.url).toBe('/api-specs/import-material')
    expect(call.file).toBe(file)
    expect(call.extra).toEqual({ projectId: '7', name: 'prod-har' })
    expect(call.timeout).toBeGreaterThanOrEqual(120000)
  })
})

describe('wizard carries the material door', () => {
  const wizard = src('views/apitest/SpecImportWizard.vue')

  it('consumes the api mirror (export x consumer pairing, no orphan door)', () => {
    expect(wizard).toContain('importApiSpecMaterial')
  })

  it('exposes a material tab with an R71 file slot', () => {
    expect(wizard).toContain("name=\"material\"")
    expect(wizard).toContain('spec-import-material-drop')
    expect(wizard).toContain('spec-import-material-input')
    expect(wizard).toContain('spec-import-material-remove')
    // captured-traffic extensions only — the OpenAPI slot stays the contract door
    expect(wizard).toMatch(/accept="[^"]*\.har[^"]*\.sh[^"]*"/)
  })

  it('echoes file name with size and guards the browser from hijacking the drop (shared single source, R40)', () => {
    expect(wizard).toContain('formatFileSize')
    expect(wizard).toContain('useFileDropGuard')
  })

  it('the shared guard door exists as the single hijack-protection source', () => {
    expect(src('composables/useFileDropGuard.ts')).toContain("addEventListener('dragover'")
    // The upload dialog keeps its private copy until the batch currently
    // editing it lands; consolidating another chain's hot surface mid-flight
    // is forbidden (hotspot hand-over rule). Follow-up ticket registered.
  })
})

describe('inventory page carries the standing entrance', () => {
  const view = src('views/apitest/ApiInventoryView.vue')

  it('mounts the wizard and shows a material button beside the contract doors', () => {
    expect(view).toContain('SpecImportWizard')
    expect(view).toContain('api-inventory-material-btn')
    // two channels, two labels: the material door never reuses the upload copy
    expect(view).toContain("t('apiInventory.materialImport')")
    expect(view).toContain("t('apiInventory.upload')")
  })
})

describe('locale tracks carry the material copy', () => {
  const si = (l: typeof zhLocale) => (l as Record<string, any>).apitest.specImport
  it('zh and en define tab/hint/button keys with real wording', () => {
    for (const loc of [zhLocale, enLocale]) {
      expect(si(loc).tabMaterial).toBeTruthy()
      expect(si(loc).materialTabHint).toBeTruthy()
      expect(si(loc).materialEmpty).toBeTruthy()
      expect((loc as Record<string, any>).apiInventory.materialImport).toBeTruthy()
    }
    expect(si(zhLocale).tabMaterial).not.toBe(si(zhLocale).tabFile)
  })
})
