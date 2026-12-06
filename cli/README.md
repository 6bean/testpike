# testPike CLI

Command-line trigger for testPike regression batches, built for CI pipelines. It talks to the
`api` service (`/open/ci/**`) with an API token of scope `ci`, polls a batch until it reaches a
terminal state, and maps that state onto a process exit code so your pipeline gate can fail on
real test failures.

The status badge it prints at the end is the same public SVG endpoint you can embed in your own
README: `GET /open/badge/{badgeToken}.svg` (unauthenticated, 60-second cache, non-enumerable UUID
token).

## Install

Requires Python 3.11 or newer. Install from a checkout of this repository:

```bash
python3 -m venv .venv && source .venv/bin/activate
pip install -e cli/
```

The pip tail and the entry point it registers, from a real run:

```text
Successfully installed testpike-cli-0.2.0

$ testpike --help
usage: testpike [-h] {run,status,report} ...

testPike CI/CD 触发命令行

positional arguments:
  {run,status,report}
    run                触发批次执行
    status             查询批次状态
    report             拉取批次结果报告 JSON（口径=O10）
```

That registers the `testpike` entry point (`cli/pyproject.toml` → `testpike = testpike_cli.cli:main`).

## Before you start

1. **Run the stack.** The CLI calls the `api` service; `api` forwards to `core`. Ports come from
   your install `.env` (`API_PORT`, default `8082`), so point the CLI at whichever host and port
   you actually run.
2. **Create a CI token.** In the testPike console open **API Tokens** (`/api-tokens`), create a
   token and check the **CI trigger (`ci`)** scope. The plaintext is shown once — keep it.
3. **Export it as an environment variable.** The CLI never takes a token on the command line:

```bash
export TESTPIKE_CI_TOKEN=<the plaintext token>
The export itself prints nothing. The contract is enforced by the next call —
without the variable the CLI refuses before any HTTP request:

```text
$ testpike status 1 --base-url http://localhost:8182
未找到 API Token：请设置环境变量 TESTPIKE_CI_TOKEN（G6 控制台创建 scope=ci 的 Token），或用 --token-env 指定变量名。
```
```

   `--token-env <VAR_NAME>` selects a different variable name if your runner keeps it elsewhere.

## Three calls a pipeline makes

### 1. Trigger a run

Start an existing draft batch, or create one from a batch template and start it:

```bash
testpike run --batch <batchId> --base-url http://localhost:8082
testpike run --profile <templateName> --project <projectId> --base-url http://localhost:8082
Both trigger forms, verbatim output from a live stack (exit code `0` each):

```text
$ testpike run --profile nightly-regression-1207021730 --project 1 --env-id 1 --base-url http://localhost:8182
已触发批次 5（状态 2 待执行）

$ testpike run --batch 6 --base-url http://localhost:8182
已触发批次 6（状态 2 待执行）
```
```

Every trigger carries an `Idempotency-Key` header: the CLI generates one unless you pass
`--idempotency-key <key>`. A retried pipeline step that reuses the same key gets the first result
back instead of starting the batch twice.

Runtime overrides that are **not** written back to the stored environment:

| Flag | Body field | Use |
| --- | --- | --- |
| `--env-id` | `envId` | run against a different saved environment |
| `--env-url` | `envOverrides.url` | aim the same batch at a staging URL |
| `--env-account-ref` | `envOverrides.accountRef` | swap the account reference for this run |

### 2. Wait for the terminal state

Add `--watch` to the trigger, or poll a batch you already started:

```bash
testpike run --batch <batchId> --watch --interval 5
testpike status <batchId> --watch --interval 5
Real polling on a batch that is queued but not yet terminal (interval 3):

```text
$ testpike run --batch 7 --env-url http://localhost:59999 --base-url http://localhost:8182 --watch --interval 3
已触发批次 7（状态 2 待执行）
批次 7 状态：2 待执行
批次 7 状态：2 待执行
批次 7 状态：2 待执行
...
```

One line per poll; the process exits on `done (6)`, `partial_failed (7)`,
`cancelled (8)` or `env_unavailable (3)` with the mapped verdict code.
```

`--watch` polls `GET /open/ci/runs/{batchId}` every `--interval` seconds (default 5) and stops when
the batch reaches `done (6)`, `partial_failed (7)`, `cancelled (8)` or `env_unavailable (3)`. Each
poll prints one status line.

### 3. Export the status badge URL

