import { i18n } from './i18n'

/**
 * Single-source renderer for the backend error contract.
 *
 * Failed responses may carry a stable `message_key` (domain.action.shape)
 * plus positional `params` next to the legacy `msg` fallback. When the key
 * resolves in the current locale the translated sentence (with values
 * interpolated) is shown; otherwise the backend message is kept verbatim so
 * endpoints that have not been keyed yet behave exactly as before.
 */
export interface ErrorContractBody {
  message_key?: string | null
  params?: unknown[] | null
  msg?: string | null
}

const KEY_PREFIX = 'errors.'

/**
 * A backend sentence may need a value that is itself display copy (a field
 * label or a screen name). The backend has no locale, so it passes such a
 * value as `{ key: "fields.<area>.<name>" }` and this renderer resolves it in
 * the active locale; plain strings and numbers are interpolated untouched.
 * When the label key is missing the last segment is shown in plain form, so a
 * dictionary gap never leaks a dotted key path onto the screen.
 */
export function renderParam(value: unknown): unknown {
  if (value && typeof value === 'object' && typeof (value as { key?: unknown }).key === 'string') {
    const keyed = value as { key: string; params?: unknown[] }
    const labelKey = keyed.key
    try {
      if (i18n.global.te(labelKey)) {
        const nested = Array.isArray(keyed.params)
          ? (keyed.params.map(renderParam) as (string | number)[])
          : []
        return String(i18n.global.t(labelKey, nested))
      }
    } catch {
      // fall through to the plain last segment
    }
    const tail = labelKey.slice(labelKey.lastIndexOf('.') + 1)
    return tail.replace(/_/g, ' ')
  }
  return value
}

export function resolveBizMessage(body: ErrorContractBody | null | undefined, fallback: string): string {
  if (!body) return fallback
  const key = typeof body.message_key === 'string' ? body.message_key.trim() : ''
  if (key) {
    const full = KEY_PREFIX + key
    try {
      if (i18n.global.te(full)) {
        const params = Array.isArray(body.params) ? body.params.map(renderParam) as (string | number)[] : []
        const text = String(i18n.global.t(full, params))
        if (text && text !== full) return text
      }
    } catch {
      // A malformed locale entry must never swallow the backend message.
    }
  }
  const backendMsg = typeof body.msg === 'string' ? body.msg.trim() : ''
  return backendMsg || fallback
}
