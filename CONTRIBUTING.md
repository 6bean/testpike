# Contributing to testPike

Thanks for your interest in improving testPike! This document is the short
version; the code of conduct applies to all interactions.

## Before you start

- For bugs and features, open an issue first so we can align on scope.
  Security issues should follow [SECURITY.md](SECURITY.md) instead of a
  public issue.
- For large changes (new services, schema migrations, public API shape),
  open a draft PR early and describe the design in words before code.

## Development environment

The fastest path is the guided installer: see `INSTALL.md` (English) or
`README.md` for the one-command Docker Compose stack. Requirements:
Java 21, Maven (wrapper included), Node 20+, Python 3.11+, PostgreSQL 15+,
Redis, and Docker for the executor stack.

## Where to start

Pick an issue labelled [`good first issue`](https://github.com/6bean/testpike/labels/good%20first%20issue).
Three kinds of work need no deep tour of the codebase, and they are the ones most often
merged within a day:

- **Docs** — a wrong command, a missing step, or a section the Chinese copy lacks
  (`README.zh-CN.md`, `INSTALL.zh-CN.md`). One file, checked by reading it.
- **i18n** — a missing label, a sentence still in English in `frontend/`, a character that
  breaks a layout. Say which screen and which locale.
- **Tests** — a branch nothing covers yet. Open the class, look for the `catch` or the early
  return with no test, and write the one that would fail if it were deleted.

Run one module instead of the whole reactor. A fresh clone needs the shared module in the
local repository first, or the module build stops with
`Could not find artifact com.sixbean.testpike:testpike-common`:

    ./mvnw -pl common install -DskipTests
    ./mvnw -pl core test
    ./mvnw -pl mock-server test

`core` is the domain, `mock-server` the smallest module that exercises HTTP. Once `common`
is installed, the last two lines run on their own.

A pull request needs the **CI** workflow green: it runs the same Maven build, the frontend
checks and the style rules listed under [Ground rules](#ground-rules-the-ci-enforces).
The workflow file is [`.github/workflows/ci.yml`](.github/workflows/ci.yml); open the
failed job's log before asking for a review.

## Ground rules the CI enforces

- **Language**: source comments, commit messages and identifiers are in
  English. Product UI text lives in `frontend/src/utils/locales/`.
- **Commits**: Conventional Commits, `type(scope): capability` form,
  e.g. `feat(judge): add historical run list door`.
- **No secrets, no internal identifiers**: personal paths, private
  hostnames and credentials must not appear in tracked files.
  `python3 tools/scrub_check.py` verifies the identity half and
  `python3 tools/secret_scan_gate.py` verifies the credential half (provider
  key formats plus credential-shaped assignments in configuration files).
  A test that needs credential-shaped input composes it from fragments at run
  time; a literal key in a test is still a key.
- **No duplication**: identical logic blocks beyond the stock ledger fail
  `tools/code_duplication_gate.py`; extract a shared component instead.
- **Comment hygiene**: `python3 tools/comment_hygiene.py check --tokens`
  must stay green.
- **Tests**: every behavior change ships with a test. Silent fallbacks
  that hide failures are treated as defects: fail loudly, degrade with an
  explicit on-screen message.

## Pull requests

1. Branch from `main`; keep one logical change per PR.
2. Run the public gates before requesting review:
   `python3 tools/scrub_check.py && python3 tools/comment_hygiene.py check --tokens && python3 tools/term_lint.py`
   `python3 tools/secret_scan_gate.py --selftest && python3 tools/secret_scan_gate.py`
   (the same set the CI static-gates job runs).
3. For frontend changes, run `npm run type-check && npm run test:unit`
   inside `frontend/`, and exercise the real page where practical.
4. CI must be green; maintainers merge with a linear history (squash or
   rebase), never a merge commit.

## Releases

The versioning policy is documented in the README "Versioning" section (single
source). Working rules for contributors: do not bump version numbers in pull
requests - release managers cut tags; every PR merges toward the next minor
(feature) or patch (fix) release, and a release only happens on a fully-green
CI snapshot.

Maintainer procedure: the release manager builds the sanitized public
snapshot from the internal tree, publishes it as a pull request, waits for the
required checks, merges it with a linear history and only then tags the merged
commit and writes the release notes. A red gate or a red check stops the cut
before any ref moves, and only semver tags reach the public remote.

What the default branch enforces: a pull request with green status checks and
a linear history, no force pushes, no deletions, and immutable `v*` tags.
`.github/CODEOWNERS` requests review from the maintainer but does not gate the
merge, so a single maintainer can still merge their own pull request.

## Reporting bugs

Include: version or commit, steps, expected vs actual, and browser/service
logs (redact tokens). Screenshots welcome.
