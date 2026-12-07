/**
 * Worst-scale contract for the dashboard "my projects" table.
 *
 * Posture = disk truth (same helper shape as programDashboardScaleContract):
 * the template is read from disk, no memory lists. The overview endpoint
 * returns the full project segment (measured 3534 rows on the dev slot), and
 * an unbounded inline binding grows the table body past 145000px — the exact
 * defect that made the shared E2E boot anchor flicker. Assertions:
 * 1. the table binds the paged window, never the raw segment;
 * 2. single source — the window arithmetic comes from useClientPagination,
 *    the page must not re-implement the window arithmetic;
 * 3. the pager sits in the canonical .pagination-bar container behind a
 *    show-when-needed guard, so a small account sees zero disturbance;
 * 4. the composable ladder default (20) is what the card ships with.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { DEFAULT_PAGE_SIZES } from '../../src/composables/useClientPagination'

const SRC = join(__dirname, '..', '..', 'src')
const DASH = readFileSync(join(SRC, 'views/DashboardView.vue'), 'utf8')

/** Index of `needle` asserted to exist, so ordering checks never pass silently. */
function at(src: string, needle: string, where: string): number {
  const i = src.indexOf(needle)
  expect(i, `${where} must be present on disk`).toBeGreaterThan(-1)
  return i
}

describe('dashboard projects worst-scale posture (S group)', () => {
  it('binds the paged window instead of the full segment', () => {
    const table = at(DASH, 'data-test="my-project-table"', 'projects table anchor')
    expect(DASH.slice(table - 260, table), 'table must bind the paged window')
      .toContain(':data="pagedProjects"')
    expect(DASH, 'raw full-segment binding reproduces the 145k-px page').not.toContain(
      ':data="overview?.projects ?? []"',
    )
  })

  it('reuses the client-pagination single source', () => {
    at(DASH, "import { useClientPagination } from '@/composables/useClientPagination'", 'pagination import')
    at(DASH, '].sort((a, b) => b.id - a.id)', 'newest-first source')
    at(DASH, 'useClientPagination(() =>', 'pagination wiring')
    expect(DASH, 'no second window arithmetic in this page').not.toMatch(/projects\.value?\.slice\(/)
  })

  it('mounts the pager in the canonical container only when needed', () => {
    const bar = at(DASH, 'data-test="dashboard-projects-pagination"', 'projects pager anchor')
    expect(DASH.slice(bar - 160, bar), 'pager container + visibility guard').toContain('class="pagination-bar"')
    expect(DASH.slice(bar - 220, bar)).toContain('showProjectsPager')
    const pager = at(DASH, '<el-pagination', 'projects pager element')
    expect(bar, 'the pager must sit inside the .pagination-bar container').toBeLessThan(pager)
    expect(DEFAULT_PAGE_SIZES[0], 'card ships with the shared ladder default').toBe(20)
  })
})
