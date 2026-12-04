/**
 * Doc-set management drawer contract (user report: sets were create-only).
 *
 * The server already owns the full six-verb lifecycle for a document set;
 * this drawer is the page-side facade that consumes the three doors the
 * list view never wired (read / rename / delete). Pinned clauses:
 *  1. opening the drawer pages the set directory from the server
 *     (name / note / document count / updated time), never a truncated
 *     filter dropdown masquerading as a management surface;
 *  2. every row offers rename-and-note, view-docs and delete;
 *  3. rename reads the fresh row through getDocSet before editing, and the
 *     save door stays shut while nothing changed (empty-save idempotence);
 *  4. the delete confirmation names the member count and states the two
 *     guarantees: documents are NOT deleted, they return to the ungrouped pool;
 *  5. view-docs asks the page to apply the existing set filter (one door,
 *     no second fetch source) and the drawer closes;
 *  6. the list page mounts the drawer behind a named entry and both locales
 *     carry the same key set.
 */
import 'element-plus/dist/index.css'
import { mount, flushPromises } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const api = vi.hoisted(() => ({
  listDocSets: vi.fn(),
  getDocSet: vi.fn(),
  renameDocSet: vi.fn(),
  deleteDocSet: vi.fn(),
  createDocSet: vi.fn(),
}))
vi.mock('@/api/docSets', () => api)

import DocSetManagerDrawer from '@/components/DocSetManagerDrawer.vue'
import drawerRaw from '@/components/DocSetManagerDrawer.vue?raw'
import viewRaw from '@/views/ai/DocumentListView.vue?raw'

function setRow(over: Record<string, unknown> = {}) {
  return {
    id: 11, projectId: 7, name: '结算中心契约集', note: '来自 11 月需求包',
    documentCount: 5, extractedCount: 0, extractingCount: 0,
    createdAt: '2026-11-01T09:00:00', updatedAt: '2026-11-20T08:30:00',
    ...over,
  }
}

async function factory(props: Record<string, unknown> = {}) {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
  })
  const wrapper = mount(DocSetManagerDrawer, {
    props: { modelValue: true, projectId: 7, canWrite: true, ...props },
    global: { plugins: [ElementPlus, i18n] },
    attachTo: document.body,
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  api.listDocSets.mockReset().mockResolvedValue({ list: [setRow()], total: 45 })
  api.getDocSet.mockReset().mockResolvedValue(setRow())
  api.renameDocSet.mockReset().mockResolvedValue(setRow({ name: '改名后的集' }))
  api.deleteDocSet.mockReset().mockResolvedValue(undefined)
  api.createDocSet.mockReset().mockResolvedValue(setRow({ id: 12, name: 'Autotest Set' }))
  document.body.innerHTML = ''
})

