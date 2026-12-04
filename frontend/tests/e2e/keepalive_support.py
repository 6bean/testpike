"""Shared HS256 fixture-token signer for the login-state keep-alive suites.

Both keep-alive end-to-end files talk to the same slot fixture station door
(``executor/serve_fixtures.py``), whose protected endpoint accepts a token
signed with ``FIXTURE_LOGIN_JWT_SECRET`` (or its in-file insecure default) and
answers 401 once the ``exp`` claim passes. Keeping the derivation in one place
keeps the two suites from drifting apart on header, claim shape or padding.
"""
import base64
import hashlib
import hmac
import json
import os
import time


def sign_fixture_token(exp_epoch: int, subject: str) -> str:
    """Return an HS256 token the fixture station accepts until ``exp_epoch``."""
    secret = os.environ.get("FIXTURE_LOGIN_JWT_SECRET", "fixture-insecure-secret")

    def seg(obj):
        raw = json.dumps(obj, separators=(",", ":")).encode()
        return base64.urlsafe_b64encode(raw).decode().rstrip("=")

    header = seg({"alg": "HS256", "typ": "JWT"})
    payload = seg({"sub": subject, "iat": int(time.time()), "exp": exp_epoch})
    signing = f"{header}.{payload}".encode()
    sig = base64.urlsafe_b64encode(
        hmac.new(secret.encode(), signing, hashlib.sha256).digest()
    ).decode().rstrip("=")
    return f"{header}.{payload}.{sig}"
