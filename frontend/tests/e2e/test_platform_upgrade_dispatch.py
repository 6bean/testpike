"""E2E for the platform upgrade dispatch tab (acceptance spectrum).

Real chain, no mocks: admin dispatch -> core enqueue (in-flight join dedup) ->
the actual installkit service-agent redeems the enroll token over the /internal
channel, claims the command, reads the version anchor and lands the
ALREADY_TARGET no-op receipt -> the browser watches it all without a manual
refresh (R62 auto-follow) and shows the idempotent terminal receipt (R72-6).

Spectrum:
1. entry: upgrade center -> platform tab renders the version-anchor band;
2. dispatch: one-click with the write-gate confirm -> success toast -> status
   band shows a live state with the "auto updating" badge;
3. repeated dispatch while live: core's in-flight join answers with the same
   command row, the ledger holds exactly one row;
4. terminal idempotent receipt: after the agent lands ALREADY_TARGET the UI
   settles on "already at this version, nothing re-ran" and the tail stays
   empty (no pipeline step was executed);
5. repeat-after-terminal: a fresh dispatch for the same version passes the
   anchor again and leaves migration ledger / config row counts unchanged
   (repeated upgrades of one version = zero impact);
6. teardown: fixture rows (token/commands/manifest) removed, residue re-count
   zero; API/console/Issues panels clean (assert_no_errors).
"""
import json
import os
import shutil
import subprocess
import sys
import time
import uuid

import httpx
import pytest
from conftest import (
    ADMIN_PASSWORD,
    API_BASE,
    BASE_URL,
    api_login,
    assert_no_errors,
    click_after_mount,
    open_journey_leaf,
    slot_port_offset,
    sql_query,
)
from conftest import MOUNT_BUDGET_MS
from playwright.sync_api import expect

pytestmark = pytest.mark.timeout(420)

TREE = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
INTERNAL_BASE = f"http://localhost:{8082 + slot_port_offset()}"


def _head_sha():
    out = subprocess.run(["git", "-C", TREE, "rev-parse", "HEAD"],
                         check=True, capture_output=True, text=True)
    return out.stdout.strip()


def _live_command_id(token_id):
    return sql_query("SELECT max(id) FROM tp_cluster_command "
                     "WHERE command_type='platform-upgrade' "
                     f"AND target_type='enroll-token' AND target_id={token_id}")


def _wait_until(fn, timeout_s, desc):
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        if fn():
            return
        time.sleep(2)
    pytest.fail(f"timed out waiting for: {desc}")


