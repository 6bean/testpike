"""Single-source envelope assertion for E2E specs (R40).

Every spec that drives the real admin->core chain needs the same envelope
check: HTTP 200 plus business code "0". Keep it here so a copy of the block
never reappears in a second spec file.
"""


def ok(resp, what):
    """Assert the response envelope and return its data payload."""
    assert resp.status_code == 200, f"{what} HTTP {resp.status_code}: {resp.text[:200]}"
    body = resp.json()
    assert body.get("code") == "0", f"{what} business failure: {body.get('msg')}"
    return body["data"]
