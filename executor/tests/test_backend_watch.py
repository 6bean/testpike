"""Backend-unavailability log watch (the executor collapse/recovery behaviour)
and the honest-absence caching for adb discovery.

Both families exist for one incident shape: while the api->core relay is down
(core restart windows) the runner used to emit one WARNING per poll forever,
and the adb-absent INFO fired on every heartbeat instead of once per discovery
interval.
"""
from __future__ import annotations

import os
import pathlib
import sys
from unittest import mock

import pytest

HERE = pathlib.Path(__file__).resolve().parent
EXECUTOR_ROOT = HERE.parent
sys.path.insert(0, str(EXECUTOR_ROOT))

import runner
from protocol import ExecutorProtocolClient, ProtocolError
import device_discovery
from device_discovery import collect_devices


class TestBackendWatchClassifier:
    def test_transport_error_is_unavailable(self):
        assert runner._BackendWatch.is_unavailable(
            ProtocolError("transport error on /x", code="transport")) is True

    def test_business_50000_is_unavailable(self):
        assert runner._BackendWatch.is_unavailable(
            ProtocolError("business error code=50000 msg=system busy", code="50000")) is True

    def test_other_business_codes_stay_visible(self):
        for code in ("40902", "40401", "40300"):
            assert runner._BackendWatch.is_unavailable(
                ProtocolError("business error code=" + code, code=code)) is False

    def test_codeless_error_stays_visible(self):
        # Conservative: an unclassified error must never be swallowed by the
        # collapse window (silent failure prevention).
        assert runner._BackendWatch.is_unavailable(
            ProtocolError("register response carries no executorId")) is False


class TestBackendWatchCollapse:
    def _watch(self, clock):
        watch = runner._BackendWatch("http://localhost:8082")
        return watch

    def test_first_down_logs_then_repeats_collapse(self, caplog):
        with caplog.at_level("WARNING", logger="testpike.executor"):
            with mock.patch.object(runner.time, "monotonic",
                                   lambda: 1000.0):
                w = self._watch(None)
                err = ProtocolError("business error code=50000 msg=busy", code="50000")
                w.note_down("heartbeat", err)
                w.note_down("claim", err)
                w.note_down("claim", err)
        lines = [r for r in caplog.records if "protocol path" in r.getMessage()]
        assert len(lines) == 1  # the two repeats collapsed silently
        assert "unavailable" in lines[0].getMessage()

    def test_rollup_line_after_window_carries_count(self, caplog):
        clock = {"t": 2000.0}
        with caplog.at_level("WARNING", logger="testpike.executor"):
            with mock.patch.object(runner.time, "monotonic",
                                   lambda: clock["t"]):
                w = self._watch(None)
                err = ProtocolError("transport error on /x", code="transport")
                w.note_down("heartbeat", err)
                for _ in range(4):
                    clock["t"] += 15.0  # > the 60s default window per step
                    w.note_down("claim", err)
        rollups = [r for r in caplog.records if "still unavailable" in r.getMessage()]
        assert len(rollups) >= 1
        assert "collapsed" in rollups[0].getMessage()

    def test_recovery_line_after_outage(self, caplog):
        clock = {"t": 3000.0}
        with caplog.at_level("INFO", logger="testpike.executor"):
            with mock.patch.object(runner.time, "monotonic",
                                   lambda: clock["t"]):
                w = self._watch(None)
                w.note_down("claim", ProtocolError("business error code=50000", code="50000"))
                clock["t"] += 25.0
                w.note_ok()
                w.note_ok()  # steady state stays silent (negative branch)
        recovered = [r for r in caplog.records if "recovered" in r.getMessage()]
        assert len(recovered) == 1
        assert "25s" in recovered[0].getMessage()

    def test_window_floor_and_env_hot_update(self):
        with mock.patch.dict(os.environ, {"EXECUTOR_BACKEND_LOG_WINDOW_SEC": "5"}):
            assert runner._backend_log_window_sec() == 10.0  # floor guard
        with mock.patch.dict(os.environ, {"EXECUTOR_BACKEND_LOG_WINDOW_SEC": "120"}):
            assert runner._backend_log_window_sec() == 120.0
        with mock.patch.dict(os.environ, {"EXECUTOR_BACKEND_LOG_WINDOW_SEC": "junk"}):
            assert runner._backend_log_window_sec() == 60.0  # default fallback


class TestProtocolTransportMarking:
    def test_connection_error_gets_transport_code(self):
        import requests

        client = ExecutorProtocolClient("http://localhost:1")
        with mock.patch.object(client, "base", "http://localhost:1"):
            with mock.patch("protocol.requests.post",
                            side_effect=requests.ConnectionError("refused")):
                with pytest.raises(ProtocolError) as exc:
                    client.claim()
        assert exc.value.code == "transport"

    def test_non_json_body_gets_transport_code(self):
        client = ExecutorProtocolClient("http://localhost:1")

        class _Resp:
            status_code = 502
            text = "<html>bad gateway</html>"

            def json(self):
                raise ValueError("no json")

        with mock.patch("protocol.requests.post", return_value=_Resp()):
            with pytest.raises(ProtocolError) as exc:
                client.claim()
        assert exc.value.code == "transport"
        assert "non-JSON response (HTTP 502)" in str(exc.value)


class TestAdbAbsentIsCached:
    def test_second_call_within_interval_stays_silent(self, tmp_path):
        device_discovery._reset_cache_for_tests()
        clock = {"t": 7000.0}
        which_calls = {"n": 0}

        def counting_which(_name):
            which_calls["n"] += 1
            return None

        with mock.patch.dict(os.environ, {"PATH": "/nonexistent-dir"}), \
                mock.patch.object(device_discovery.time, "monotonic",
                                  lambda: clock["t"]):
            assert collect_devices(interval_sec=60.0, which=counting_which) is None
            clock["t"] += 5.0
            assert collect_devices(interval_sec=60.0, which=counting_which) is None
            clock["t"] += 70.0
            assert collect_devices(interval_sec=60.0, which=counting_which) is None
        assert which_calls["n"] == 2  # second call hit the cache; third rescanned
