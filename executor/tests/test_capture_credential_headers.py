"""Credential request-header capture: family filter, dedupe and projections.

The capture pass observes the operator's own browser, so the only honest way to
cover this face without a live authenticated site is a transport stub that feeds
the same CDP event payloads Chromium emits. The value red lines are covered by
the projection tests: metadata rows never carry a value, commit rows carry it
only for the ticked names.
"""
from __future__ import annotations

import asyncio
from typing import cast

from capture.capture_core import (
    _MAX_HEADER_ENTRIES,
    _observed_header_entries,
    auth_header_entries,
)
from capture.capture_round import to_committed_entries, to_metadata_rows
from capture.cdp_client import CdpCaptureClient
from capture.scope_filter import parse_scope


def _event(url: str, headers: dict) -> dict:
    return {"request": {"url": url, "headers": headers}}


class _StubClient:
    """Transport stub: hands back a fixed request event stream."""

    def __init__(self, events: list[dict]):
        self._events = events
        self.enabled: list[str] = []

    async def enable_network(self, session_id: str) -> None:
        self.enabled.append(session_id)

    async def drain_request_events(self, window_s: float) -> list[dict]:
        return list(self._events)


def test_auth_header_entries_keeps_only_credential_family() -> None:
    seen: set[str] = set()
    rows = auth_header_entries(
        {
            "Authorization": "Bearer abc",
            "Cookie": "sid=1",
            "Host": "app.example.com",
            "Accept": "application/json",
            "X-API-Key": "k-1",
        },
        "https://app.example.com",
        seen,
    )
    assert [row["name"] for row in rows] == ["Authorization", "X-API-Key"]
    assert all(row["kind"] == "header" for row in rows)
    assert all(row["origin"] == "https://app.example.com" for row in rows)


def test_auth_header_entries_dedupes_and_drops_unsafe_values() -> None:
    seen: set[str] = set()
    first = auth_header_entries({"Authorization": "Bearer abc"}, "https://a.example.com", seen)
    again = auth_header_entries({"Authorization": "Bearer abc"}, "https://a.example.com", seen)
    assert len(first) == 1
    assert again == [], "the same token seen on later requests must not repeat"

    multiline = auth_header_entries({"X-Auth-Token": "line1\nline2"}, "https://a.example.com", seen)
    bad_name = auth_header_entries({"Bad Name": "v"}, "https://a.example.com", seen)
    empty_value = auth_header_entries({"X-API-Key": ""}, "https://a.example.com", seen)
    assert multiline == [] and bad_name == [] and empty_value == []


def test_auth_header_entries_keeps_one_value_per_name() -> None:
    seen: set[str] = set()
    first = auth_header_entries({"Authorization": "Bearer tenant-a"}, "https://a.example.com", seen)
    second = auth_header_entries({"Authorization": "Bearer tenant-b"}, "https://a.example.com", seen)
    assert len(first) == 1
    assert second == [], "a second value for the same name cannot be ticked separately on replay"
    repeated = auth_header_entries({"Authorization": "Bearer tenant-a"}, "https://a.example.com", seen)
    assert repeated == []


def test_auth_header_entries_caps_the_fleet() -> None:
    seen: set[str] = set()
    headers = {"Authorization": "Bearer base"}
    for index in range(_MAX_HEADER_ENTRIES + 3):
        headers[f"X-API-Key-{index}"] = f"k-{index}"
    rows = auth_header_entries(headers, "https://a.example.com", seen)
    assert len(rows) <= _MAX_HEADER_ENTRIES


def test_observed_headers_only_from_scoped_origins() -> None:
    scope = parse_scope(["https://app.example.com"])
    client = _StubClient(
        [
            _event("https://app.example.com/api/me", {"Authorization": "Bearer in"}),
            _event("https://evil.example.net/api/me", {"Authorization": "Bearer out"}),
        ]
    )
    rows = asyncio.run(_observed_header_entries(client, ["s1"], scope, 1.0))
    assert [row["value"] for row in rows] == ["Bearer in"]
    assert client.enabled == ["s1"], "the page session must be subscribed before the window"


def test_metadata_projection_strips_values_but_commit_projection_keeps_them() -> None:
    entries = [
        {"kind": "header", "name": "Authorization", "value": "Bearer abc",
         "origin": "https://app.example.com", "expires_at": None},
        {"kind": "cookie", "name": "sid", "value": "v1",
         "origin": "https://app.example.com", "expires_at": 1_800_000_000.0},
    ]
    metadata = to_metadata_rows(entries)
    assert [row["kind"] for row in metadata] == ["header", "cookie"]
    assert all("value" not in row for row in metadata)

    committed = to_committed_entries(entries, ["Authorization"])
    assert committed == [
        {"kind": "header", "name": "Authorization", "value": "Bearer abc",
         "origin": "https://app.example.com"},
    ]
