import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import { useMockSpaceUrlPick } from '@/composables/useMockSpaceUrlPick'

/**
 * Contract for the embedded-space single source on the mock workbench tabs
 * (defect report 2026-12-08: on the "test" space tab the access URL of a
 * freshly created rule read /mocks/pr/… — the rows loaded from the
 * host-injected space while the routing handle was resolved from the local
 * pick, which a stale ?spaceId= query from the retired standalone pages had
 * silently re-pointed at another space).
 *
 * Pinned shapes:
 *  1. every mock tab view resolves the space pick through the ONE shared
 *     composable entry (applyUrlSpacePick) with the host context — the
 *     query-pick block must not come back as a per-view copy;
 *  2. while embedded, a URL-carried spaceId never steers the local pick,
 *     the pick follows the host id and the query is reconciled onto it;
 *  3. MockDocsView derives every display surface (access URL handle,
 *     published notes, wizard echo) from the one effective-space computed —
 *     a second computed fed by the raw pick is a regression of the bug.
 */

const ROOT = resolve(__dirname, '../..')

const TAB_VIEWS = [
  'src/views/mock/MockDocsView.vue',
  'src/views/mock/MockInspectorView.vue',
  'src/views/mock/MockRecordingView.vue',
  'src/views/mock/MockScenarioListView.vue',
]

function source(rel: string): string {
  return readFileSync(resolve(ROOT, rel), 'utf8')
}

describe('mock tab views consume the shared embedded-aware space pick', () => {
  it('no view keeps a copied query-pick block', () => {
    for (const rel of TAB_VIEWS) {
      expect(source(rel), rel).not.toMatch(/pickedSpace\.value = fromQuery/)
      expect(source(rel), rel).not.toMatch(/\bconst fromQuery = pickFromQuery/)
    }
  })

  it('every view wires the host context into the composable', () => {
    for (const rel of TAB_VIEWS) {
      const text = source(rel)
      expect(text, rel).toMatch(/applyUrlSpacePick\(spaces\.value\.map\(\(s\) => s\.id\)\)/)
      expect(text, rel).toMatch(/embedded: \(\) => embedded\.value,/)
      expect(text, rel).toMatch(/spaceId: \(\) => props\.spaceId \?\? null,/)
    }
  })
})

describe('docs display surfaces read the one effective space', () => {
  const docs = source('src/views/mock/MockDocsView.vue')

  it('no second derived space computed fed by the raw local pick', () => {
    expect(docs).not.toMatch(/const selectedSpace = computed\(\(\) => spaces\.value\.find\(\(s\) => s\.id === pickedSpace\.value\)/)
  })

  it('the access URL composes its routing handle from the effective space', () => {
    expect(docs).toMatch(/mockEndpointUrl\(servingUrl\.value, activeSpace\.value\?\.spaceKey, row\.pathPattern\)/)
  })

  it('the workbench host repairs a stale query spaceId onto the route param', () => {
    // A query-only navigation never remounts the tab views, so the host owns
    // the reconciliation (the e2e journey caught a residue surviving a
    // second goto when only the child synced on its own load).
    const wb = source('src/views/mock/MockSpaceWorkbenchView.vue')
    expect(wb).toMatch(/Number\(raw\) !== sid/)
    expect(wb).toMatch(/spaceId: String\(sid\)/)
  })
})

// Shared router fake state (project precedent: vi.hoisted — the hoisted
// vi.mock factory must not close over later declarations).
const routerHarness = vi.hoisted(() => ({
  query: {} as Record<string, string>,
  calls: [] as unknown[],
}))
vi.mock('vue-router', () => ({
  useRoute: () => ({ query: routerHarness.query }),
  useRouter: () => ({ replace: (to: unknown) => routerHarness.calls.push(to) }),
}))

describe('composable behavior (embedded authority, honest standalone pick)', () => {
  function setStaleQuery() {
    // Exactly the reported shape: ?spaceId=4849 riding /mock/spaces/6744.
    routerHarness.query = { projectId: '201037', spaceId: '4849' }
    routerHarness.calls.length = 0
  }

  it('embedded: the stale query cannot steer the pick, host id wins and the URL self-reconciles', () => {
    setStaleQuery()
    const picked = ref<number | null>(null)
    const { applyUrlSpacePick } = useMockSpaceUrlPick(picked, ref<number | null>(201037), {
      embedded: () => true,
      spaceId: () => 6744,
    })
    applyUrlSpacePick([6744, 4849])
    expect(picked.value).toBe(6744)
    expect(routerHarness.calls).toHaveLength(1)
    const to = routerHarness.calls[0] as { query: Record<string, string | number> }
    expect(String(to.query.spaceId)).toBe('6744')
  })

  it('standalone: the query pick still lands when the space exists (legacy contract kept)', () => {
    setStaleQuery()
    const picked = ref<number | null>(null)
    const { applyUrlSpacePick } = useMockSpaceUrlPick(picked, ref<number | null>(201037))
    applyUrlSpacePick([6744, 4849])
    expect(picked.value).toBe(4849)
  })

  it('standalone: a query id outside the loaded list falls back to the first space', () => {
    routerHarness.query = { projectId: '201037', spaceId: '9999' }
    routerHarness.calls.length = 0
    const picked = ref<number | null>(null)
    const { applyUrlSpacePick } = useMockSpaceUrlPick(picked, ref<number | null>(201037))
    applyUrlSpacePick([6744, 4849])
    expect(picked.value).toBe(6744)
  })
})
