/**
 * Local draft autosave for the interface editor.
 *
 * A half-written body/assertion/auth edit is expensive to retype, so the form
 * keeps it in localStorage per project + interface until it is saved or
 * discarded. The saved definition stays the baseline: a stored draft only
 * counts while it differs from what the server holds, and on open it is
 * offered for restore (never applied silently — an old draft must not
 * overwrite newer server content without the user saying so).
 */
import { ref } from 'vue'

export interface ApiTestDraftFields {
  name: string
  method: string
  protocol: string
  urlPath: string
  body: string
  assertions: string
  precondition: string
  loop: string
  auth: string
}

export interface StoredDraft {
  savedAt: number
  fields: ApiTestDraftFields
}

export const DRAFT_KEY_PREFIX = 'apitest.draft.v1'

/** Unsaved interface (requestId null) shares one draft slot per project. */
export function draftKeyFor(projectId: number | null, requestId: number | null): string | null {
  if (projectId === null || !Number.isFinite(projectId)) return null
  const scope = requestId === null ? 'new' : String(requestId)
  return `${DRAFT_KEY_PREFIX}:${projectId}:${scope}`
}

export function emptyDraftFields(): ApiTestDraftFields {
  return {
    name: '',
    method: 'GET',
    protocol: 'http',
    urlPath: '',
    body: '',
    assertions: '[]',
    precondition: '{}',
    loop: '{}',
    auth: '{}',
  }
}

const FIELD_KEYS: (keyof ApiTestDraftFields)[] = [
  'name', 'method', 'protocol', 'urlPath', 'body', 'assertions', 'precondition', 'loop', 'auth',
]

/** True when any editor field differs from the baseline (the saved row). */
export function draftDiffers(a: ApiTestDraftFields | null | undefined, b: ApiTestDraftFields | null | undefined): boolean {
  if (!a || !b) return true
  return FIELD_KEYS.some((key) => a[key] !== b[key])
}

type DraftStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

function defaultStorage(): DraftStorage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

/**
 * Read a stored draft. A missing, unparsable or shape-drifted record answers
 * null and is removed, so a bad record can never resurface as a phantom
 * restore prompt.
 */
export function readDraft(
  key: string | null,
  storage: DraftStorage | null = defaultStorage(),
): StoredDraft | null {
  if (!key || !storage) return null
  let raw: string | null = null
  try {
    raw = storage.getItem(key)
  } catch {
    return null
  }
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw) as Partial<StoredDraft>
    const fields = parsed.fields as Partial<ApiTestDraftFields> | undefined
    if (!fields || typeof parsed.savedAt !== 'number') throw new Error('shape')
    const normalized = emptyDraftFields()
    FIELD_KEYS.forEach((field) => {
      const value = fields[field]
      if (typeof value !== 'string') throw new Error('field')
      normalized[field] = value
    })
    return { savedAt: parsed.savedAt, fields: normalized }
  } catch {
    try {
      storage.removeItem(key)
    } catch {
      // A storage that refuses writes also refuses this cleanup; nothing to do.
    }
    return null
  }
}

export function writeDraft(
  key: string | null,
  fields: ApiTestDraftFields,
  storage: DraftStorage | null = defaultStorage(),
  now: number = Date.now(),
): void {
  if (!key || !storage) return
  try {
    storage.setItem(key, JSON.stringify({ savedAt: now, fields } satisfies StoredDraft))
  } catch {
    // Quota or private-mode refusals drop the draft; the form itself is intact.
  }
}

export function clearDraft(
  key: string | null,
  storage: DraftStorage | null = defaultStorage(),
): void {
  if (!key || !storage) return
  try {
    storage.removeItem(key)
  } catch {
    // Nothing to recover from a read-only storage.
  }
}

/**
 * Debounced writer used by the editor: bursts of typing collapse into one
 * write, and a form that matches the baseline removes the stored draft instead
 * of keeping a stale copy.
 */
export function useApiTestDraft(delayMs = 800) {
  let timer: ReturnType<typeof setTimeout> | null = null

  function flush(key: string | null, fields: ApiTestDraftFields, baseline: ApiTestDraftFields): void {
    if (draftDiffers(fields, baseline)) writeDraft(key, fields)
    else clearDraft(key)
  }

  function schedule(key: string | null, fields: ApiTestDraftFields, baseline: ApiTestDraftFields): void {
    if (timer !== null) clearTimeout(timer)
    timer = setTimeout(() => {
      timer = null
      flush(key, fields, baseline)
    }, delayMs)
  }

  function cancel(): void {
    if (timer !== null) clearTimeout(timer)
    timer = null
  }

  return { schedule, flush, cancel }
}

/** Restore banner state shared by the view and its tests. */
export function useDraftRestorePrompt() {
  const pending = ref<StoredDraft | null>(null)
  return { pending }
}
