# -*- coding: utf-8 -*-
"""Embedded workbench tab must never borrow another space's routing handle.

Defect report 2026-12-08: on the workbench of the "test" space (route id
6744) the URL still carried ?spaceId=4849 from the retired standalone docs
page. The rule rows loaded from the host space, but the access-URL column
resolved its space through the stale query pick, so the screen composed
/mocks/pr/vv — a handle belonging to a different space — and the copy-curl
example pointed at the wrong endpoint.

Spectrum pinned here (host space + one stale query space + one rule each):
  1. every rendered access URL uses the HOST space key, never the
     query-carried space's key (and rides the config serving root);
  2. the stale rule of the other space is not listed inside the host tab;
  3. the URL query self-reconciles onto the host id (reload keeps context).
"""

import re
from playwright.sync_api import expect

from conftest import BASE_URL, MOUNT_BUDGET_MS, assert_no_errors, sql_query
from mock_space_kit import create_project, mk_space, publish_space
from test_t359b_mock_docs import _land_twice


def _mk_stub(api, space_id, name, path):
    r = api.post(f"/mock/spaces/{space_id}/stubs", json={
        "name": name, "method": "GET", "pathMatchType": "exact", "pathPattern": path,
        "responseJson": '{"status":200,"body":"ok"}',
    })
    assert r.status_code == 200 and r.json().get("code") == "0", f"stub create failed: {r.text[:300]}"
    return r.json()["data"]


def test_mock_workbench_embedded_url_follows_host_space(logged_in, collectors, api_client, uniq):
    page = logged_in
    pid = create_project(api_client, f"EmbedURL {uniq}", f"eu{uniq}")
    host_id = mk_space(api_client, pid, f"host-{uniq}", f"hst{uniq}")
    stale_id = mk_space(api_client, pid, f"stale-{uniq}", f"stal{uniq}")
    publish_space(api_client, host_id, 0)
    publish_space(api_client, stale_id, 0)
    _mk_stub(api_client, host_id, f"r-hst-{uniq}", f"/hst{uniq}")
    _mk_stub(api_client, stale_id, f"r-stal-{uniq}", f"/stal{uniq}")

    # The serving root is configuration-driven: read the same supply the page
    # reads so the assertion follows config, never a frozen host.
    serving = api_client.get("/mock/serving-url").json()["data"]
    serving_root = f"{serving['publicBaseUrl']}{serving['trafficBasePath']}"

    # Reported shape: route param = host, query spaceId = another space.
    url = f"{BASE_URL}/#/mock/spaces/{host_id}?projectId={pid}&spaceId={stale_id}"
    try:
        _land_twice(
            page, url,
            lambda to: expect(page.locator('[data-test="mock-docs-card-url"]').first).to_be_visible(timeout=to),
        )
        urls = page.locator('[data-test="mock-docs-card-url"]').all_inner_texts()
        assert urls, "no access URL rendered on the host tab"
        for u in urls:
            assert u.startswith(serving_root), f"access URL off the serving root: {u}"
            assert f"/mocks/hst{uniq}/" in u, f"embedded tab lost the host handle: {u}"
            assert f"/mocks/stal{uniq}/" not in u, f"tab borrowed the stale query handle: {u}"

        body = page.locator("body").inner_text()
        assert f"/stal{uniq}" not in body, "host tab leaked the foreign space's rule"

        page.wait_for_timeout(1500)
        assert re.search(rf"spaceId={host_id}(?:&|$)", page.url), \
            f"stale query not reconciled: {page.url}"
    finally:
        sql_query(f"DELETE FROM tp_mock_stub WHERE space_id IN ({host_id}, {stale_id})")
        sql_query(f"DELETE FROM tp_mock_space WHERE id IN ({host_id}, {stale_id})")
        api_client.delete(f"/projects/{pid}/purge")
        assert_no_errors(collectors, "mock-workbench-embedded-url")
