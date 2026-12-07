import fs from 'node:fs'
import path from 'node:path'
import { resolveBizMessage } from '@/utils/bizErrorLocale'

/**
 * Shared scanner used by the locale contract tests: recursively walks every
 * .java source under `dir` and collects capture group 1 of each match of
 * `pattern` found in the file text. Single source per R40 -- both the
 * appauto error-message locale contract and the admin message-key locale
 * contract consume this instead of copying the traversal.
 */
export function collectMessageKeysFromJava(
  dir: string,
  pattern: RegExp,
  acc: Set<string> = new Set(),
): Set<string> {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) {
      collectMessageKeysFromJava(full, pattern, acc)
      continue
    }
    if (!entry.name.endsWith('.java')) continue
    const text = fs.readFileSync(full, 'utf8')
    for (const match of text.matchAll(pattern)) {
      acc.add(match[1])
    }
  }
  return acc
}

/**
 * Probe every message key through the locale-aware business resolver and
 * return the keys that failed to render (still fallback or with unfilled
 * {0} placeholders). Shared by all locale contract tests per R40.
 */
export function findUnresolvedLocaleKeys(
  keys: string[],
  fallback: string,
  params: string[],
): string[] {
  return keys.filter((key) => {
    const text = resolveBizMessage({ message_key: key, params, msg: fallback }, fallback)
    return text === fallback || text.includes('{0}')
  })
}

/**
 * Flatten a nested locale object into dotted key paths. Shared helper for
 * locale contract comparisons per R40.
 */
export function flattenLocaleKeys(
  node: Record<string, unknown>,
  prefix = '',
  acc: string[] = [],
): string[] {
  for (const [key, value] of Object.entries(node)) {
    const next = prefix ? `${prefix}.${key}` : key
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      flattenLocaleKeys(value as Record<string, unknown>, next, acc)
    } else {
      acc.push(next)
    }
  }
  return acc
}
