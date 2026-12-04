/**
 * Layout + wiring contract for the golden annotation pack page.
 * Posture = disk truth (no component mount): the page source, the API
 * mirror and both locale files are read from disk. Assertions:
 * 1. R23/R30 — one page-name carrier (no in-card h2), project segment comes
 * from the header context only (useProjectPageContext, no second
 * project picker inside the page);
 * 2. R21 — the query-submit button stays inline at the end of the filter
 * group while the build action rides the .filter-bar-actions trailing
 * slot (merged-band posture); the trailing slot must not contain the
 * query button;
 * 3. worst-scale posture — fixed page size 50 with a pagination control,
 * digest column truncated with a copy affordance;
 * 4. the build dialog echoes the owning project (R23 ownership echo) and
 * the build door is disabled while no project is selected;
 * 5. API mirror exposes the exact admin-bridge wire shapes for
 * list / build (one source for pack rows, no superseded latest fetcher);
 * 6. i18n dual-track — every judge.pack.* key referenced by the page
 * exists symmetrically in zh and en.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

const SRC = join(__dirname, '..', '..', 'src')

function read(rel: string): string {
  return readFileSync(join(SRC, rel), 'utf8')
}

function trailingSlot(page: string): string {
  const marker = 'class="filter-bar-actions"'
  const at = page.indexOf(marker)
  expect(at, 'filter-bar-actions trailing slot must exist').toBeGreaterThan(-1)
  const openDiv = page.lastIndexOf('<div', at)
  const end = page.indexOf('</div>', at)
  expect(end, 'trailing slot must close').toBeGreaterThan(at)
  return page.slice(openDiv, end)
}

describe('golden pack page layout (R23 + R30 + R21 bands + worst scale + i18n)', () => {
  const page = read('views/judge/GoldenPackView.vue')
  const api = read('api/llmConfig.ts')

  it('page name has one carrier and the project slice comes from the header only', () => {
    expect(page).not.toMatch(/<h2/)
    expect(page).toContain('useProjectPageContext')
    expect(page).not.toMatch(/ProjectSelect|project-picker/)
  })

  it('query button stays inline at the end of the filter group; build rides the trailing slot', () => {
    const query = page.indexOf('golden-pack-query')
    const nameInput = page.indexOf('golden-pack-name-input')
    expect(nameInput, 'filter group must start with the name input').toBeGreaterThan(-1)
    expect(query, 'inline query button must follow the name input').toBeGreaterThan(nameInput)
    const slot = trailingSlot(page)
    expect(slot).toContain('golden-pack-build')
    expect(slot, 'trailing slot must not carry the query button (FB-2)').not.toContain('golden-pack-query')
    expect(page.indexOf('golden-pack-build'), 'build button lives after the inline query').toBeGreaterThan(query)
  })

  it('build door is disabled without a header project and the list keeps a fixed 50-row page', () => {
    expect(page).toMatch(/:disabled="!projectId"[\s\S]{0,80}golden-pack-build|golden-pack-build[\s\S]{0,120}:disabled="!projectId"/)
    expect(page).toContain('PAGE_SIZE = 50')
    expect(page).toMatch(/el-pagination|pagination/)
    expect(page).toContain('golden-pack-digest-copy')
  })

  it('page state travels in the URL (filter + page index)', () => {
    expect(page).toContain('router.replace({ query')
    expect(page).toMatch(/q\.pack|query\.pack/)
    expect(page).toMatch(/q\.page|query\.page/)
  })

  it('build dialog echoes the owning project beside the required fields', () => {
    expect(page).toContain('golden-pack-build-dialog')
    expect(page).toContain('golden-pack-owner-echo')
    expect(page).toContain('golden-pack-form-name')
    expect(page).toContain('golden-pack-form-submit')
  })

  it('api mirror exposes list / build with the admin-bridge wire shapes', () => {
    expect(api).toMatch(/url: '\/golden-packs', method: 'get'/)
    expect(api).toMatch(/url: '\/golden-packs\/build', method: 'post'/)
    // The paged listing already carries every pinned version (newest first per
    // family); the former single-row "latest" fetcher was dropped so the page
    // has one source for pack rows.
    expect(api).not.toContain("'/golden-packs/latest'")
  })

  it('every judge.pack key used on screen exists in both locales', () => {
    const zh = read('utils/locales/zh-CN.ts')
    const en = read('utils/locales/en-US.ts')
    const used = new Set(
      [...page.matchAll(/t\('judge\.pack\.([A-Za-z0-9_]+)'/g)].map((m) => m[1]),
    )
    expect(used.size, 'page must reference judge.pack keys').toBeGreaterThan(4)
    const packZh = zh.slice(zh.indexOf('judge:'))
    const packEn = en.slice(en.indexOf('judge:'))
    for (const key of used) {
      expect(packZh, `zh-CN must carry judge.pack.${key}`).toContain(`${key}:`)
      expect(packEn, `en-US must carry judge.pack.${key}`).toContain(`${key}:`)
    }
    expect(page).toContain('golden-pack')
  })
})
