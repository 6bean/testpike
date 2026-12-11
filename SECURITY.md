# Security Policy

testPike is a self-hosted test-automation platform: it executes user
scripts in browsers, stores credentials for target systems, and calls LLM
APIs. We take its security posture seriously.

## Reporting a vulnerability

**Please do not report security vulnerabilities through public GitHub
issues.**

Report them privately via GitHub's
[security advisory](https://docs.github.com/en/code-security/security-advisories)
flow against this repository, or by the contact route named in the README.

Include, when possible:

- affected version or commit (`git rev-parse HEAD`)
- deployment mode (single node, cluster slot, Docker Compose, bare metal)
- step-by-step reproduction or a proof-of-concept patch
- impact assessment (which trust boundary is crossed)

We aim to acknowledge within 5 business days and to ship a fix or a
mitigation advisory within 30 days for high-severity issues.

## Always private (never post publicly)

- real credentials, tokens, or API keys (yours or anyone's)
- logs or screenshots containing production data
- database dumps

## If a credential reaches the repository

A pushed key is a disclosed key: assume it is already copied. The order of
operations matters more than the cleanup itself.

1. **Revoke and rotate first.** Invalidate the key at the provider before
   touching the repository. Nothing else about the incident is settled until
   the leaked value is worthless.
2. **Say so privately.** Open a security advisory against this repository and
   name the key type, the file and the commit, so maintainers can confirm the
   blast radius and decide whether history has to be rewritten.
3. **Remove it from the tree.** Replace the literal with an environment
   variable or a test fixture assembled at run time, and land that fix on
   `main` in its own commit.
4. **Resolve the alert** in the repository Security tab with the remark that
   the credential was revoked, or that it was a false positive. An alert left
   open teaches everyone to ignore the next one.
5. **Close the path it used.** Add the pattern to `tools/secret_scan_gate.py`
   if the gate missed it, and record the incident in the security advisory.

The repository runs `tools/secret_scan_gate.py` in CI and, once installed,
in the `pre-commit` hook: provider formats (OpenAI, Anthropic, GitHub, AWS,
Slack, Google, Stripe, Aliyun, Volcengine, Hugging Face, npm, GitLab, Tencent
WeChat app ids, private key blocks, chat webhooks, JWTs) plus credential-shaped
assignments in configuration files. Run it over the whole history with
`python3 tools/secret_scan_gate.py --all-history` before a release.

## Supported versions

| Version | Supported          |
| ------- | ------------------ |
| latest  | :white_check_mark: |
| older   | best effort        |

## Notes for operators

- Rotate `SSO_JWT_SECRET`, `ADMIN_INIT_PASSWORD`, `CONFIG_AES_KEY` and the
  storage signing secret immediately after installation — the shipped
  defaults in `.env.example` are development-only values.
- AI write operations always land as drafts behind a one-click human
  confirmation gate; do not automate that confirmation in shared
  environments.
- The credential vault stores target-system secrets encrypted at rest with
  the configured AES key; protect your `.env`.
