/**
 * Wiring contract for the picture-text confirmation queue face:
 * the documents list exposes a standing row-level door into one shared
 * queue dialog, the three admin bridge doors are mirrored verbatim, the
 * dialog geometry stays constant at worst-case scale, and the two locale
 * files carry symmetric keys. Source-level checks mirror the tail wiring
 * contract family (no second gate, single-source discipline).
 */
import { describe, expect, it } from 'vitest'
import { readSource as read } from './contractSources'

const viewSrc = read('../../src/views/ai/DocumentListView.vue')
const dialogSrc = read('../../src/components/ImageLinkQueueDialog.vue')
const apiSrc = read('../../src/api/document.ts')
const adminSrc = read(
  '../../../admin/src/main/java/com/sixbean/testpike/admin/ai/api/controller/DocumentController.java')
const zhLocales = read('../../src/utils/locales/zh-CN.ts')
const enLocales = read('../../src/utils/locales/en-US.ts')

function imgQueueBlock(src: string): string {
  const start = src.indexOf('imgQueue: {')
  expect(start).toBeGreaterThan(-1)
  const end = src.indexOf('\n    }', start)
  return src.slice(start, end)
}

describe('图文确认队列面的接线契约', () => {
  it('api 三面与 admin 桥路径逐字对齐', () => {
    expect(apiSrc).toContain('/image-links/queue')
    expect(apiSrc).toContain('/image-links/${linkId}/confirm')
    expect(apiSrc).toContain('/image-links/${linkId}/reject')
    expect(adminSrc).toContain('@GetMapping("/{id}/image-links/queue")')
    expect(adminSrc).toContain('@PostMapping("/{id}/image-links/{linkId}/confirm")')
    expect(adminSrc).toContain('@PostMapping("/{id}/image-links/{linkId}/reject")')
  })

  it('original-picture door: the picture name opens the stored bytes, three layers aligned', () => {
    // The reviewer judges a picture pair from the picture itself: the name in
    // the picture column must open the stored bytes instead of dead text.
    expect(apiSrc).toContain('/image-links/${linkId}/view-url')
    expect(adminSrc).toContain('@GetMapping("/{id}/image-links/{linkId}/view-url")')
    expect(dialogSrc).toContain('fetchImageLinkViewUrl')
    expect(dialogSrc).toContain('data-test="img-queue-picture-link"')
    expect(dialogSrc).toContain('openOriginal(row)')
    expect(dialogSrc).toContain('<el-image-viewer')
    expect(dialogSrc).toContain('viewOriginalFail')
    // A second bare request channel for the picture bytes is not allowed.
    expect(dialogSrc).not.toContain('axios')
  })

  it('comparison window: picture + source chapter + summary in one window, verdict and fill-in included', () => {
    const compareSrc = read('../../src/components/ImageLinkCompareDialog.vue')
    // Entry sits on the matched-chapter cell of the queue row.
    expect(dialogSrc).toContain('data-test="img-queue-chapter-link"')
    expect(dialogSrc).toContain('openCompare(row)')
    expect(dialogSrc).toContain('<ImageLinkCompareDialog')
    // All three faces are panes of the SAME window (no dialog hopping).
    for (const pane of ['img-compare-pane-image', 'img-compare-pane-doc', 'img-compare-pane-summary']) {
      expect(compareSrc).toContain(`data-test="${pane}"`)
    }
    // Reads ride the existing single doors: signed picture url + chunk text.
    expect(compareSrc).toContain('fetchImageLinkViewUrl')
    expect(compareSrc).toContain('getDocumentChunk')
    expect(compareSrc).not.toContain('axios')
    // One-click verdict and one-click fill-in live inside the comparison.
    expect(compareSrc).toContain('img-compare-accept-btn')
    expect(compareSrc).toContain('img-compare-reject-btn')
    expect(compareSrc).toContain('img-compare-fill-btn')
  })

  it('OCR 文本页签：留档状态与全文走单独读门，未留档给开关名指路', () => {
    const compareSrc = read('../../src/components/ImageLinkCompareDialog.vue')
    // Full text rides its own read door: the queue row carries only the
    // archive state and a character count, never the whole text.
    expect(apiSrc).toContain('ocrStatus')
    expect(apiSrc).toContain('ocrTextChars')
    expect(apiSrc).toContain('/image-links/${linkId}/ocr-text')
    expect(apiSrc).toContain('fetchImageLinkOcrText')
    expect(adminSrc).toContain('@GetMapping("/{id}/image-links/{linkId}/ocr-text")')
    expect(compareSrc).toContain('fetchImageLinkOcrText')
    // One tab inside the same comparison window; archived text is copyable,
    // the two honest miss shapes each name where to fix it.
    expect(compareSrc).toContain('data-test="img-compare-tab-ocr"')
    expect(compareSrc).toContain('data-test="img-compare-ocr-text"')
    expect(compareSrc).toContain('data-test="img-compare-ocr-copy"')
    expect(compareSrc).toContain('data-test="img-compare-ocr-missing"')
    expect(compareSrc).toContain('data-test="img-compare-ocr-error"')
    expect(compareSrc).toContain('document.imageLink.ocr_not_archived')
  })

  it('reviewer supplement door: text rides the attach into generation', () => {
    const compareSrc = read('../../src/components/ImageLinkCompareDialog.vue')
    expect(apiSrc).toContain('/image-links/${linkId}/supplement')
    expect(apiSrc).toContain('saveImageLinkSupplement')
    expect(adminSrc).toContain('@PutMapping("/{id}/image-links/{linkId}/supplement")')
    expect(compareSrc).toContain('data-test="img-compare-supplement"')
    expect(compareSrc).toContain('data-test="img-compare-supplement-input"')
    expect(compareSrc).toContain('saveImageLinkSupplement')
    expect(compareSrc).toContain('compareSupplementEmpty')
    // The queue shows which rows already carry a human supplement.
    expect(dialogSrc).toContain('data-test="img-queue-supplement-mark"')
  })

  it('gap list: words the picture carries but the summary never wrote, one click into the supplement', () => {
    const compareSrc = read('../../src/components/ImageLinkCompareDialog.vue')
    // The archived-text door answers the gap list too, so the api type carries it.
    expect(apiSrc).toContain('missingKeywords')
    expect(apiSrc).toContain('missingReason')
    expect(compareSrc).toContain('data-test="img-compare-gap"')
    expect(compareSrc).toContain('data-test="img-compare-gap-word"')
    expect(compareSrc).toContain('data-test="img-compare-gap-reason"')
    expect(compareSrc).toContain('adoptKeyword')
    // One click appends on its own line and puts the caret in the supplement box.
    expect(compareSrc).toContain('supplementInputRef.value?.focus()')
    expect(compareSrc).toContain(".split('\\n')")
    // An empty list names its cause instead of leaving a blank section.
    expect(compareSrc).toContain("view.missingReason === 'no-ocr-text'")
    expect(compareSrc).toContain("view.missingReason === 'no-summary'")
    // The door is read when the window opens: the list sits under the summary,
    // so the reviewer never has to hop to the text tab first.
    expect(compareSrc).toMatch(/void loadOcr\(\)/)
    for (const key of ['compareGapTitle', 'compareGapSource', 'compareGapAdopt',
      'compareGapNoOcr', 'compareGapNoSummary']) {
      expect(zhLocales).toContain(key)
      expect(enLocales).toContain(key)
    }
  })

  it('文档列表挂队列门且深链参数在位', () => {
    expect(viewSrc).toContain('<ImageLinkQueueDialog')
    expect(viewSrc).toContain("key: 'imgQueue'")
    expect(viewSrc).toContain("imgQueue: String(doc.id)")
    expect(viewSrc).toContain('restoreImgQueueFromQuery()')
  })

  it('队列对话框只走 api 三面，禁第二套裸请求通道', () => {
    expect(dialogSrc).toContain('fetchImageLinkQueue')
    expect(dialogSrc).toContain('confirmImageLink')
    expect(dialogSrc).toContain('rejectImageLink')
    expect(dialogSrc).not.toContain('axios')
    expect(dialogSrc).not.toContain("method: 'get'")
  })

  it('规模安全：几何恒定 + 服务端分页 + 页大小档位', () => {
    // Geometry is pinned by the shared dialog scale token (grade lg =
    // 1080px in theme) instead of an inline page-level width; constant-size intent unchanged.
    expect(dialogSrc).toContain('class="tp-dialog--lg"')
    expect(dialogSrc).not.toContain('width="960px"')
    expect(dialogSrc).toContain('max-height="430"')
    expect(dialogSrc).toContain('img-queue-pagination')
    // Pagination markup lives only in the shared bar (single source); the
    // dialog must consume it instead of copying el-pagination inline.
    const barSrc = read('../../src/components/AppPaginationBar.vue')
    expect(dialogSrc).toContain('AppPaginationBar')
    expect(dialogSrc).not.toContain('<el-pagination')
    expect(barSrc).toContain('[10, 20, 50]')
  })

  it('一键应答门受写权限门控且防双击', () => {
    expect(dialogSrc).toContain(':disabled="!canWrite || busy[row.linkId]"')
    expect(dialogSrc).toContain(':loading="busy[row.linkId] === ')
    expect(dialogSrc).toContain('if (!props.docId || busy[row.linkId]) return')
  })

  it('双语 imgQueue 键集对称且无内部治理语', () => {
    const zh = imgQueueBlock(zhLocales)
    const en = imgQueueBlock(enLocales)
    const keysOf = (block: string): string[] =>
      [...block.matchAll(/^\s+(\w+):/gm)].map((m) => m[1]).sort()
    expect(keysOf(zh)).toEqual(keysOf(en))
    // Screen values carry operating information only — no governance vocabulary.
    for (const banned of ['人话', '拒件', '裁决', '单源', '棘轮', '收口', '出账']) {
      expect(zh).not.toContain(banned)
    }
    for (const banned of ['plain-language', 'single source', 'adjudicat', 'ratchet']) {
      expect(en.toLowerCase()).not.toContain(banned)
    }
  })

  it('空态指路点名来源与入口，禁空白裸报', () => {
    expect(zhLocales).toContain('解析完成后候选会出现在这里')
    expect(dialogSrc).toContain('emptyHint')
    expect(dialogSrc).toContain('summaryMissing')
  })
})
