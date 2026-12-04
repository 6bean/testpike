import { vi } from 'vitest'

/**
 * The standard shape of the mock for `@/api/request` used by the tail/stream
 * specs. The locale-propagation batch put `localeStampedHeaders` into the
 * request module graph (taskEvents and aiChat reference it by name at import
 * time), and if the factory in browser mode lacks that named export, test
 * collection hard-fails completely (pre-existing red, cleared 11-30,
 * demonstrated to be identical against the clean-tree worktree probe). Specs
 * that own their own set of vi.fn records pass them as overrides, so the
 * identity the assertions reference is preserved, and specs with no records
 * get the plain defaults: the stub shape is written exactly once (R40).
 */
/** One-line spread form for specs whose factory shape is their own. */
export const localeStampedHeadersMock = {
  localeStampedHeaders: (extra: Record<string, string> = {}): Record<string, string> => ({ ...extra }),
}

export function requestModuleMock(overrides: Record<string, unknown> = {}) {
  return {
    ...localeStampedHeadersMock,
    getToken: () => 'test-token',
    request: vi.fn(),
    ensureFreshAccessToken: vi.fn(async () => 'test-token'),
    renewAccessTokenOnce: vi.fn(async () => false),
    ...overrides,
  }
}

/** Standard `@/api/config` stub: answers with no governance rows, so the
 *  hot knobs keep their factory defaults. */
export const emptyConfigModuleMock = () => ({ listConfigs: vi.fn(async () => [] as unknown[]) })

/** Standard `@/stores/auth` stub: permission gates stay open. */
export const openPermAuthModuleMock = () => ({ useAuthStore: () => ({ hasPerm: () => true }) })
