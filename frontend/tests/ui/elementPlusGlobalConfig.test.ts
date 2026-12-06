/**
 * Site-wide Element Plus global config contract (single source).
 *
 * Two defaults ride ONE provideGlobalConfig call in
 * src/utils/elementPlusGlobalConfig.ts, wired in main.ts before mount:
 *
 *  1) dialog.draggable = true — user report 2026-11-23: only 120 of 146
 *     dialog usages carried a per-page flag, so the rest could not be dragged.
 *     Element Plus reads `props.draggable ?? globalConfig.dialog.draggable ??
 *     false` in use-dialog; per-page `:draggable="false"` still wins.
 *  2) locale — user-visible defect 2026-12-05: confirmation dialogs rendered
 *     the library default English OK/Cancel inside the Chinese UI, because
 *     Element Plus services (message box / message / notification) mount
 *     outside the router tree and an in-tree <el-config-provider> never
 *     reaches them. Measured root cause: two separate app-level installers
 *     each replaced the whole config object, so the locale key was dropped by
 *     the dialog installer that ran second.
 *
 * Assertions below keep exactly one declaration site and pin both keys in it:
 *  1) the installer provides dialog.draggable to the app (behavioral);
 *  2) the same config carries a locale whose message-box labels are Chinese
 *     (anti-tautology: a config without locale silently falls back to English,
 *     which is the reported defect);
 *  3) a bare app without the installer reads zero (the gate can detect the
 *     missing source);
 *  4) main.ts calls it exactly once, BEFORE app.mount, and no second
 *     app-level global-config install site exists under src.
 *
 * The runtime truth (a real confirmation dialog shows the confirm/cancel
 * labels from the zh-cn locale data and drags)
 * is asserted by the E2E spectrum, not here.
 */
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { createApp, h } from 'vue'
import { configProviderContextKey } from 'element-plus'
import { describe, expect, it } from 'vitest'
import { installElementPlusGlobalConfig } from '../../src/utils/elementPlusGlobalConfig'

const SRC = new URL('../../src', import.meta.url).pathname

function walk(dir: string, out: string[] = []): string[] {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name)
    if (statSync(p).isDirectory()) {
      walk(p, out)
    } else if (/\.(ts|vue)$/.test(name)) {
      out.push(p)
    }
  }
  return out
}

describe('element plus global config (single source)', () => {
  it('installer provides the dialog.draggable default to the app', () => {
    const app = createApp({ render: () => h('div') })
    installElementPlusGlobalConfig(app)
    const ctx = (app as any)._context.provides[configProviderContextKey]
    expect(ctx).toBeTruthy()
    expect(ctx.value.dialog.draggable).toBe(true)
  })

  it('installer carries the Chinese Element Plus locale for dialog services', () => {
    const app = createApp({ render: () => h('div') })
    installElementPlusGlobalConfig(app)
    const ctx = (app as any)._context.provides[configProviderContextKey]
    const locale = ctx.value.locale
    expect(locale).toBeTruthy()
    // \u786e\u5b9a / \u53d6\u6d88 are the zh-cn confirm and cancel labels; kept as
    // escapes so the source-code face stays CJK-free (R79).
    expect(locale.el.messagebox.confirm).toBe('\u786e\u5b9a')
    expect(locale.el.messagebox.cancel).toBe('\u53d6\u6d88')
  })

  it('bare app without the installer carries no global config', () => {
    // Anti-idle direction: if the install site is ever deleted, the two tests
    // above turn red — this one proves they are not tautologies against a
    // pre-provided default.
    const app = createApp({ render: () => h('div') })
    const ctx = (app as any)._context.provides[configProviderContextKey]
    expect(ctx?.value?.dialog?.draggable).toBeUndefined()
    expect(ctx?.value?.locale).toBeUndefined()
  })

  it('main.ts installs the config exactly once and before mount', () => {
    const main = readFileSync(join(SRC, 'main.ts'), 'utf-8')
    const callSites = main.match(/installElementPlusGlobalConfig\(app\)/g) ?? []
    expect(callSites).toHaveLength(1)
    expect(main.indexOf('installElementPlusGlobalConfig(app)')).toBeLessThan(
      main.indexOf('app.mount('),
    )
  })

  it('no second element-plus global-config install site exists under src', () => {
    const offenders = walk(SRC)
      .filter((f) => !f.endsWith('elementPlusGlobalConfig.ts'))
      .filter((f) => /provideGlobalConfig\s*\(/.test(readFileSync(f, 'utf-8')))
    expect(offenders).toEqual([])
  })

  it('no per-page dialog.draggable declaration exists under src', () => {
    const offenders = walk(SRC)
      .filter((f) => !f.endsWith('elementPlusGlobalConfig.ts'))
      .filter((f) => /dialog\s*:\s*\{[^}]*draggable/.test(readFileSync(f, 'utf-8')))
    expect(offenders).toEqual([])
  })
})
