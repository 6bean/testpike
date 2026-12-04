/**
 * API test page hotkeys (run draft / save / save-and-run).
 *
 * Two contracts:
 * - the pure matcher decides when a key belongs to the page: never while a
 *   field is focused, never while a dialog/message-box overlay is open, never
 *   while an IME composition is in flight, and bare letters never fire when a
 *   command modifier is held;
 * - the page wires the three actions to the three keys and shows the hint in
 *   both languages, so the keys are discoverable without opening help.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  pickActionHotkey,
  type ActionHotkey,
  type HotkeyEnv,
} from '../../src/utils/actionHotkeys'

const SRC = join(__dirname, '..', '..', 'src')
const viewSrc = readFileSync(join(SRC, 'views', 'apitest', 'ApiTestView.vue'), 'utf8')
const zhSrc = readFileSync(join(SRC, 'utils', 'locales', 'zh-CN.ts'), 'utf8')
const enSrc = readFileSync(join(SRC, 'utils', 'locales', 'en-US.ts'), 'utf8')

function key(overrides: Partial<KeyboardEvent>): KeyboardEvent {
  return {
    key: '',
    ctrlKey: false,
    metaKey: false,
    altKey: false,
    shiftKey: false,
    isComposing: false,
    defaultPrevented: false,
    ...overrides,
  } as KeyboardEvent
}

const idle: HotkeyEnv = { typing: false, overlayOpen: false }

function bindings(fired: string[]): ActionHotkey[] {
  return [
    { key: 'r', run: () => fired.push('draft') },
    { key: 's', run: () => fired.push('save') },
    { key: 'Enter', ctrlOrMeta: true, run: () => fired.push('saveAndRun') },
  ]
}

describe('pickActionHotkey', () => {
  it('maps bare R and S, and command+Enter, to their actions', () => {
    expect(pickActionHotkey(bindings([]), key({ key: 'r' }), idle)?.key).toBe('r')
    expect(pickActionHotkey(bindings([]), key({ key: 'S' }), idle)?.key).toBe('s')
    expect(pickActionHotkey(bindings([]), key({ key: 'Enter', ctrlKey: true }), idle)?.key)
      .toBe('Enter')
    expect(pickActionHotkey(bindings([]), key({ key: 'Enter', metaKey: true }), idle)?.key)
      .toBe('Enter')
  })

  it('never fires bare letters while a command modifier is held', () => {
    expect(pickActionHotkey(bindings([]), key({ key: 'r', ctrlKey: true }), idle)).toBeNull()
    expect(pickActionHotkey(bindings([]), key({ key: 's', metaKey: true }), idle)).toBeNull()
    expect(pickActionHotkey(bindings([]), key({ key: 'r', altKey: true }), idle)).toBeNull()
  })

  it('requires the command modifier for command bindings', () => {
    expect(pickActionHotkey(bindings([]), key({ key: 'Enter' }), idle)).toBeNull()
  })

  it('stays quiet while a field is focused, a dialog is open, or an IME is composing', () => {
    expect(pickActionHotkey(bindings([]), key({ key: 'r' }), { typing: true, overlayOpen: false }))
      .toBeNull()
    expect(pickActionHotkey(bindings([]), key({ key: 'r' }), { typing: false, overlayOpen: true }))
      .toBeNull()
    expect(pickActionHotkey(bindings([]), key({ key: 'r', isComposing: true }), idle)).toBeNull()
    expect(pickActionHotkey(bindings([]), key({ key: 'r', defaultPrevented: true }), idle))
      .toBeNull()
  })

  it('skips a binding whose own gate is closed', () => {
    const fired: string[] = []
    const list: ActionHotkey[] = [
      { key: 'r', run: () => fired.push('draft'), enabled: () => false },
    ]
    expect(pickActionHotkey(list, key({ key: 'r' }), idle)).toBeNull()
    const live: ActionHotkey[] = [
      { key: 'r', run: () => fired.push('draft'), enabled: () => true },
    ]
    expect(pickActionHotkey(live, key({ key: 'r' }), idle)?.key).toBe('r')
  })
})

describe('ApiTestView wiring', () => {
  it('binds the three actions and renders the hint', () => {
    expect(viewSrc).toContain('useActionHotkeys')
    expect(viewSrc).toContain("key: 'r'")
    expect(viewSrc).toContain("key: 's'")
    expect(viewSrc).toContain("key: 'Enter'")
    expect(viewSrc).toMatch(/runDraft\(\)/)
    expect(viewSrc).toMatch(/saveRequest\(\)/)
    expect(viewSrc).toMatch(/saveAndRun\(\)/)
    expect(viewSrc).toContain('apitest.run.hotkeyHint')
  })

  it('carries the hint in both languages with all three keys named', () => {
    for (const src of [zhSrc, enSrc]) {
      expect(src).toContain('hotkeyHint:')
    }
    const zhLine = zhSrc.split('\n').find((l) => l.includes('hotkeyHint:')) ?? ''
    const enLine = enSrc.split('\n').find((l) => l.includes('hotkeyHint:')) ?? ''
    expect(zhLine).toContain('R')
    expect(zhLine).toContain('S')
    expect(zhLine).toMatch(/Enter/)
    expect(enLine).toContain('R')
    expect(enLine).toContain('S')
    expect(enLine).toMatch(/Enter/)
  })
})
