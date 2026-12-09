/**
 * Review-lock session for the case editors (single source).
 *
 * Both surfaces that open the shared case edit form hold the row's review
 * lock for the whole editing session: acquire on open, heartbeat while the
 * editor is alive, release on close/save. A lost heartbeat must eject the
 * editor with the pointed message the server gave — editing without the lock
 * is worse than the stale-banner the detail page shows, so the callback owns
 * that exit and the consumer decides where the user lands.
 */
import { ref, type Ref } from 'vue'
import { ElMessage } from 'element-plus'
import { acquireReviewLock, heartbeatReviewLock, releaseReviewLock } from '@/api/case'
import { bizErrorMsg } from '@/utils/bizError'
import { useI18n } from 'vue-i18n'

/** Server-side lease renewal cadence, mirrored from the core lock TTL. */
export const REVIEW_HEARTBEAT_MS = 60_000

/** Tri-state outcome: surfaces render 'blocked' as a banner or warning and
 *  'error' as an error toast, each with its own copy. */
export type ReviewLockOutcome = 'ok' | 'blocked' | 'error'

export interface ReviewLockSession {
  lockHeld: Ref<boolean>
  lockAcquiring: Ref<boolean>
  lockBlockedMsg: Ref<string>
  /** Acquire for `caseId`; the message of the failing outcome lands in
   *  lockBlockedMsg for the caller to surface. */
  acquire: (caseId: number, blockedFallback: string, errorFallback: string) => Promise<ReviewLockOutcome>
  retry: () => Promise<ReviewLockOutcome>
  startHeartbeat: (caseId: number, onLost: (msg: string) => void) => void
  stopHeartbeat: () => void
  /** Fire-and-forget release; safe to call when no lock is held. */
  drop: (caseId: number) => void
}

export function useReviewLock(): ReviewLockSession {
  const { t } = useI18n()
  const lockHeld = ref(false)
  const lockAcquiring = ref(false)
  const lockBlockedMsg = ref('')
  let heldId: number | null = null
  let heartbeatTimer: ReturnType<typeof setInterval> | null = null

  function stopHeartbeat(): void {
    if (heartbeatTimer !== null) {
      clearInterval(heartbeatTimer)
      heartbeatTimer = null
    }
  }

  function startHeartbeat(caseId: number, onLost: (msg: string) => void): void {
    stopHeartbeat()
    heartbeatTimer = setInterval(async () => {
      try {
        await heartbeatReviewLock(caseId)
      } catch (e) {
        const code = String((e as { code?: string }).code ?? '')
        if (code === '409' || code === '40904') {
          stopHeartbeat()
          lockHeld.value = false
          heldId = null
          const msg = bizErrorMsg(e, t('caseDetail.lockExpired'))
          lockBlockedMsg.value = msg
          onLost(msg)
        }
      }
    }, REVIEW_HEARTBEAT_MS)
  }

  async function acquire(
    caseId: number,
    blockedFallback: string,
    errorFallback: string,
  ): Promise<ReviewLockOutcome> {
    lockAcquiring.value = true
    try {
      await acquireReviewLock(caseId)
    } catch (e) {
      const code = String((e as { code?: string }).code ?? '')
      if (code === '409' || code === '40904') {
        lockBlockedMsg.value = bizErrorMsg(e, blockedFallback)
        return 'blocked'
      }
      lockBlockedMsg.value = bizErrorMsg(e, errorFallback)
      return 'error'
    } finally {
      lockAcquiring.value = false
    }
    lockBlockedMsg.value = ''
    lockHeld.value = true
    heldId = caseId
    return 'ok'
  }

  let lastArgs: [number, string, string] | null = null

  async function retry(): Promise<ReviewLockOutcome> {
    if (!lastArgs) return 'error'
    return acquire(...lastArgs)
  }

  function drop(caseId: number): void {
    stopHeartbeat()
    if (lockHeld.value || heldId === caseId) {
      lockHeld.value = false
      heldId = null
      void releaseReviewLock(caseId).catch(() => { /* release races the TTL; never blocks the UI */ })
    }
  }

  // Keep acquire retryable with the same fallback copy the surface used.
  const acquireWrapped: ReviewLockSession['acquire'] = (caseId, blockedFallback, errorFallback) => {
    lastArgs = [caseId, blockedFallback, errorFallback]
    return acquire(caseId, blockedFallback, errorFallback)
  }

  return {
    lockHeld,
    lockAcquiring,
    lockBlockedMsg,
    acquire: acquireWrapped,
    retry,
    startHeartbeat,
    stopHeartbeat,
    drop,
  }
}