describe('doc-set management drawer', () => {
  it('pages the set directory from the server when opened', async () => {
    const wrapper = await factory()
    expect(api.listDocSets).toHaveBeenCalledWith(7, 1, 20)
    expect(wrapper.find('[data-test="doc-set-manage-drawer"]').exists()).toBe(true)
    const row = wrapper.find('[data-test="doc-set-row"]')
    expect(row.exists()).toBe(true)
    expect(row.text()).toContain('结算中心契约集')
    expect(row.text()).toContain('来自 11 月需求包')
    expect(row.text()).toContain('2026-11-20')
  })

  it('does not fetch while closed or without a project context', async () => {
    await factory({ modelValue: false })
    await factory({ projectId: null })
    expect(api.listDocSets).not.toHaveBeenCalled()
  })

  it('books rename / view-docs / delete doors on every row', async () => {
    const wrapper = await factory()
    const row = wrapper.find('[data-test="doc-set-row"]')
    expect(row.find('[data-test="doc-set-rename-btn"]').exists()).toBe(true)
    expect(row.find('[data-test="doc-set-view-btn"]').exists()).toBe(true)
    expect(row.find('[data-test="doc-set-delete-btn"]').exists()).toBe(true)
  })

  it('view-docs emits the set id and closes the drawer', async () => {
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-view-btn"]').trigger('click')
    expect(wrapper.emitted('view-docs')?.[0]).toEqual([11])
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
  })

  it('rename reads the fresh row first and prefills the edit form', async () => {
    api.getDocSet.mockResolvedValue(setRow({ name: '服务端最新名', note: '最新备注' }))
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-rename-btn"]').trigger('click')
    await flushPromises()
    expect(api.getDocSet).toHaveBeenCalledWith(11)
    const nameInput = wrapper.find<HTMLInputElement>('[data-test="doc-set-edit-name"] input')
    expect(nameInput.element.value).toBe('服务端最新名')
  })

  it('keeps the save door shut while nothing changed, opens it on a real edit', async () => {
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-rename-btn"]').trigger('click')
    await flushPromises()
    const save = wrapper.find('[data-test="doc-set-edit-save"]')
    expect((save.element as HTMLButtonElement).disabled).toBe(true)
    await wrapper.find<HTMLInputElement>('[data-test="doc-set-edit-name"] input').setValue('新名字')
    expect((wrapper.find('[data-test="doc-set-edit-save"]').element as HTMLButtonElement).disabled).toBe(false)
  })

  it('rename submit calls the PATCH door once and refreshes the directory', async () => {
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-rename-btn"]').trigger('click')
    await flushPromises()
    await wrapper.find<HTMLInputElement>('[data-test="doc-set-edit-name"] input').setValue('新名字')
    api.listDocSets.mockClear()
    await wrapper.find('[data-test="doc-set-edit-save"]').trigger('click')
    await flushPromises()
    expect(api.renameDocSet).toHaveBeenCalledTimes(1)
    expect(api.renameDocSet).toHaveBeenCalledWith(11, '新名字', '来自 11 月需求包')
    expect(api.listDocSets).toHaveBeenCalledWith(7, 1, 20)
  })

  it('delete confirmation names the member count and both guarantees, then calls the server', async () => {
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-delete-btn"]').trigger('click')
    await flushPromises()
    const box = document.querySelector('.el-message-box')
    expect(box, 'confirmation box must open').not.toBeNull()
    const text = box!.textContent || ''
    expect(text).toContain('结算中心契约集')
    expect(text).toContain('5')
    expect(text).toContain('不会被删除')
    expect(text).toContain('未分组池')
    const ok = document.querySelector('.el-message-box__btns .el-button--primary') as HTMLButtonElement
    expect(ok).not.toBeNull()
    ok.click()
    await flushPromises()
    expect(api.deleteDocSet).toHaveBeenCalledWith(11)
  })

  it('a refused delete never touches the server', async () => {
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-delete-btn"]').trigger('click')
    await flushPromises()
    const cancel = document.querySelector('.el-message-box__btns .el-button:not(.el-button--primary)') as HTMLButtonElement
    expect(cancel).not.toBeNull()
    cancel.click()
    await flushPromises()
    expect(api.deleteDocSet).not.toHaveBeenCalled()
  })

  it('paging the directory re-reads from the server, not from cached rows', async () => {
    const wrapper = await factory()
    api.listDocSets.mockClear()
    await wrapper.find('.btn-next').trigger('click')
    await flushPromises()
    expect(api.listDocSets).toHaveBeenCalledWith(7, 2, 20)
  })

  it('empty directory gives the create path instead of a blank shell', async () => {
    api.listDocSets.mockResolvedValue({ list: [], total: 0 })
    const wrapper = await factory()
    expect(wrapper.find('[data-test="doc-set-manage-drawer"]').text()).toContain('文档集')
    // The empty state must carry a real first-create button,
    // not just a sentence pointing at another dialog.
    expect(wrapper.find('[data-test="doc-set-empty-create"]').exists()).toBe(true)
  })

  it('create door: primary button opens the form and books createDocSet once', async () => {
    const wrapper = await factory()
    const btn = wrapper.find('[data-test="doc-set-create-btn"]')
    expect(btn.exists()).toBe(true)
    await btn.trigger('click')
    await flushPromises()
    // empty name keeps the submit door shut (no blank create reaches the server)
    const save = wrapper.find('[data-test="doc-set-create-save"]')
    expect(save.exists()).toBe(true)
    expect((save.element as HTMLButtonElement).disabled).toBe(true)
    await wrapper.find<HTMLInputElement>('[data-test="doc-set-create-name"] input').setValue('Autotest Set')
    expect((wrapper.find('[data-test="doc-set-create-save"]').element as HTMLButtonElement).disabled).toBe(false)
    api.listDocSets.mockClear()
    await wrapper.find('[data-test="doc-set-create-save"]').trigger('click')
    await flushPromises()
    expect(api.createDocSet).toHaveBeenCalledTimes(1)
    expect(api.createDocSet).toHaveBeenCalledWith(7, 'Autotest Set', null)
    // the directory re-reads from the server so the new row shows without a manual refresh
    expect(api.listDocSets).toHaveBeenCalledWith(7, 1, 20)
  })

  it('create door is hidden without write permission or project context', async () => {
    const ro = await factory({ canWrite: false })
    expect(ro.find('[data-test="doc-set-create-btn"]').exists()).toBe(false)
    const noCtx = await factory({ projectId: null })
    expect(noCtx.find('[data-test="doc-set-create-btn"]').exists()).toBe(false)
  })

  it('empty-directory guide button opens the same create form', async () => {
    api.listDocSets.mockResolvedValue({ list: [], total: 0 })
    const wrapper = await factory()
    await wrapper.find('[data-test="doc-set-empty-create"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="doc-set-create-name"] input').exists()).toBe(true)
  })

  // ── Extraction coverage + whole-set launch (user report: a closed upload
  // dialog left the batch with no one-click extraction door) ──
  it('coverage badge reads the server counts, never re-derives them', async () => {
    api.listDocSets.mockResolvedValue({
      list: [setRow({ id: 21, extractedCount: 0, extractingCount: 0 })],
      total: 1,
    })
    let wrapper = await factory()
    const badge = () => wrapper.find('[data-test="doc-set-row-coverage"]')
    expect(badge().text()).toBe(String(lookupLocale(zhCN, 'document.setBadgeUnextracted')))
    expect(badge().classes()).toContain('is-idle')

    api.listDocSets.mockResolvedValue({
      list: [setRow({ id: 22, extractedCount: 2, extractingCount: 0 })],
      total: 1,
    })
    wrapper = await factory()
    expect(badge().text()).toContain('2/5')
    expect(badge().classes()).toContain('is-idle')

    api.listDocSets.mockResolvedValue({
      list: [setRow({ id: 23, extractedCount: 5, extractingCount: 0 })],
      total: 1,
    })
    wrapper = await factory()
    expect(badge().text()).toContain('5')
    expect(badge().classes()).toContain('is-done')

    api.listDocSets.mockResolvedValue({
      list: [setRow({ id: 24, extractedCount: 1, extractingCount: 2 })],
      total: 1,
    })
    wrapper = await factory()
    expect(badge().text()).toContain('2')
    expect(badge().classes()).toContain('is-running')
  })

  it('whole-set launch emits the set id and closes the drawer', async () => {
    const wrapper = await factory()
    const btn = wrapper.find('[data-test="doc-set-extract-btn"]')
    expect(btn.exists()).toBe(true)
    expect((btn.element as HTMLButtonElement).disabled).toBe(false)
    await btn.trigger('click')
    expect(wrapper.emitted('extract-set')?.[0]).toEqual([11])
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
  })

  it('a running set refuses a second launch and names where to watch it', async () => {
    api.listDocSets.mockResolvedValue({
      list: [setRow({ extractedCount: 1, extractingCount: 2 })],
      total: 1,
    })
    const wrapper = await factory()
    const btn = wrapper.find('[data-test="doc-set-extract-btn"]')
    expect((btn.element as HTMLButtonElement).disabled).toBe(true)
    await btn.trigger('click')
    expect(wrapper.emitted('extract-set')).toBeUndefined()
    // the disabled hint must point at the progress surface, not just say "busy"
    expect(drawerRaw).toContain('setExtractTipRunning')
    expect(String(lookupLocale(zhCN, 'document.setExtractTipRunning'))).toContain('{n}')
    expect(String(lookupLocale(enUS, 'document.setExtractTipRunning'))).toContain('Documents list')
  })

  it('an empty set refuses the launch and points at the bundling door', async () => {
    api.listDocSets.mockResolvedValue({
      list: [setRow({ documentCount: 0, extractedCount: 0, extractingCount: 0 })],
      total: 1,
    })
    const wrapper = await factory()
    const btn = wrapper.find('[data-test="doc-set-extract-btn"]')
    expect((btn.element as HTMLButtonElement).disabled).toBe(true)
    await btn.trigger('click')
    expect(wrapper.emitted('extract-set')).toBeUndefined()
    expect(String(lookupLocale(zhCN, 'document.setExtractTipEmpty'))).toContain('{name}')
    expect(String(lookupLocale(enUS, 'document.setExtractTipEmpty'))).toContain('bundle')
  })

  it('the extract door is hidden without write permission', async () => {
    const wrapper = await factory({ canWrite: false })
    expect(wrapper.find('[data-test="doc-set-extract-btn"]').exists()).toBe(false)
  })
})

