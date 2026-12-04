/**
 * Streaming-render equivalence + tail-stability contract.
 *
 * Part 1 (equivalence): the block-split renderer must produce EXACTLY the
 * legacy whole-body lexer output for a corpus that covers every block kind
 * (paragraphs, fences open and closed, headings incl. 7-hash edge, ul/ol runs,
 * Chinese ordinal lists, GFM tables with alignment, escape surfaces, emoji
 * surrogates, blank-line storms). The golden file was generated from the
 * legacy renderer at the pre-refactor commit — regressions here mean the
 * dialog answers would render differently than before.
 *
 * Part 2 (tail stability): the incremental DOM contract needs one property of
 * the splitter: while the source only grows at its tail, every block except
 * the last one is sealed forever (the last may grow or split, which only
 * repaints the tail node). Violating this would retro-replace settled DOM.
 *
 * Pure node logic (repo convention for tests/ui), no jsdom.
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { splitMarkdownBlocks, renderMarkdownBlock, renderMarkdown } from '@/utils/markdownBlocks'

const golden = JSON.parse(
  readFileSync(fileURLToPath(new URL('./fixtures/markdownBlocksGolden.json', import.meta.url)), 'utf8'),
) as Array<{ src: string; html: string }>

describe('block renderer equals the legacy whole-body lexer (golden)', () => {
  it('every corpus entry renders byte-identical', () => {
    for (const { src, html } of golden) {
      const viaBlocks = splitMarkdownBlocks(src).map(renderMarkdownBlock).join('\n')
      expect(viaBlocks, `blocks path differs for ${JSON.stringify(src.slice(0, 40))}`).toBe(html)
      expect(renderMarkdown(src), `join helper differs for ${JSON.stringify(src.slice(0, 40))}`).toBe(html)
    }
  })
})

describe('append-only sources keep sealed blocks immutable', () => {
  const rich = golden.map((g) => g.src).filter((s) => s.length > 0).join('\n\n') + '\n\nfinal paragraph\n'
  it('only the LAST block ever changes as the answer grows', () => {
    let previous: string[] | null = null
    for (let cut = 1; cut <= rich.length; cut += 7) {
      const blocks = splitMarkdownBlocks(rich.slice(0, cut))
      if (previous) {
        const common = Math.min(previous.length - 1, blocks.length)
        // everything sealed before the previous tail must still be there,
        // byte-identical, at the same index
        expect(blocks.slice(0, common), `tail-stability broken at offset ${cut}`)
          .toEqual(previous.slice(0, common))
      }
      previous = blocks
    }
  })
})
