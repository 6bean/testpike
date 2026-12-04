/**
 * Zero-operand assertion rows must survive the save (agent trajectory face):
 * terminal_closed needs no expected value, so its built
 * object carries a single {type} key. The old flush() filter dropped every
 * single-key row, silently deleting a row that was on screen — the face
 * disagreed with the effective value. This pins the corrected predicate so
 * the regression cannot silently return.
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { validateAssertionRow } from '@/utils/assertionForm'

const here = dirname(fileURLToPath(import.meta.url))
const builderRaw = readFileSync(resolve(here, '../../src/components/AssertionBuilder.vue'), 'utf-8')

describe('flush keeps typed single-key rows and still drops blank ones', () => {
  it('the filter is type-aware, not a bare key-count drop', () => {
    // Negative control: the silent-drop predicate must be gone.
    expect(builderRaw, 'flush must not regress to dropping every single-key row').not.toMatch(
      /filter\(\(r\) => Object\.keys\(r\)\.length > 1\)/,
    )
    expect(builderRaw).toMatch(/!isBlankRow\(r\)/)
    expect(builderRaw).toMatch(/row\.type\.trim\(\) === ''/)
  })

  it('the gate itself accepts a bare terminal_closed row (no second vocabulary)', () => {
    expect(validateAssertionRow({ type: 'terminal_closed' }, 'http')).toBeNull()
  })
})
