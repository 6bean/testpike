import { onScopeDispose, ref, watch, type Ref } from 'vue'

/**
 * Shared hijack guard for file-picking surfaces (drag-and-drop law, rule 3).
 *
 * While a file selection surface is open, a file dropped anywhere else on
 * the page must never let the browser navigate away and steal the whole app
 * (the "looks like a crash" failure mode). This is the single source: hosts
 * pass a visibility ref, the guard attaches window-level capture-phase
 * dragover/drop preventDefault listeners while it is true and detaches on
 * close or scope dispose. It also exposes `dragging` so the real drop
 * container can light up as a visible drop target instead of being the only
 * recognizable landing spot.
 *
 * Private per-page copies of this listener pair are forbidden — new drop
 * surfaces consume this composable.
 */
export function useFileDropGuard(visible: Ref<boolean>) {
  const dragging = ref(false)

  const carriesFiles = (ev: Event): boolean => {
    const types = (ev as DragEvent).dataTransfer?.types
    return !!types && Array.from(types).includes('Files')
  }

  const onDragOver = (ev: Event): void => {
    if (!carriesFiles(ev)) return
    ev.preventDefault()
    dragging.value = true
  }

  const onDrop = (ev: Event): void => {
    if (!carriesFiles(ev)) return
    ev.preventDefault()
    dragging.value = false
  }

  const onDragLeave = (ev: Event): void => {
    if ((ev as DragEvent).relatedTarget === null) dragging.value = false
  }

  const onDragEnd = (): void => {
    dragging.value = false
  }

  const attach = (): void => {
    window.addEventListener('dragover', onDragOver, true)
    window.addEventListener('drop', onDrop, true)
    window.addEventListener('dragleave', onDragLeave, true)
    window.addEventListener('dragend', onDragEnd, true)
  }

  const detach = (): void => {
    window.removeEventListener('dragover', onDragOver, true)
    window.removeEventListener('drop', onDrop, true)
    window.removeEventListener('dragleave', onDragLeave, true)
    window.removeEventListener('dragend', onDragEnd, true)
    dragging.value = false
  }

  watch(visible, (open) => {
    if (open) attach()
    else detach()
  }, { immediate: true })

  onScopeDispose(detach)

  return { dragging }
}
