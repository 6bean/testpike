/**
 * Page-anchor grounding contract (help-domain + page-title ride-along).
 *
 * When a question is sent from a menu-named page, the context carries the
 * help domain of that page plus its display title so the retrieval side can
 * route the asking page's own help chapters into the prompt. Routes the menu
 * leaf table does not name carry neither key, and noise rules stay intact.
 * The menu table is the single mapping source — the server never keeps its
 * own copy of it.
 */
import { describe, expect, it } from 'vitest'
import { buildPageContext, resolvePageHelpDomain } from '@/composables/chatContextBuilder'
import { allMenuLeaves } from '@/config/menuStructure'

describe('resolvePageHelpDomain', () => {
  it('names the llm-configs page in the model-governance domain', () => {
    expect(resolvePageHelpDomain('/llm-configs')).toBe('E')
  })

  it('honestly returns null for routes no leaf names', () => {
    expect(resolvePageHelpDomain('/case/123/edit')).toBeNull()
    expect(resolvePageHelpDomain('')).toBeNull()
  })

  it('every leaf with a non-blank domain resolves to that domain', () => {
    for (const leaf of allMenuLeaves) {
      if (leaf.helpDomain) {
        expect(resolvePageHelpDomain(leaf.path)).toBe(leaf.helpDomain)
      }
    }
  })
})

describe('buildPageContext anchor pair', () => {
  it('rides helpDomain and a trimmed pageTitle for a menu page', () => {
    const ctx = JSON.parse(
      buildPageContext('/llm-configs', {}, 42, null, '  Llm Governance  '),
    )
    expect(ctx.helpDomain).toBe('E')
    expect(ctx.pageTitle).toBe('Llm Governance')
  })

  it('keeps the old shape for an un-named route (no anchor keys)', () => {
    const raw = buildPageContext('/case/123', { keyword: 'x' }, 42, null, 'Detail Page')
    const ctx = JSON.parse(raw)
    expect(ctx.helpDomain).toBeUndefined()
    // The title is caller-supplied and orthogonal to the domain lookup: an
    // un-named route may still ride a title (it only enriches retrieval
    // text), while the domain key stays absent so the server pools nothing.
    expect(ctx.pageTitle).toBe('Detail Page')
    expect(Object.keys(ctx).sort()).toEqual(['pageTitle', 'projectId', 'route'])
    const bare = buildPageContext('/case/123', { keyword: 'x' }, 42)
    expect(Object.keys(JSON.parse(bare)).sort()).toEqual(['projectId', 'route'])
  })

  it('omits a blank or missing title without omitting the domain', () => {
    const ctx = JSON.parse(buildPageContext('/llm-configs', {}, 42))
    expect(ctx.helpDomain).toBe('E')
    expect(ctx.pageTitle).toBeUndefined()
  })

  it('anchor pair never opens the door to query noise', () => {
    const raw = buildPageContext('/llm-configs', { tab: 'audit', token: 'leak' }, 42, null, 'Title')
    expect(raw).not.toContain('audit')
    expect(raw).not.toContain('leak')
  })
})
