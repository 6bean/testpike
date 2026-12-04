/**
 * Worst-scale contract for the API-test workbench (display-scale iron rule).
 *
 * The workbench must stay usable at the documented worst shape: 200
 * interface sets in the rail and 500 requests/endpoints in the list. The
 * live implementation renders both lists through ONE virtualiser
 * (useWindowedList): the DOM never holds the full source, and the scrollbar
 * stays honest through top/bottom spacer rows. Endpoints in the "all"
 * lens additionally grow page by page from the server door.
 *
 * Posture = the ?raw source mirror used by apiTestDeepLinkT415.test.ts: a
 * regression that swaps a windowed segment back to a plain v-for over the
 * full source fails here first. The window arithmetic itself is exercised
 * against a fake scroller with the real pitch so the <=2x viewport bound is
 * pinned by numbers, not by prose.
 */
import { describe, expect, it } from 'vitest'
import { ref } from 'vue'

import viewRaw from '@/views/apitest/ApiTestView.vue?raw'
import { useWindowedList } from '@/composables/useWindowedList'

function fakeScroller(contentHeight: number, clientHeight: number, scrollTop = 0) {
  let height = clientHeight
  let top = scrollTop
  return {
    get clientHeight() {
      return height
    },
    get scrollTop() {
      return top
    },
    set scrollTop(v: number) {
      top = v
    },
    get scrollHeight() {
      return contentHeight
    },
    setHeight(v: number) {
      height = v
    },
  }
}

describe('collection rail renders through one windowed row source', () => {
  it('binds useWindowedList to the flattened rail row source', () => {
    expect(viewRaw).toContain('const railRows = computed(')
    expect(viewRaw).toContain('const railWindow = useWindowedList(railRows, {')
    expect(viewRaw).toContain('const railVisible = railWindow.visible')
    expect(viewRaw).toContain('scroller: () => collectionListEl.value')
  })

  it('paints pads and windowed card rows instead of a full v-for', () => {
    expect(viewRaw).toContain('v-if="railPadTop > 0"')
    expect(viewRaw).toContain('v-if="railPadBottom > 0"')
    expect(viewRaw).toContain('v-for="row in railVisible"')
    expect(viewRaw).not.toContain('v-for="row in railRows"')
    expect(viewRaw).toMatch(/apitest-collection-card-[\s\S]{0,400}data-windowed-row/)
  })

  it('re-anchors the window when the row source changes', () => {
    expect(viewRaw).toMatch(/watch\(railRows, \(\) => \{\s*railWindow\.resetWindow\(\)/)
    expect(viewRaw).toContain('@scroll.passive="onCollectionListScroll"')
  })
})

describe('request / endpoint list renders through the request window', () => {
  it('binds the window to the merged interface row source', () => {
    expect(viewRaw).toContain('const reqWindow = useWindowedList(visibleInterfaceRows, {')
    expect(viewRaw).toContain('const reqVisible = reqWindow.visible')
    expect(viewRaw).toContain('scroller: () => requestListEl.value')
  })

  it('paints pads and windowed request rows', () => {
    expect(viewRaw).toContain('v-if="reqPadTop > 0"')
    expect(viewRaw).toContain('v-if="reqPadBottom > 0"')
    expect(viewRaw).toContain('v-for="row in reqVisible"')
    expect(viewRaw).not.toContain('v-for="row in visibleInterfaceRows"')
    expect(viewRaw).toMatch(/data-test="apitest-request-rows"[\s\S]{0,600}data-windowed-row/)
  })

  it('re-anchors the window when filters or the lens change it', () => {
    expect(viewRaw).toMatch(/watch\(visibleInterfaceRows, \(\) => \{\s*reqWindow\.resetWindow\(\)/)
    expect(viewRaw).toContain('@scroll.passive="onRequestListScroll"')
  })

  it('grows the endpoint spine page by page from the server door', () => {
    expect(viewRaw).toContain('const INTERFACE_ENDPOINT_PAGE_SIZE = 100')
    expect(viewRaw).toMatch(/interfaceSource\.value === 'all' && endpointRows\.value\.length < endpointTotal\.value/)
    expect(viewRaw).toContain('pageInventoryEndpoints(')
    expect(viewRaw).toContain('data-test="apitest-interface-load-more"')
  })
})

describe('window arithmetic holds the <=2x viewport bound at the 500-row shape', () => {
  it('keeps a 500-row request list inside the window while pads carry the rest', () => {
    const source = ref(Array.from({ length: 500 }, (_, i) => ({ rowKey: `r${i}` })))
    const el = fakeScroller(500 * 36, 640)
    const win = useWindowedList(source, { scroller: () => el, rowPitch: 36, buffer: 4 })
    win.sync()

    const viewportRows = Math.ceil(640 / 36)
    expect(win.visible.value.length).toBeGreaterThan(0)
    expect(win.visible.value.length).toBeLessThanOrEqual(viewportRows * 2)
    expect(win.visible.value[0].rowKey).toBe('r0')
    expect(win.padTop.value).toBe(0)
    expect(win.padBottom.value).toBeGreaterThan(0)
    // spacer + window must still describe the whole source height
    expect(win.padTop.value + win.visible.value.length * 36 + win.padBottom.value).toBe(500 * 36)
  })

  it('reveals the last row when scrolled to the end', () => {
    const source = ref(Array.from({ length: 500 }, (_, i) => ({ rowKey: `r${i}` })))
    const el = fakeScroller(500 * 36, 640, 0)
    const win = useWindowedList(source, { scroller: () => el, rowPitch: 36, buffer: 4 })
    win.sync()
    el.scrollTop = 500 * 36
    win.sync()
    expect(win.visible.value[win.visible.value.length - 1].rowKey).toBe('r499')
  })

  it('keeps a 200-set rail inside the window bound', () => {
    const source = ref(Array.from({ length: 200 }, (_, i) => ({ id: i })))
    const el = fakeScroller(200 * 40, 480)
    const win = useWindowedList(source, { scroller: () => el, rowPitch: 40, buffer: 4 })
    win.sync()
    const viewportRows = Math.ceil(480 / 40)
    expect(win.visible.value.length).toBeLessThanOrEqual(viewportRows * 2)
    expect(win.padBottom.value).toBeGreaterThan(0)
  })
})
