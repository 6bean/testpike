/**
 * Page-level action hotkeys: a tiny pure matcher plus the environment probes
 * that decide whether a key may act at all.
 *
 * The matcher owns no DOM listeners so it stays testable; the composable
 * `useActionHotkeys` only feeds it live state. A key never acts while the user
 * is typing in a field, while a dialog/message-box overlay is open, while an
 * IME composition is in flight, or when the event was already handled.
 * Bindings without `ctrlOrMeta` never fire while Ctrl/Meta/Alt is held, so
 * browser combinations (Ctrl+R, Ctrl+S) keep their own meaning.
 */

export interface ActionHotkey {
  /** Logical key, matched case-insensitively (`r`, `s`, `Enter`). */
  key: string
  /** true = require Ctrl or Meta; default = require no Ctrl/Meta/Alt. */
  ctrlOrMeta?: boolean
  /** Extra gate: false keeps the key inert (busy state, missing anchor...). */
  enabled?: () => boolean
  run: () => void
}

export interface HotkeyEnv {
  /** Focus sits in an editable field. */
  typing: boolean
  /** A modal dialog or message box is on screen. */
  overlayOpen: boolean
}

const EDITABLE_TAGS = new Set(['INPUT', 'TEXTAREA', 'SELECT'])

/** True when focus lives in a control that consumes plain letters. */
export function isTypingTarget(target: EventTarget | null): boolean {
  if (!target || typeof (target as HTMLElement).tagName !== 'string') return false
  const element = target as HTMLElement
  if (element.isContentEditable) return true
  return EDITABLE_TAGS.has(element.tagName)
}

/** True when an Element Plus dialog or message box overlay is visible. */
export function hasOpenOverlay(): boolean {
  if (typeof document === 'undefined') return false
  const overlays = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay'))
  return overlays.some((overlay) => getComputedStyle(overlay).display !== 'none')
}

export function pickActionHotkey(
  bindings: readonly ActionHotkey[],
  event: KeyboardEvent,
  env: HotkeyEnv,
): ActionHotkey | null {
  if (event.defaultPrevented || event.isComposing) return null
  if (env.typing || env.overlayOpen) return null
  const pressed = event.key.toLowerCase()
  for (const binding of bindings) {
    if (binding.key.toLowerCase() !== pressed) continue
    if (binding.ctrlOrMeta) {
      if (!event.ctrlKey && !event.metaKey) continue
    } else if (event.ctrlKey || event.metaKey || event.altKey) {
      continue
    }
    if (binding.enabled && !binding.enabled()) continue
    return binding
  }
  return null
}
