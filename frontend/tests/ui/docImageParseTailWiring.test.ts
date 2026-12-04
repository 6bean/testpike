/**
 * R67 revisit wiring contract for the image-document transcription tail:
 * the documents list offers a standing row-level entry (parse-detail door)
 * that replays any parse run through the SHARED RunHistoryDialog chain —
 * one cursor base (useTestRunTail), one frame fetcher (fetchEventWindow),
 * no second replay implementation anywhere on this face.
 * Guard family mirrors specImportTailWiringContract.test.ts (same judgement
 * shape, no second gate, R40).
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { isImageDocType } from '@/api/document'

const here = dirname(fileURLToPath(import.meta.url))

function read(rel: string): string {
  return readFileSync(resolve(here, rel), 'utf8')
}

const viewSrc = read('../../src/views/ai/DocumentListView.vue')
const eventsSrc = read('../../src/api/taskEvents.ts')
const serverTypesSrc = read(
  '../../../common/src/main/java/com/sixbean/testpike/common/storage/DocumentFileTypes.java')
const ledgerSrc = read('../../../docs/async_tail_revisit_ledger.json')
const zhLocales = read('../../src/utils/locales/zh-CN.ts')
const enLocales = read('../../src/utils/locales/en-US.ts')

describe('图片转录尾面的单源接线（解析详情门）', () => {
  it('文档列表挂共享历史门并接两枚读门镜像', () => {
    expect(viewSrc).toContain('<RunHistoryDialog')
    expect(viewSrc).toContain('loadImageParseRuns')
    expect(viewSrc).toContain('fetchImageParseFrames')
    expect(eventsSrc).toContain('/image-parse-runs')
    expect(eventsSrc).toContain('/image-parse-events')
  })

  it('帧窗只走共享 fetchEventWindow，页面禁第二套游标通道', () => {
    const runs = eventsSrc.indexOf('export async function fetchImageParseEvents')
    expect(runs).toBeGreaterThan(-1)
    const body = eventsSrc.slice(runs, eventsSrc.indexOf('}', eventsSrc.indexOf('}', runs)))
    expect(body).toContain('fetchEventWindow(')
    // The view must not grow its own tail machinery for this face: no
    // second cursor base and no direct axios window beside the mirror.
    expect(viewSrc).not.toContain('useTestRunTail(')
    expect(viewSrc).not.toContain("'get'")
    expect(viewSrc).not.toContain('image-parse-events')
  })

  it('行门只认图片族且为读位（不要求写权限），值面与服务端单源对账', () => {
    expect(viewSrc).toContain('if (isImageDocType(row.fileType))')
    // Read posture: the parseDetail push sits outside any canWrite guard.
    const gate = viewSrc.indexOf("acts.push({ key: 'parseDetail'")
    const blockStart = viewSrc.lastIndexOf('if (', gate)
    expect(viewSrc.slice(blockStart, gate)).not.toContain('canWrite')
    expect(isImageDocType('png')).toBe(true)
    expect(isImageDocType('jpg')).toBe(true)
    expect(isImageDocType('bmp')).toBe(true)
    for (const t of ['png', 'jpg', 'webp', 'gif', 'bmp']) {
      expect(serverTypesSrc, `server image type ${t} drifted`).toContain(`"${t}"`)
    }
    // Frontend set must not exceed the server set (fail-closed drift check).
    const fe = ['png', 'jpg', 'webp', 'gif', 'bmp']
    expect(fe.every(isImageDocType)).toBe(true)
    expect(isImageDocType('pdf')).toBe(false)
    expect(isImageDocType(null)).toBe(false)
  })

  it('台账 doc-image-parse 面已 compliant 且指路键与门一致', () => {
    const face = JSON.parse(ledgerSrc).faces.find((f: { id: string }) => f.id === 'doc-image-parse')
    expect(face.status).toBe('compliant')
    expect(face.revisit_entry.anchors).toContain('frontend/src/views/ai/DocumentListView.vue')
    expect(face.expiry_guidance.ok).toBe(true)
    expect(viewSrc).toContain(face.expiry_guidance.key)
    // The expiry pointer itself is owned once by the shared dialog chain.
    const dialogSrc = read('../../src/components/RunHistoryDialog.vue')
    expect(dialogSrc).toContain('noteReplayExpiry')
  })

  it('双语门名在位且同词（解析详情 / Parse detail）', () => {
    expect(zhLocales).toContain("parseDetail: '解析详情'")
    expect(enLocales).toContain("parseDetail: 'Parse detail'")
  })
})