def test_platform_upgrade_dispatch_flow(page, collectors):
    sha = _head_sha()
    assert len(sha) == 40, f"unexpected HEAD sha: {sha}"
    uid = uuid.uuid4().hex[:8]
    remark = f"e2e-xe-{uid}"
    state_dir = os.path.join(os.environ.get("TMPDIR", "/tmp"), f"xe-agent-{uid}")
    os.makedirs(state_dir, exist_ok=True)

    token = api_login("admin", ADMIN_PASSWORD)
    h = {"Authorization": f"Bearer {token}"}
    admin = httpx.Client(base_url=API_BASE, timeout=30, headers=h)
    agent_proc = None
    agent_log = None
    token_id = None
    try:
        # -- 0. fixture: one enroll token + a release manifest pinned to the
        #      agent's own checkout commit (anchor-first no-op target) --
        issued = admin.post("/cluster/enroll-tokens",
                            json={"role": "platform", "maxUses": 1,
                                  "remark": remark}).json()
        assert str(issued.get("code")) == "0", f"token issue failed: {issued}"
        enroll_plain = issued["data"]["token"]
        token_id = int(issued["data"]["id"])
        matrix = [{"component": "admin", "support": ">=0.1", "pinned": sha}]
        artifacts = [{"component_family": "admin",
                      "url": f"https://github.com/testpike/admin-{sha}.jar",
                      "sha256": "1" * 64, "size": 1}]
        reg = admin.post("/cluster/release-manifests", json={
            "version": sha,
            "componentMatrixJson": json.dumps(matrix),
            "breakingChangesJson": "[]",
            "source": "manual",
            "artifactsJson": json.dumps(artifacts)}).json()
        assert str(reg.get("code")) == "0", f"manifest register failed: {reg}"

        # -- 1. redeem through the real install enrollment channel (the same
        #      enroll_client.py the installer runs), then boot the real
        #      service-agent that claims commands with the bound fingerprint --
        enr = subprocess.run(
            [sys.executable, os.path.join(TREE, "installkit", "enroll_client.py"),
             "enroll", "--base-url", INTERNAL_BASE, "--token", enroll_plain],
            capture_output=True, text=True, timeout=30)
        assert enr.returncode == 0, f"enrollment failed: {enr.stdout} {enr.stderr}"
        _wait_until(
            lambda: any(r["id"] == token_id and r["status"] == 1 and r.get("boundFingerprint")
                        for r in admin.get("/cluster/enroll-tokens").json()["data"]),
            30, "token redemption over /internal/cluster/enroll (status=1 + bound fingerprint)")
        # The service-agent is started only after the in-flight-join checks:
        # an agent that claims instantly would race the live-badge assertions
        # (the terminal state would land before the ledger could be counted).
        agent_env = {**os.environ, "SERVICE_AGENT_TOKEN": enroll_plain,
                     "SERVICE_AGENT_BASE_URL": INTERNAL_BASE}

        # -- 2. UI entry + anchor band --
        page.goto(f"{BASE_URL}/#/login", wait_until="domcontentloaded")
        page.evaluate(
            "(t) => { localStorage.setItem('tp_access_token', t);"
            " localStorage.setItem('tp_onboarding_dismissed','1'); }", token)
        # reload so the SPA boots the authenticated shell (wave precedent),
        # then navigate from the mounted menu
        page.goto(f"{BASE_URL}/#/dashboard", wait_until="domcontentloaded")
        expect(page.locator('[data-test="my-project-table"]').first).to_be_visible(timeout=15000)
        open_journey_leaf(page, "menu-upgrade-center", "system")
        click_after_mount(page.locator('[data-test="upgrade-tabs"] #tab-platform'))
        expect(page.locator('[data-test="upgrade-platform-pane"]')).to_be_visible(timeout=15000)
        expect(page.locator('[data-test="upgrade-platform-anchor"]')).to_be_visible(timeout=MOUNT_BUDGET_MS)

        # -- 3. pick host + the agent's own commit, dispatch through the gate --
        page.locator('[data-test="upgrade-platform-host"]').click()
        page.locator(f'.el-select-dropdown:visible .el-select-dropdown__item:has-text("{remark}")').first.click()
        page.locator('[data-test="upgrade-platform-version"]').click()
        page.locator(f'.el-select-dropdown:visible .el-select-dropdown__item:has-text("{sha}")').first.click()
        page.locator('[data-test="upgrade-platform-dispatch"]').click()
        box = page.locator(".el-message-box")
        expect(box).to_be_visible(timeout=8000)
        assert "确认发起平台升级" in box.inner_text(), \
            f"write-gate confirm copy drifted: {box.inner_text()[:120]}"
        box.locator('button:has-text("确认发起")').click()
        expect(page.locator(".el-message--success").first).to_contain_text("已下发", timeout=MOUNT_BUDGET_MS)  # no-cjk-keep: rendered Chinese UI text is the assertion target

        band = page.locator('[data-test="upgrade-platform-status-band"]')
        expect(band.first).to_be_visible(timeout=MOUNT_BUDGET_MS)
        _wait_until(lambda: any(s in band.inner_text()
                                for s in ("待领取", "已领取", "执行中")),
                    20, "live status band")
        assert page.locator('[data-test="upgrade-platform-live-note"]').count() > 0, \
            "R62 in-progress badge missing on a live dispatch"

        # dispatch again while live = core in-flight join, never a second run
        second = admin.post("/cluster/commands/platform-upgrade",
                            json={"targetTokenId": token_id, "targetVersion": sha}).json()
        assert str(second.get("code")) == "0", f"repeat dispatch failed: {second}"
        first_id = _live_command_id(token_id)
        assert first_id != "" and int(second["data"]["id"]) == int(first_id), \
            "repeated dispatch must join the live command row (R72 repeated-click rule)"
        assert sql_query("SELECT count(*) FROM tp_cluster_command "
                         "WHERE command_type='platform-upgrade' "
                         f"AND target_type='enroll-token' AND target_id={token_id}") == "1", \
            "in-flight join leaked a second command row"

        # -- 4. boot the real service-agent now: it claims, reads the version
        #      anchor and lands the ALREADY_TARGET no-op receipt --
        agent_log = open(os.path.join(state_dir, "agent.log"), "w")
        agent_proc = subprocess.Popen(
            [sys.executable, os.path.join(TREE, "installkit", "service_agent.py"),
             "--base-url", INTERNAL_BASE, "--token", enroll_plain,
             "--root", TREE, "--state-dir", state_dir, "--interval", "5",
             "run"],
            env=agent_env, stdout=agent_log, stderr=subprocess.STDOUT)

        # -- terminal receipt arrives without a manual refresh --
        _wait_until(
            lambda: page.locator('[data-test="upgrade-platform-receipt"]').count() > 0
            and "主机已是该版本" in page.locator('[data-test="upgrade-platform-receipt"]').inner_text(),
            150, "ALREADY_TARGET idempotent receipt on screen")
        assert page.locator('[data-test="upgrade-platform-tail"]').count() == 0, \
            "anchor-first no-op must not execute pipeline steps (zero frames)"

        # -- 5. repeat-after-terminal: new command row, zero data impact --
        ledger_before = sql_query("SELECT count(*) FROM tp_migration_ledger")
        config_before = sql_query("SELECT count(*) FROM tp_sys_config")
        third = admin.post("/cluster/commands/platform-upgrade",
                           json={"targetTokenId": token_id, "targetVersion": sha}).json()
        assert str(third.get("code")) == "0"
        third_id = int(third["data"]["id"])
        assert third_id != int(first_id), "terminal command must not block a fresh deliberate run"
        _wait_until(lambda: sql_query(
            f"SELECT status FROM tp_cluster_command WHERE id={third_id}") == "3",
            150, "second no-op command reaching the terminal state")
        detail = sql_query(f"SELECT result_detail FROM tp_cluster_command WHERE id={third_id}")
        assert "ALREADY_TARGET" in detail, f"receipt lost the anchor verdict: {detail}"
        assert sql_query("SELECT count(*) FROM tp_migration_ledger") == ledger_before, \
            "repeat upgrade touched the migration ledger"
        assert sql_query("SELECT count(*) FROM tp_sys_config") == config_before, \
            "repeat upgrade touched the config table"

        assert_no_errors(collectors, "platform upgrade dispatch E2E")
    finally:
        if agent_proc is not None:
            agent_proc.terminate()
            try:
                agent_proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                agent_proc.kill()
        if agent_log is not None:
            agent_log.close()
        # Keep the agent's own transcript: the state dir is removed below, and a
        # missing receipt can only be triaged from what the agent logged.
        keep = os.path.join(os.path.dirname(__file__), "artifacts", "upgrade-agent", uid)
        os.makedirs(keep, exist_ok=True)
        src_log = os.path.join(state_dir, "agent.log")
        if os.path.exists(src_log):
            shutil.copyfile(src_log, os.path.join(keep, "agent.log"))
        if token_id is not None:
            sql_query(f"DELETE FROM tp_cluster_command WHERE target_type='enroll-token' "
                      f"AND target_id={token_id}")
            sql_query(f"DELETE FROM tp_cluster_enroll_token WHERE id={token_id}")
        sql_query(f"DELETE FROM tp_release_manifest WHERE version='{sha}'")
        subprocess.run(["rm", "-rf", state_dir], check=False)
        residue = (
            sql_query(f"SELECT count(*) FROM tp_cluster_enroll_token WHERE id={token_id}")
            if token_id is not None else "0",
            sql_query(f"SELECT count(*) FROM tp_release_manifest WHERE version='{sha}'"),
        )
        assert residue == ("0", "0"), f"fixture residue: {residue}"
