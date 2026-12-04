/**
 * Block-level markdown segmentation for incremental rendering.
 *
 * Why this module exists: the dialog kernel appends the answer one streamed
 * frame at a time, and the whole-body renderer used to re-parse AND replace
 * the entire answer DOM on every appended chunk — an O(total length) cost
 * repeated tens of times per second, which made the visible growth arrive in
 * clumps instead of smoothly. Segmentation turns the stream into append-only
 * top-level blocks: every block before the last one is immutable once sealed
 * (the source only grows at its tail), so the component can keep the settled
 * blocks untouched in the DOM and only repaint the open tail block.
 *
 * Splitting mirrors the block scanner of the legacy whole-body renderer
 * line-for-line, so `splitMarkdownBlocks(src).map(renderMarkdownBlock).join('\n')`
 * equals the legacy output for every input (pinned by a generated golden
 * corpus in tests/ui/markdownBlocksEquivalence.test.ts).
 *
 * Render results pass through a bounded FIFO memo: sealed blocks re-enter it
 * on every repaint of a long answer, and the memo turns those hits into pure
 * lookups. The bound keeps the cache evictable by design (no unbounded map).
 */

/** Escape FIRST everywhere: every emitted tag comes from this module, so a
 *  streamed payload can never inject markup through v-html. */
