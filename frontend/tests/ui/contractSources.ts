// Shared source-reading helper for static wiring-contract tests: contract
// files assert against component sources without repeating the reader block.
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, resolve } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))

export function readSource(rel: string): string {
  return readFileSync(resolve(here, rel), 'utf8')
}