describe('list page facade wiring (source contract)', () => {
  it('DocumentListView mounts the drawer behind a named entry', () => {
    expect(viewRaw).toContain("import DocSetManagerDrawer from '@/components/DocSetManagerDrawer.vue'")
    expect(viewRaw).toContain('data-test="doc-set-manage-btn"')
    expect(viewRaw).toContain('<DocSetManagerDrawer')
    expect(viewRaw).toContain('@view-docs=')
  })

  it('view-docs applies the existing set filter and reloads — no second fetch source', () => {
    expect(viewRaw).toMatch(/function onDocSetViewDocs\(id: number\)/)
    expect(viewRaw).toMatch(/filters\.setId = id\b/)
    expect(viewRaw).toMatch(/function onDocSetViewDocs[\s\S]{0,200}load\(1\)/)
  })

  it('the drawer whole-set launch rides the extractDocSet single source', () => {
    // The page owns the preview dialog, the drawer only emits the id.
    expect(viewRaw).toMatch(/@extract-set="onDocSetExtract"/)
    expect(viewRaw).toMatch(/function onDocSetExtract\(setId: number\)/)
    expect(viewRaw).toMatch(/function onDocSetExtract[\s\S]{0,200}await extractDocSet\(setId\)/)
    expect(viewRaw).toMatch(/function onDocSetExtract[\s\S]{0,400}openExtract\(primary\)/)
  })

  it('the three formerly dead api doors now have page-side consumers', () => {
    // getDocSet/renameDocSet/deleteDocSet must be imported and called from
    // the drawer, otherwise the facade stays half-built again.
    expect(drawerRaw).toMatch(/import \{[^}]*getDocSet[^}]*renameDocSet[^}]*deleteDocSet[^}]*\} from '@\/api\/docSets'/)
    expect(drawerRaw).toMatch(/await getDocSet\(/)
    expect(drawerRaw).toMatch(/await renameDocSet\(/)
    expect(drawerRaw).toMatch(/await deleteDocSet\(/)
  })

  it('the drawer owns the create door on the same api single source', () => {
    // The management facade must expose the standing create entry
    // (createDocSet was only reachable from the assign dialog before).
    expect(drawerRaw).toMatch(/import \{[^}]*createDocSet[^}]*\} from '@\/api\/docSets'/)
    expect(drawerRaw).toMatch(/await createDocSet\(/)
  })
})

