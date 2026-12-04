/**
 * Chat composer document attach contract .
 * The upload door, the docAttachments wire channel, the oversized detour
 * deep link and the two-locale sentences must never be silently dropped by
 * a later refactor. Same ?raw source-pinning posture as
 * chatImageAttachContract: live behaviour is covered by the E2E spectrum of
 * the closing segment; this guard keeps the shape.
 */
import { describe, expect, it } from 'vitest'
import panelRaw from '@/components/ChatPanel.vue?raw'
import apiRaw from '@/api/aiChat.ts?raw'
import docApiRaw from '@/api/document.ts?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

describe('composer document attach door', () => {
  it('the hidden input accept consumes the shared DOC_ACCEPT single source', () => {
    expect(panelRaw).toMatch(/:accept="imageAcceptList"/)
    expect(panelRaw).toMatch(/import \{ DOC_ACCEPT \} from '@\/api\/document'/)
    expect(docApiRaw).toMatch(/export const DOC_ACCEPT = '\.md,\.markdown,\.pdf,\.docx,\.xlsx,\.pptx,\.txt,\.csv,\.png,\.jpg,\.jpeg,\.webp,\.gif,\.bmp'/)
  })

  it('picked files route by kind: images keep the image door, the rest take the document door', () => {
    expect(panelRaw).toMatch(/function attachComposerFiles\(files: File\[\]\)/)
    expect(panelRaw).toMatch(/attachImageFiles\(images\)/)
    expect(panelRaw).toMatch(/uploadChatDoc\(projectId, file\)/)
  })

  it('the document strip echoes name+state and an oversized pick carries the detour deep link', () => {
    expect(panelRaw).toMatch(/data-test="chat-doc-strip"/)
    expect(panelRaw).toMatch(/chat-doc-item-\$\{doc\.status\}/)
    expect(panelRaw).toMatch(/data-test="chat-doc-detour-link"/)
    expect(panelRaw).toMatch(/router\.push\('\/extraction'\)/)
  })

  it('send carries ready documents on docAttachments and consumes the strip', () => {
    expect(panelRaw).toMatch(/docAttachments: docPayload\.length > 0 \? docPayload : undefined/)
    expect(panelRaw).toMatch(/pendingDocs\.value = \[\]/)
  })

  it('an in-flight upload blocks the send with the family-named hint', () => {
    expect(panelRaw).toMatch(/pendingImages\.value\.some\(\(p\) => p\.status === 'uploading'\)[\s\S]{0,80}layout\.chatDock\.image\.uploadingTip/)
    expect(panelRaw).toMatch(/pendingDocs\.value\.some\(\(p\) => p\.status === 'uploading'\)[\s\S]{0,80}layout\.chatDock\.doc\.uploadingTip/)
  })

  it('a ready document strip carries the persistent default-behaviour hint', () => {
    expect(panelRaw).toMatch(/data-test="chat-doc-default-hint"/)
    expect(panelRaw).toMatch(/layout\.chatDock\.docStripDefaultHint/)
    expect(zhRaw).toMatch(/docStripDefaultHint: '[^']*默认/)
    expect(enRaw).toMatch(/docStripDefaultHint: '[^']*[Bb]y default/)
  })
})

describe('document wire mirror', () => {
  it('the request shape gained the optional docAttachments channel', () => {
    expect(apiRaw).toMatch(/docAttachments\?: ChatDocPayload\[\]/)
    expect(apiRaw).toMatch(/interface ChatDocPayload \{/)
    expect(apiRaw).toMatch(/interface ChatDocView \{/)
  })

  it('upload rides the shared multipart helper against the admin doc door', () => {
    expect(apiRaw).toMatch(/postMultipart<ChatDocView>\('\/ai\/chat\/docs', file, \{ projectId: String\(projectId\) \}\)/)
  })
})

describe('two-locale parity', () => {
  const keys = ['queueHint', 'uploadingSuffix', 'uploadFailed', 'droppedTip', 'detourHintLead', 'detourHintTail', 'detourAction']
  it.each(keys)('layout.chatDock.doc.%s exists in zh and en', (k) => {
    const zhBlock = zhRaw.match(/doc: \{([\s\S]{0,700}?)\},\n/) as RegExpMatchArray
    const enBlock = enRaw.match(/doc: \{([\s\S]{0,900}?)\},\n/) as RegExpMatchArray
    expect(zhBlock, 'zh doc block missing').not.toBeNull()
    expect(enBlock, 'en doc block missing').not.toBeNull()
    expect(zhBlock[1]).toContain(`${k}:`)
    expect(enBlock[1]).toContain(`${k}:`)
  })
})
