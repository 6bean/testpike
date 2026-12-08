/**
 * Set-drawer scope synchronization contract (source-as-text).
 *
 * Pinned rules (document-set management drawer on the extraction page):
 *  - opening the drawer restarts paging at page 1 and reads the list;
 *  - the drawer must also follow the host page's project scope: a deep
 *    linked projectId can resolve after the drawer has already read the
 *    previous scope (header fallback first, URL parameter follows), and a
 *    project switch while the drawer is open must never keep showing the
 *    former project's directory. A watch on props.projectId resets paging
 *    and re-reads while the drawer is on screen.
 * Missing the scope watch = the "changed but nothing reacts on screen"
 * defect family, proven by the batch-upload producer journey (the freshly
 * created set stayed invisible in the drawer).
 */
import { describe, expect, it } from 'vitest'
import drawerRaw from '@/components/DocSetManagerDrawer.vue?raw'

describe('set drawer re-reads when the host project scope changes', () => {
  it('keeps the open-time restart (page 1 + load on modelValue)', () => {
    expect(drawerRaw).toMatch(/watch\(\s*\(\) => props\.modelValue,/)
    expect(drawerRaw).toMatch(/page\.value = 1/)
  })

  it('watches props.projectId and re-reads the list on scope change', () => {
    expect(drawerRaw).toMatch(/watch\(\s*\(\) => props\.projectId,/)
    // The scope watcher must only fire while the drawer is visible, restart
    // paging and issue a fresh read (guarding against page-1 no-op).
    const scopeWatch = drawerRaw.match(/watch\(\s*\(\) => props\.projectId,[\s\S]*?\n\)/)
    expect(scopeWatch, 'projectId watch block missing').toBeTruthy()
    expect(scopeWatch![0]).toContain('props.modelValue')
    expect(scopeWatch![0]).toMatch(/page\.value = 1/)
    expect(scopeWatch![0]).toMatch(/void load\(\)/)
  })
})
