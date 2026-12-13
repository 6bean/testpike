"""SE-3 acceptance: the perf compare picker and the golden shortcut read on the server.

The run history of one scenario grows with every launch. The report used to haul
the whole list and pick the golden baseline out of that same haul, so a run that
fell outside the fetched window was unreachable — on both doors of the same
block. This journey seeds 52 finished runs (one of them the golden baseline,
placed far outside any newest window) and proves in a real browser:

  * the compare picker opens on a bounded window, the oldest run is absent;
  * typing its id reaches it, and the picked label survives the next keyword;
  * the golden shortcut still finds the golden run although it sits behind 51
    newer runs (the mark-narrowed single read).
"""
import json

import pytest
from playwright.sync_api import expect

from conftest import BASE_URL, assert_no_errors, assert_no_browser_issues, sql_query
from conftest import fill_after_mount

pytestmark = pytest.mark.timeout(900)

PLAIN_COUNT = 51
WINDOW = 50


def _ok(resp, what):
    assert resp.status_code == 200, f"{what} HTTP {resp.status_code}: {resp.text[:200]}"
    body = resp.json()
    assert body.get("code") == "0", f"{what} business failure: {body.get('msg')}"
    return body["data"]


def _mk_project(api, uniq: str) -> int:
    data = _ok(api.post("/projects", json={
        "name": f"SE3对比项目{uniq}", "code": f"CMP{uniq[:5].upper()}"}), "create project")
    return data["id"] if isinstance(data, dict) else data


def _mk_env(api, pid: int, uniq: str) -> int:
    data = _ok(api.post(f"/projects/{pid}/envs", json={
        "name": f"SE3对比环境{uniq}", "envType": 2,
        "baseUrl": "http://localhost:8083"}), "create env")
    return data["id"] if isinstance(data, dict) else data


def _mk_scenario(api, pid: int, env_id: int, uniq: str) -> int:
    data = _ok(api.post(f"/perf/scenarios?projectId={pid}", json={
        "projectId": pid, "name": f"SE3对比场景{uniq}", "envId": env_id,
        "pressureModel": "CONSTANT_RPS",
        "pressureConfig": {"targetRps": 5, "durationSeconds": 30},
        "loginStrategy": "PER_VUSER", "driverLimit": None,
        "steps": [{"action": "http.request", "method": "GET",
                   "url": "http://localhost:8083/actuator/health"}],
        "slaJson": None}), "create scenario")
    return data["id"] if isinstance(data, dict) else data


def _seed_runs(pid: int, sid: int, uniq: str) -> tuple[int, list[int]]:
    """One golden run first (the oldest row), then PLAIN_COUNT finished runs.

    Ids follow insertion order, so the golden row and the oldest plain row both
    sit outside the newest WINDOW that the door reads on open.
    """
    snap = {"name": f"SE3对比场景{uniq}", "pressureModel": "CONSTANT_RPS",
            "pressureConfig": "{\"targetRps\":5,\"durationSeconds\":30}"}
    snap_txt = json.dumps(snap, ensure_ascii=False).replace("'", "''")
    golden_raw = sql_query(
        "INSERT INTO tp_perf_run (scenario_id, project_id, status, pressure_snapshot, mark, "
        f"started_at, finished_at) VALUES ({sid}, {pid}, 4, '{snap_txt}'::jsonb, 'GOLDEN', "
        "now() - interval '600 minutes', now() - interval '590 minutes') RETURNING id"
    )
    # psql -tAc prints the returned ids plus a trailing "INSERT 0 N" status line
    golden_id = int(next(line for line in golden_raw.splitlines() if line.strip().isdigit()))
    values = []
    for k in range(PLAIN_COUNT):
        values.append(
            f"({sid}, {pid}, 4, '{snap_txt}'::jsonb, NULL, "
            f"now() - interval '{500 - k} minutes', now() - interval '{490 - k} minutes')"
        )
    raw = sql_query(
        "INSERT INTO tp_perf_run (scenario_id, project_id, status, pressure_snapshot, mark, "
        "started_at, finished_at) VALUES " + ",".join(values) + " RETURNING id"
    )
    plain_ids = [int(line) for line in raw.splitlines() if line.strip().isdigit()]
    assert len(plain_ids) == PLAIN_COUNT, "fixture seeding lost rows"
    return golden_id, plain_ids


def _open_compare_options(page):
    select = page.locator('[data-test="perf-compare-select"]')
    select.click()
    input_box = select.locator("input").first
    expect(input_box).to_be_visible(timeout=8000)
    dropdown = page.locator(".el-select-dropdown:visible").first
    return select, input_box, dropdown


def test_perf_compare_picker_and_golden_shortcut_read_on_the_server(
    logged_in, collectors, api_client, uniq
):
    page = logged_in
    pid = _mk_project(api_client, uniq)
    env_id = _mk_env(api_client, pid, uniq)
    sid = _mk_scenario(api_client, pid, env_id, uniq)
    golden_id, plain_ids = _seed_runs(pid, sid, uniq)
    oldest_plain = plain_ids[0]
    newest_run = plain_ids[-1]
    other_plain = plain_ids[-2]

    try:
        # warm the route once so its lazy chunk is compiled (P16)
        page.goto(f"{BASE_URL}/#/perf/run/{newest_run}?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="perf-report"]')).to_be_visible(timeout=60000)
        # a reload after the warm visit is the measured pass
        page.goto(f"{BASE_URL}/#/perf/run/{newest_run}?projectId={pid}", wait_until="domcontentloaded")
        expect(page.locator('[data-test="perf-report"]')).to_be_visible(timeout=30000)

        select, input_box, dropdown = _open_compare_options(page)
        # the open-time window is capped at WINDOW rows; the run being reported
        # is filtered out of the list, so it holds WINDOW - 1 options
        expect(dropdown.locator(".el-select-dropdown__item")).to_have_count(WINDOW - 1, timeout=15000)
        expect(dropdown).not_to_contain_text(f"#{oldest_plain}")

        fill_after_mount(input_box, str(oldest_plain))
        expect(dropdown).to_contain_text(f"#{oldest_plain}", timeout=15000)
        dropdown.locator(".el-select-dropdown__item").filter(has_text=f"#{oldest_plain}").first.click()
        # the picked row must actually bind: the comparison names it as side B
        page.locator('[data-test="perf-compare-btn"]').click()
        expect(page.locator(".perf-report__cmp-head")).to_contain_text(
            f"B #{oldest_plain}", timeout=15000)

        # a narrowed page never drops what the user already picked
        page.keyboard.press("Escape")
        select, input_box, dropdown = _open_compare_options(page)
        input_box.fill(str(other_plain))
        expect(dropdown).to_contain_text(f"#{other_plain}", timeout=15000)
        expect(dropdown).to_contain_text(f"#{oldest_plain}", timeout=8000)

        # the golden shortcut reaches a baseline that sits behind 51 newer runs
        page.locator('[data-test="perf-compare-golden"]').click()
        expect(page.locator(".perf-report__cmp-head")).to_contain_text(
            f"B #{golden_id}", timeout=15000)

        assert_no_errors(collectors, "perf compare picker server search")
        assert_no_browser_issues(collectors.get("browser_issues", []),
                                 "perf compare picker server search")
    finally:
        api_client.delete(f"/projects/{pid}/purge?force=true")