describe('locale symmetry for the management drawer', () => {
  const keys = [
    'document.setManage',
    'document.setManageEmpty',
    'document.setNameCol',
    'document.setNoteCol',
    'document.setCountCol',
    'document.setUpdatedCol',
    'document.setRenameBtn',
    'document.setViewDocsBtn',
    'document.setExtractBtn',
    'document.setExtractTip',
    'document.setExtractTipEmpty',
    'document.setExtractTipRunning',
    'document.setBadgeExtracting',
    'document.setBadgeExtracted',
    'document.setBadgeAllExtracted',
    'document.setBadgeUnextracted',
    'document.setDeleteBtn',
    'document.setEditTitle',
    'document.setEditNameLabel',
    'document.setEditNoteLabel',
    'document.setEditSave',
    'document.setEditCancel',
    'document.setRenamedToast',
    'document.setDeleteTitle',
    'document.setDeleteConfirm',
    'document.setDeletedToast',
    'document.setViewFilterToast',
    'document.setCreateBtn',
    'document.setCreateTitle',
    'document.setCreatedToast',
    'document.setCreateFail',
  ]
  for (const key of keys) {
    it(`${key} exists in both locales`, () => {
      expect(lookupLocale(zhCN, key), `zh-CN missing ${key}`).toBeTruthy()
      expect(lookupLocale(enUS, key), `en-US missing ${key}`).toBeTruthy()
    })
  }

  it('the delete sentence carries both guarantees in zh', () => {
    const tpl = String(lookupLocale(zhCN, 'document.setDeleteConfirm'))
    expect(tpl).toContain('{count}')
    expect(tpl).toContain('不会被删除')
    expect(tpl).toContain('未分组池')
  })
})
