/**
 * Binds page-level action hotkeys on the window and feeds the pure matcher in
 * `utils/actionHotkeys` the two live gates (typing focus, visible overlay).
 * Anything the matcher rejects is left to the browser untouched.
 */
import { onBeforeUnmount, onMounted } from 'vue'
import {
  hasOpenOverlay,
  isTypingTarget,
  pickActionHotkey,
  type ActionHotkey,
} from '@/utils/actionHotkeys'

export function useActionHotkeys(bindings: readonly ActionHotkey[]): void {
  function onKeydown(event: KeyboardEvent): void {
    const hit = pickActionHotkey(bindings, event, {
      typing: isTypingTarget(event.target),
      overlayOpen: hasOpenOverlay(),
    })
    if (!hit) return
    event.preventDefault()
    hit.run()
  }

  onMounted(() => window.addEventListener('keydown', onKeydown))
  onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
}
