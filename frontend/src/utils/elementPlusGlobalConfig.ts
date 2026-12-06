/**
 * Site-wide Element Plus global config, installed once on the app.
 *
 * Two keys live here and MUST stay in one provideGlobalConfig call — each call
 * replaces the whole app-level config object, so a second installer silently
 * drops whatever the first one provided (measured 2026-12-05: the locale
 * installer landed first, the dialog installer then replaced it, and every
 * confirmation dialog rendered the library default English buttons inside the
 * Chinese UI).
 *
 * 1) dialog.draggable = true — user report 2026-11-23: dialogs could not be
 *    dragged because a per-page flag lived on 120 of 146 usages only.
 *    Element Plus reads `props.draggable ?? globalConfig.dialog.draggable ??
 *    false`; per-page `:draggable="false"` still wins.
 * 2) locale — Element Plus dialog services (message box / message /
 *    notification) mount outside the router tree, so an in-tree
 *    <el-config-provider> never reaches them. The config is reactive over the
 *    same locale ref the tree uses, so a runtime language switch reaches both
 *    faces.
 *
 * Contract: tests/ui/elementPlusGlobalConfig.test.ts. Pages must not add
 * per-page draggable flags or hand-rolled title-bar drag listeners (S-18 in
 * tools/ui_structure_audit.py) and must not declare a second global config.
 */
import { computed, type App } from 'vue'
import { provideGlobalConfig } from 'element-plus'
import { elLocale } from './i18n'

/** App-level Element Plus config fragment (single source for these keys). */
export function installElementPlusGlobalConfig(app: App): void {
  provideGlobalConfig(
    computed(() => ({
      dialog: { draggable: true },
      locale: elLocale.value,
    })),
    app,
    true,
  )
}
