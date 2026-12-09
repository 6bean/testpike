#!/usr/bin/env python3
"""Idempotent rebuild of the resident mock fixture space for the traffic plane.

The inspector E2E doors (test_t366e3c / test_t362c / test_t362d and the L3
read-door scripts) all read one shared resident fixture space,
space_key='ivo-1dc2693b-e'. E2E cleanups periodically delete the throwaway
projects that originally hosted it, which orphans and eventually loses the
row; this tool rebuilds the fixture through the real doors:

1. read side: SELECT the space row straight from PG (cheap existence check),
2. write side: admin:8081 /api/v1/auth/login -> POST /api/v1/projects (a
   dedicated tooling project, reused when present) -> POST
   /api/v1/mock/spaces with the explicit space key -> transition to
   published. No raw INSERT: the create channel owns uniqueness, defaults and
   the version column (same posture as l3-hit-ledger-mq).

Exit 0 with the RESIDENT_FIXTURE_OK anchor line when the row exists in the
published state; exit 1 (RESIDENT_FIXTURE_FAIL + reason) otherwise.
"""
import os
import sys

import httpx
import psycopg2

import pathlib as _bootstrap_pathlib, sys as _bootstrap_sys
_bootstrap_sys.path.insert(0, str(_bootstrap_pathlib.Path(__file__).resolve().parents[2] / "scripts"))
from db_target import require_db_url, bootstrap_env
from _l3_config import base_url  # noqa: E402  install-context single source

bootstrap_env(cwd=str(_bootstrap_pathlib.Path(__file__).resolve().parents[2]))   # .env + this chain's slot env, then assert the wiring

ADMIN = base_url("TP_ADMIN_BASE", "ADMIN_PORT", "8081")
SPACE_KEY = os.environ.get("TP_RESIDENT_SPACE_KEY", "ivo-1dc2693b-e")
PROJ_NAME = "Traffic plane resident fixture"
PROJ_CODE = "mockresfix"
USER = "admin"
PWD = os.environ.get("ADMIN_INIT_PASSWORD", "Admin@123")


def db():
    return psycopg2.connect(host=os.environ.get("DB_HOST", "127.0.0.1"),
                            port=int(os.environ.get("DB_PORT", "15432")),
                            user=os.environ["DB_USERNAME"],
                            password=os.environ["DB_PASSWORD"],
                            dbname=os.environ.get("DB_NAME", "testpike"))


def main() -> int:
    conn = db()
    conn.autocommit = True
    cur = conn.cursor()
    cur.execute("SELECT id, project_id, status FROM tp_mock_space WHERE space_key=%s",
                (SPACE_KEY,))
    row = cur.fetchone()
    if row:
        space_id, project_id, status = int(row[0]), int(row[1]), int(row[2])
        if status == 1:
            print(f"RESIDENT_FIXTURE_OK space_id={space_id} project_id={project_id} "
                  f"action=already-published")
            return 0
        action = "re-publish"
    else:
        action = "rebuild"

    with httpx.Client(base_url=ADMIN, timeout=15) as c:
        tok = c.post("/api/v1/auth/login", json={"username": USER, "password": PWD})
        if tok.status_code != 200:
            print(f"RESIDENT_FIXTURE_FAIL login refused: {tok.status_code} {tok.text[:120]}")
            return 1
        token = tok.json()["data"]["accessToken"] or tok.json()["data"].get("access_token")
        h = {"Authorization": f"Bearer {token}"}

        # Reuse the dedicated tooling project when it survived, else create it.
        cur.execute("SELECT id FROM tp_project WHERE code=%s", (PROJ_CODE,))
        prow = cur.fetchone()
        if prow:
            project_id = int(prow[0])
        else:
            r = c.post("/api/v1/projects", headers=h,
                       json={"name": PROJ_NAME, "code": PROJ_CODE,
                             "defaultLang": "zh", "defaultPriority": "P2"})
            body = r.json()
            if str(body.get("code")) != "0":
                print(f"RESIDENT_FIXTURE_FAIL project create: {str(body)[:160]}")
                return 1
            project_id = int(body["data"])

        if action == "rebuild":
            r = c.post("/api/v1/mock/spaces", headers=h,
                       json={"projectId": project_id,
                             "name": f"Resident inspector fixture {SPACE_KEY}",
                             "spaceKey": SPACE_KEY, "basePathMode": "prefix",
                             "authMode": "none", "priority": 10})
            body = r.json()
            if str(body.get("code")) != "0":
                print(f"RESIDENT_FIXTURE_FAIL space create: {str(body)[:200]}")
                return 1
            space_id = int(body["data"])
            version = 0
        else:
            space_id = row[0]
            version = None
            cur.execute("SELECT version FROM tp_mock_space WHERE id=%s", (space_id,))
            version = int(cur.fetchone()[0])

        r = c.post(f"/api/v1/mock/spaces/{space_id}/transition", headers=h,
                   json={"targetStatus": 1, "expectedVersion": version})
        body = r.json()
        if str(body.get("code")) != "0":
            print(f"RESIDENT_FIXTURE_FAIL publish transition: {str(body)[:200]}")
            return 1

    cur.execute("SELECT id, project_id, status FROM tp_mock_space WHERE id=%s", (space_id,))
    check = cur.fetchone()
    if check is None:
        print("RESIDENT_FIXTURE_FAIL read-back: row vanished")
        return 1
    if int(check[2]) != 1:
        print(f"RESIDENT_FIXTURE_FAIL read-back state: {check}")
        return 1
    print(f"RESIDENT_FIXTURE_OK space_id={space_id} project_id={int(check[1])} "
          f"status=1 action={action}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
