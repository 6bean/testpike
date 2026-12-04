/**
 * Dialog phantom-scrollbar static ledger (R81, 11-29 user report).
 *
 * Symptom gate (authoritative): a dialog/drawer whose content does NOT reach
 * the height cap must not show a vertical scrollbar — `.el-dialog__body` is
 * `overflow-y: auto` site-wide (theme.scss), so any layout artifact that makes
 * the drawn content taller than the body box (bleed-outs like
 * `margin: -10px; padding: 10px` compensations) materializes as a permanent
 * scrollbar over a few fields. The real-browser assertion lives in
 * tests/e2e/test_r81_phantom_dialog_scrollbar.py.
 *
 * This file is the candidate ledger: it flags every negative-margin
 * declaration inside the <style> block of a component that renders
 * el-dialog/el-drawer. Exemptions are registered below with a mandatory
 * geometric reason and the ratchet only shrinks (new sites are red).
 * Negative top/bottom compensation on an INTERIOR sibling whose bottom margin
 * is positive cannot spill the body box (it only overlaps the previous
 * sibling), which is why the two registered entries stay green under the
 * E2E gate too.
 */
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

const SRC = new URL('../../src', import.meta.url).pathname

function walk(dir: string, out: string[] = []): string[] {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name)
    if (statSync(p).isDirectory()) {
      if (name === 'node_modules') continue
      walk(p, out)
    } else if (name.endsWith('.vue')) {
      out.push(p)
    }
  }
  return out
}

/** candidate shape: negative margin value inside a style block.
 *  CSS comments are stripped first — prose quoting a removed violation is
 *  not a declaration (anti-false-positive layer). */
function negativeMarginLines(styleBlock: string): string[] {
  return styleBlock
    .replace(/\/\*[\s\S]*?\*\//g, ' ')
    .split('\n')
    .map((l) => l.trim())
    .filter((l) => /margin[^:]*:\s*-\s?\d/.test(l))
}

/** style blocks of components that render a dialog or drawer */
function dialogCandidates(): { file: string; hits: string[] }[] {
  const out: { file: string; hits: string[] }[] = []
  for (const file of walk(SRC)) {
    const text = readFileSync(file, 'utf-8')
    if (!/<el-dialog|<el-drawer/.test(text)) continue
    const blocks = [...text.matchAll(/<style[^>]*>([\s\S]*?)<\/style>/g)]
    const hits = blocks.flatMap((b) => negativeMarginLines(b[1]))
    if (hits.length) out.push({ file: file.slice(SRC.length + 1), hits })
  }
  return out
}

/**
 * Registered exemptions (reason mandatory, ratchet only shrinks):
 * - PerfScenarioWizard `.pw__step-params`: negative TOP margin only, positive
 *   bottom (8px) — interior collapsed area under each step row, it overlaps
 *   the previous sibling and its drawn bottom never passes the flow bottom,
 *   so the scrollable body cannot gain phantom overflow.
 * - DeadLetterQueueView `.basis-note`: same shape (negative top, positive
 *   bottom) on an interior block — no body spill.
 */
const EXEMPT: Record<string, string> = {
  'views/perf/PerfScenarioWizard.vue':
    'negative top margin on an interior sibling with positive bottom margin; no scrollable-box spill (R81 ledger)',
  'views/system/DeadLetterQueueView.vue':
    'negative top margin on an interior block with positive bottom margin; no scrollable-box spill (R81 ledger)',
}

describe('R81 dialog phantom-scrollbar candidate ledger', () => {
  it('FileUploadDialog keeps the drop host spill-free (margin must not go negative again)', () => {
    const text = readFileSync(join(SRC, 'components/FileUploadDialog.vue'), 'utf-8')
    const style = [...text.matchAll(/<style[^>]*>([\s\S]*?)<\/style>/g)].map((m) => m[1]).join('\n')
    expect(style).not.toMatch(/\.file-upload-drop-host[^}]*margin[^:]*:\s*-/s)
  })

  it('every negative-margin dialog candidate is an explained registered exemption', () => {
    const candidates = dialogCandidates()
    for (const c of candidates) {
      expect(EXEMPT[c.file], `new negative-margin site in a dialog component: ${c.file} -> ${c.hits.join(' | ')} (register a geometric reason or remove the bleed)`).toBeTruthy()
      expect(EXEMPT[c.file].length, `exemption for ${c.file} must carry a reason`).toBeGreaterThan(10)
    }
    // ratchet: the ledger never grows
    expect(candidates.length).toBeLessThanOrEqual(Object.keys(EXEMPT).length)
  })

  it('fixture self-checks: the detector catches a synthetic bleed, passes a clean rule, ignores prose in comments', () => {
    // bidirectional guard against a no-op detector (R43)
    const bleed = '.host {\n  margin: -10px;\n  padding: 10px;\n}'
    const clean = '.host {\n  margin: 0;\n  padding: 10px;\n}'
    const prose = '/* the old `margin: -10px` hack is gone */\n.host { margin: 0; }'
    expect(negativeMarginLines(bleed)).toEqual(['margin: -10px;'])
    expect(negativeMarginLines(clean)).toEqual([])
    expect(negativeMarginLines(prose)).toEqual([])
  })
})
