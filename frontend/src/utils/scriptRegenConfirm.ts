

import type { ScriptRegenResult } from '@/api/case'
import { resolveBizMessage } from './bizErrorLocale'
import { i18n } from './i18n'


export type { ScriptRegenResult }

/**
 * Confirm payloads from POST /cases/{id}/script/regenerate ride the same
 * locale-key channel (message_key + params) as error bodies. The raw result
 * type lives in the api mirror which this package must not touch, so the
 * channel fields are extended locally and fed to the single-source resolver.
 */
export type ScriptRegenConfirmPayload = ScriptRegenResult & {
  message_key?: string | null
  params?: unknown[] | null
}


function fallbackOverwriteText(): string {
  const g = i18n.global as unknown as { t: (k: string) => unknown }
  const text = String(g.t('caseDetail.regenOverwriteFallback'))
  return text && text !== 'caseDetail.regenOverwriteFallback'
    ? text
    : 'Regenerating will overwrite your manually edited script. Continue?'
}


export async function submitRegenWithOverwriteGuard(
  call: (force: boolean) => Promise<ScriptRegenConfirmPayload>,
  confirm: (message: string) => Promise<void>,
): Promise<number | null> {
  let res = await call(false)
  if (res.need_confirm) {
    await confirm(resolveBizMessage(
      { message_key: res.message_key ?? null, params: res.params ?? null, msg: res.message },
      fallbackOverwriteText(),
    ))
    res = await call(true)
    if (res.need_confirm) return null
  }
  return res.taskId ?? null
}
