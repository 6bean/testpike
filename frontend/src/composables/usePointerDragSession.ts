/**
 * Pointer drag session lifecycle (window-listener form).
 *
 * Surfaces that drag while the pointer may leave the handle (the chat dock's
 * grab strip, the chat bubble, the reservation band) attach their move/up
 * listeners to WINDOW. A hand-rolled move+up pair leaks on every interrupted
 * drag: pointercancel (system gesture takeover, pen removal, alt+tab while
 * pressed) never reaches pointerup, the listeners stay attached, and every
 * LATER unpressed pointer move keeps driving the surface — the product
 * defect behind "the AI chat dock/bubble drifts to other positions on its
 * own", with the ghost values persisted into the user's preference bucket.
 * A release lost outside the browser window strands the session the same way.
 *
 * One fold point (target injected so the node-layer test needs no DOM):
 * - binds move/up/cancel at start, removes all three exactly once at end;
 * - events from a different pointerId are ignored (a second touch cannot
 *   hijack a running drag);
 * - a move arriving with no button/contact held ENDS the session as
 *   cancelled (recovers from a release that never arrived);
 * - onEnd says whether the interaction was cancelled, so callers can skip
 *   commit paths (snap+persist, click activation, dialog dispatch) when the
 *   gesture was interrupted rather than released;
 * - the returned disposer detaches a still-live session silently, for
 *   component unmount.
 */

export interface DragSessionHandlers {
  onMove: (e: PointerEvent) => void
  onEnd: (e: PointerEvent, cancelled: boolean) => void
}

/** Minimal listener surface; window satisfies it, tests pass a stub. */
export interface DragListenerTarget {
  addEventListener(type: string, listener: EventListener): void
  removeEventListener(type: string, listener: EventListener): void
}

export function startPointerDragSession(
  start: PointerEvent,
  handlers: DragSessionHandlers,
  target: DragListenerTarget = window,
): () => void {
  const pointerId = start.pointerId
  let live = true

  const onMove = (e: Event) => {
    if (!live) return
    const ev = e as PointerEvent
    if (ev.pointerId !== pointerId) return
    if (ev.buttons === 0) {
      // No button/contact held under a "move": the press is gone (release lost
      // off-window). End the session instead of driving the surface ghostly.
      finish(ev, true)
      return
    }
    handlers.onMove(ev)
  }
  const onUp = (e: Event) => {
    const ev = e as PointerEvent
    if (ev.pointerId === pointerId) finish(ev, false)
  }
  const onCancel = (e: Event) => {
    const ev = e as PointerEvent
    if (ev.pointerId === pointerId) finish(ev, true)
  }
  function finish(ev: PointerEvent, cancelled: boolean): void {
    if (!live) return
    live = false
    target.removeEventListener('pointermove', onMove)
    target.removeEventListener('pointerup', onUp)
    target.removeEventListener('pointercancel', onCancel)
    handlers.onEnd(ev, cancelled)
  }

  target.addEventListener('pointermove', onMove)
  target.addEventListener('pointerup', onUp)
  target.addEventListener('pointercancel', onCancel)
  return () => {
    if (!live) return
    live = false
    target.removeEventListener('pointermove', onMove)
    target.removeEventListener('pointerup', onUp)
    target.removeEventListener('pointercancel', onCancel)
  }
}