export function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function renderInline(escaped: string): string {
  let s = escaped
  s = s.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>')
  s = s.replace(/\[([^\]]+)\]\((?!(?:https?:|mailto:))[^\s)]*\)/g, '$1')
  s = s.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  s = s.replace(/(^|[^*])\*([^*\n]+)\*(?!\*)/g, '$1<em>$2</em>')
  s = s.replace(/`([^`]+)`/g, '<code>$1</code>')
  return s
}

const FENCE_RE = /^\s*```/
const HEADING_RE = /^(#{1,6})\s+(.*)$/
const HR_RE = /^\s*(---+|\*\*\*+)\s*$/
const UL_RE = /^\s*[-*+]\s+(.*)$/
const OL_RE = /^\s*\d+[.、]\s+(.*)$/
const TABLE_ROW_RE = /^\s*\|.*\|\s*$/
const TABLE_SEP_RE = /^\s*\|?[\s:|-]+\|?\s*$/

function isTableStart(lines: string[], i: number): boolean {
  return TABLE_ROW_RE.test(lines[i])
    && i + 1 < lines.length
    && TABLE_SEP_RE.test(lines[i + 1])
    && lines[i + 1].includes('-')
}

/**
 * Cut the source into top-level block raws (fences, headings, rules, list
 * runs, table runs, paragraph runs) exactly where the legacy scanner closed
 * a block. Blank lines separate blocks and are dropped (they rendered
 * nothing before either). A block left open at the end of the source (growing
 * paragraph, unclosed fence...) is simply the last element.
 */
export function splitMarkdownBlocks(src: string): string[] {
  const lines = src.split(/\r?\n/)
  const blocks: string[] = []
  let i = 0
  let para: string[] = []
  const flushPara = () => {
    if (para.length) {
      blocks.push(para.join('\n'))
      para = []
    }
  }
  while (i < lines.length) {
    const line = lines[i]
    const fence = FENCE_RE.exec(line)
    if (fence) {
      flushPara()
      const buf = [line]
      i += 1
      while (i < lines.length && !FENCE_RE.test(lines[i])) {
        buf.push(lines[i])
        i += 1
      }
      if (i < lines.length) {
        // closing fence belongs to the block (legacy consumed it here too)
        buf.push(lines[i])
        i += 1
      }
      blocks.push(buf.join('\n'))
      continue
    }
    const heading = HEADING_RE.exec(line)
    if (heading) {
      flushPara()
      blocks.push(line)
      i += 1
      continue
    }
    if (HR_RE.test(line)) {
      flushPara()
      blocks.push(line)
      i += 1
      continue
    }
    const ul = UL_RE.exec(line)
    const ol = OL_RE.exec(line)
    if (ul || ol) {
      flushPara()
      const ordered = Boolean(ol)
      const buf = [line]
      i += 1
      while (i < lines.length) {
        const m = ordered ? OL_RE.exec(lines[i]) : UL_RE.exec(lines[i])
        if (!m) break
        buf.push(lines[i])
        i += 1
      }
      blocks.push(buf.join('\n'))
      continue
    }
    if (isTableStart(lines, i)) {
      flushPara()
      const buf = [lines[i], lines[i + 1]]
      i += 2
      while (i < lines.length && TABLE_ROW_RE.test(lines[i])) {
        buf.push(lines[i])
        i += 1
      }
      blocks.push(buf.join('\n'))
      continue
    }
    if (!line.trim()) {
      flushPara()
      i += 1
      continue
    }
    para.push(line)
    i += 1
  }
  flushPara()
  return blocks
}

/**
 * Render ONE block of escaped markdown to HTML. The body is the legacy
 * scanner applied to a segment that is already block-aligned: fences close
 * inside it (or run to its end), list runs are homogeneous, tables carry
 * their separator row — so the generic path reproduces the legacy output.
 */
export function renderEscapedMarkdownBlock(escaped: string): string {
  const out: string[] = []
  const lines = escaped.split(/\r?\n/)
  let i = 0
  let para: string[] = []
  const flushPara = () => {
    if (para.length) {
      out.push(`<p>${para.map(renderInline).join('<br />')}</p>`)
      para = []
    }
  }
  while (i < lines.length) {
    const line = lines[i]
    const fence = FENCE_RE.exec(line)
    if (fence) {
      flushPara()
      const code: string[] = []
      i += 1
      while (i < lines.length && !FENCE_RE.test(lines[i])) {
        code.push(lines[i])
        i += 1
      }
      i += 1
      out.push(`<pre class="md-code"><code>${code.join('\n')}</code></pre>`)
      continue
    }
    const heading = HEADING_RE.exec(line)
    if (heading) {
      flushPara()
      const level = heading[1].length
      out.push(`<h${level}>${renderInline(heading[2])}</h${level}>`)
      i += 1
      continue
    }
    if (HR_RE.test(line)) {
      flushPara()
      out.push('<hr />')
      i += 1
      continue
    }
    const ul = UL_RE.exec(line)
    const ol = OL_RE.exec(line)
    if (ul || ol) {
      flushPara()
      const ordered = Boolean(ol)
      const items: string[] = []
      while (i < lines.length) {
        const m = ordered ? OL_RE.exec(lines[i]) : UL_RE.exec(lines[i])
        if (!m) break
        items.push(`<li>${renderInline(m[1])}</li>`)
        i += 1
      }
      out.push(ordered ? `<ol>${items.join('')}</ol>` : `<ul>${items.join('')}</ul>`)
      continue
    }
    // GFM pipe tables : report-style answers are table-heavy and the lexer
    // used to show them as raw pipe rows. Requires a header row plus a ---
    // separator row; escape-first is preserved, so every emitted tag is
    // generated here (zero v-html injection surface).
    if (isTableStart(lines, i)) {
      flushPara()
      const splitRow = (row: string) => row.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map((c) => c.trim())
      const cells = (row: string) => splitRow(row).map((c) => renderInline(c))
      const aligns = splitRow(lines[i + 1]).map((spec) => {
        const left = spec.startsWith(':')
        const right = spec.endsWith(':')
        if (left && right) return 'center'
        if (right) return 'right'
        return ''
      })
      const alignCls = (idx: number) => (aligns[idx] ? ` class="md-cell--${aligns[idx]}"` : '')
      const head = cells(line)
      i += 2
      const bodyRows: string[] = []
      while (i < lines.length && TABLE_ROW_RE.test(lines[i])) {
        bodyRows.push(`<tr>${cells(lines[i]).map((c, k) => `<td${alignCls(k)}>${c}</td>`).join('')}</tr>`)
        i += 1
      }
      out.push(`<div class="md-table-wrap"><table class="md-table"><thead><tr>${head.map((c, k) => `<th${alignCls(k)}>${c}</th>`).join('')}</tr></thead><tbody>${bodyRows.join('')}</tbody></table></div>`)
      continue
    }
    if (!line.trim()) {
      flushPara()
      i += 1
      continue
    }
    para.push(line)
    i += 1
  }
  flushPara()
  return out.join('\n')
}

/** Bounded FIFO memo of rendered blocks (cap keeps it observable + evictable). */
const RENDER_CACHE_LIMIT = 500
const renderCache = new Map<string, string>()

/** Raw-block HTML with the memo in front. Exported for the component. */
export function renderMarkdownBlock(raw: string): string {
  const escaped = escapeHtml(raw)
  const hit = renderCache.get(escaped)
  if (hit !== undefined) {
    return hit
  }
  const html = renderEscapedMarkdownBlock(escaped)
  if (renderCache.size >= RENDER_CACHE_LIMIT) {
    const oldest = renderCache.keys().next().value
    if (oldest !== undefined) {
      renderCache.delete(oldest)
    }
  }
  renderCache.set(escaped, html)
  return html
}

/** Whole-source convenience path (same result as the block join). */
export function renderMarkdown(src: string): string {
  return splitMarkdownBlocks(src).map(renderMarkdownBlock).join('\n')
}
