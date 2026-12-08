# -*- coding: utf-8 -*-
"""Single-source fixtures for the mock-space E2E journeys (R40).

Consumers: the stub fault drawer spec and the stub edit/delete spec. The
workbench deep link and the project factory were copied verbatim between
them; keeping one source stops the two journeys from drifting when the
route shape or the create envelope changes.
"""

from conftest import BASE_URL

SPACES_URL = f"{BASE_URL}/#/mock/spaces"


def workbench_url(sid, pid, tab="docs"):
    """Space workbench deep link; the docs screen rides the workbench tab."""
    return f"{SPACES_URL}/{sid}?projectId={pid}&tab={tab}"


def create_project(api, name, code):
    """Create a project through the admin API and return its id payload."""
    r = api.post("/projects", json={"name": name, "code": code})
    assert r.status_code == 200 and r.json().get("code") == "0", f"project create failed: {r.text[:300]}"
    return r.json()["data"]


def mk_space(api, pid, name, key):
    """Create a mock space owned by the project and return its id payload."""
    r = api.post("/mock/spaces", json={"projectId": pid, "name": name, "spaceKey": key})
    assert r.status_code == 200 and r.json().get("code") == "0", f"space create failed: {r.text[:300]}"
    return r.json()["data"]


def publish_space(api, space_id, version=0):
    """Transition a space to the published state through the status door."""
    r = api.post(
        f"/mock/spaces/{space_id}/transition",
        json={"targetStatus": 1, "expectedVersion": version},
    )
    assert r.status_code == 200 and r.json().get("code") == "0", f"publish failed: {r.text[:300]}"