The badge SVG is served from the batch's `badge_token`, a non-enumerable UUID column
(`tp_exec_batch.badge_token`, added by migration `V59`). No endpoint returns it — the runs API and
the report payload carry `batchId`/`status`/`passRate` only — so read it from your own database
once per batch and publish the URL:

```bash
docker exec -i <postgres-container> psql -U <db_user> -d <db_name> -tA \
  -c "select badge_token from tp_exec_batch where id = <batchId>"
```text
$ docker exec -i testpike-postgres psql -U testpike -d testpike_slot1 -tA \
    -c "select badge_token from tp_exec_batch where id = 6"
e2694b6a-2889-4be5-8016-42aa2da0ace4
```

(The container, user and database names above are the values from this demo
stack's `.env` — substitute your own.)

BADGE_URL="http://<your-host>:8082/open/badge/<badgeToken>.svg"
curl -sS -o ci-badge.svg -w 'HTTP %{http_code}\n' "$BADGE_URL"
```text
$ curl -sS -o ci-badge.svg -w 'HTTP %{http_code}\n' \
    "http://localhost:8182/open/badge/e2694b6a-2889-4be5-8016-42aa2da0ace4.svg"
HTTP 200
```

The downloaded file is the SVG itself, with the live batch caption, e.g.
`<svg ... aria-label="待执行 · 暂无终态任务">`.
```

Markdown for your own README:

```markdown
![testPike regression](http://<your-host>:8082/open/badge/<badgeToken>.svg)
```

## CI gate verdict flags

The exit code **is** the gate verdict — no extra flag to enable it. Use it directly in a pipeline
step (`testpike run ... --watch` and the step passes or fails on the real batch outcome).

| Exit code | Meaning | Batch states that produce it |
| --- | --- | --- |
| `0` | pass | `done (6)` with the batch's own pass criteria met |
| `1` | fail | `partial_failed (7)`, `cancelled (8)` |
| `2` | cannot decide | `env_unavailable (3)`, a non-terminal state, a missing token, a rejected request, or an unreachable service |

`report` writes the JSON body (`batchId`, `status`, `statusLabel`, `passRate`, `passRatePhrase`,
`cases`) to stdout or to `--out <file>`, and exits with the same verdict mapping:

```bash
testpike report <batchId> --out build/testpike-report.json
```text
$ testpike report 6 --base-url http://localhost:8182 | head -20
{
  "passRatePhrase": "暂无终态任务",
  "cases": [
    {
      "id": 6,
      "batchId": 6,
      "caseId": 4,
      "caseNo": "TC-SYS-004",
      "title": "cli-manual-demo-case",
      "endType": "web",
      "caseVersion": 1,
      "sortIndex": 0,
      "result": 4,
      "resultLabel": "未执行",
      "manualSkip": 0,
      "flaky": 0
    }
  ],
  "passRate": null,
  "batchId": 6,
...
```

Batch 6 was queued (non-terminal) when this was captured, so the run exited `2`
(cannot decide) — exactly what the verdict table predicts.
```

Batch status values in full: `1` draft, `2` queued, `3` env unavailable, `4` running, `5` paused,
`6` done, `7` partial failed, `8` cancelled.

## GitHub Actions sketch

```yaml
- name: testPike regression gate
  env:
    TESTPIKE_CI_TOKEN: ${{ secrets.TESTPIKE_CI_TOKEN }}
  run: |
    python3 -m venv .venv && . .venv/bin/activate
    pip install -e cli/
    testpike run --profile nightly-regression --project 1 \
      --base-url ${{ vars.TESTPIKE_API }} --watch --interval 10
```

## Troubleshooting

- **`testpike: command not found`** — the virtual environment is not active; rerun
  `source .venv/bin/activate`, or call it as `python -m testpike_cli.cli`.
- **`TESTPIKE_CI_TOKEN` not found** — the token is read from the environment only
  (`--token-env` changes the variable name). Create it on the **API Tokens** page with the
  **CI trigger (`ci`)** scope checked; the plaintext is displayed once at creation.
- **HTTP 403, "no ci scope"** — the token exists but lacks the `ci` scope: edit it on the
  **API Tokens** page and check **CI trigger (`ci`)**, then retry.
- **HTTP 401** — the token was revoked or expired; create a new one on the **API Tokens** page.
- **"返回非 JSON 响应"** — `--base-url` points at the wrong service. It must be the `api` service
  (default port `8082`), not `admin` (`8081`) or `core` (`8083`).
- **Exit code `2` with no report** — check the batch's environment: `env_unavailable (3)` means the
  target environment probe failed, so fix the environment record (or pass `--env-url`) and rerun.
