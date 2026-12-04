# -*- coding: utf-8 -*-
""": execution-chain browser kernel live self-test with autonomous repair.

Three install-lifecycle timepoints (first install S1, lossless upgrade S6,
executor enrollment closeout) must prove the browser kernel really launches
and opens a page, not merely that pip metadata exists. A red result is
repaired on the spot through the shipped browser-kernel recipe (distro
detection delegated to playwright install-deps, sudo never escalated here per
R69), then re-probed. A still-red terminal state prints the R63 three
elements: named machine + candidate causes + the exact re-runnable command
and where to look (fleet page), plus the offline relay note.

The recipe command lists are consumed through recipe.commands_for (single
source, R40); this module never re-writes install commands.
"""
import argparse
import json
import os
import re
import subprocess
import sys

import recipe as recipe_mod

_HERE = os.path.dirname(os.path.abspath(__file__))
RECIPE_FILE = os.path.join(_HERE, "recipes", "recipe-browser-kernel.json")
SMOKE_OK_TOKEN = "BROWSER-KERNEL-OK"
DEFAULT_TIMEOUT_S = float(os.environ.get("BROWSER_KERNEL_SMOKE_TIMEOUT_S", "90"))

_FINGERPRINTS = (
    ("MISSING_SYSTEM_LIBRARY", ("error while loading shared libraries",
                                "cannot open shared object file")),
    ("MISSING_KERNEL", ("executable doesn't exist", "please run", "playwright install")),
    ("DRIVER_DEAD", ("connection closed while reading from the driver",
                     "target closed", "browser has crashed", "killpg")),
    ("PIP_ABSENT", ("no module named 'playwright'", "no module named playwright")),
)

# The dynamic loader names the missing library verbatim
# ("error while loading shared libraries: libatomic.so.1: cannot open ..."),
# which is the one fact the operator needs; keep it instead of flattening the
# failure into a generic driver-death sentence.
_LIB_NAME_RE = re.compile(r"error while loading shared libraries:\s*([A-Za-z0-9_.+-]+)",
                          re.IGNORECASE)


def missing_library(text):
    """Return the shared-library name the loader complained about, or ''."""
    match = _LIB_NAME_RE.search(text or "")
    return match.group(1) if match else ""


def package_for(library):
    """Map a shared object name to the Debian package carrying it.

    libatomic.so.1 -> libatomic1 (the shipped image and the field fix both use
    this convention); unknown shapes fall back to the soname base so the
    guidance still names something an operator can search for.
    """
    base, _, soname_tail = (library or "").partition(".so")
    major = soname_tail.lstrip(".").split(".")[0]
    return base + major if base else ""


def load_recipe(path=RECIPE_FILE):
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def current_host():
    if sys.platform.startswith("win"):
        return "windows"
    if sys.platform == "darwin":
        return "macos"
    return "linux"


def classify_failure(text):
    low = (text or "").lower()
    for state, marks in _FINGERPRINTS:
        if any(m in low for m in marks):
            return state
    return "UNKNOWN"


def _run(cmd, timeout_s):
    """Execute one shell command line; returns (rc, stdout, stderr)."""
    try:
        proc = subprocess.run(cmd, shell=True, capture_output=True, text=True,
                              timeout=timeout_s)
        return proc.returncode, proc.stdout or "", proc.stderr or ""
    except subprocess.TimeoutExpired:
        return 124, "", "kernel smoke timed out (bounded by BROWSER_KERNEL_SMOKE_TIMEOUT_S)"
    except OSError as exc:
        return 127, "", "%s: %s" % (type(exc).__name__, exc)


def _guidance(state, machine, container, library=""):
    where = ("run the browser-kernel overlay recipe on that machine "
             "(the executor image ships without browsers by design; either "
             "switch to the browser-bearing executor image or install the "
             "overlay) before the next enrollment attempt"
             if container else
             "kernel self-test on this machine: python3 installkit/"
             "browser_kernel_selftest.py ensure (self-repair included)")
    if state == "MISSING_SYSTEM_LIBRARY" and library:
        package = package_for(library)
        return (
            "machine %s: browser kernel cannot load system library %s.\n"
            "- cause: the playwright driver node links against %s, which the "
            "machine/image does not carry; the Python client only sees a closed "
            "driver connection, so other-exit-kill and out-of-memory theories are "
            "misleading here\n"
            "- fix entry: install package %s on that machine (Debian/Ubuntu: "
            "apt-get install -y %s); executor containers pick it up from the "
            "rebuilt image (deploy/docker/Dockerfile.executor bakes it), so "
            "re-create the container instead of patching it by hand\n"
            "- after fixing, re-check on the fleet page (executors -> component "
            "ledger -> browser-kernel) or re-run: python3 installkit/"
            "browser_kernel_selftest.py ensure\n"
            "- offline machines: obtain the %s package from the distro mirror or "
            "media and install it with the same name."
            % (machine, library, library, package, package, package))
    return (
        "machine %s: browser kernel %s is not ready.\n"
        "- cause candidate: %s\n"
        "- fix entry: %s\n"
        "- after fixing, re-check on the fleet page (executors -> component "
        "ledger -> browser-kernel) or re-run: python3 installkit/"
        "browser_kernel_selftest.py ensure\n"
        "- offline machines: download the chromium build from the official "
        "playwright release page and unpack it under the browser cache dir "
        "listed by `python3 -m playwright install --dry-run`."
        % (machine, state, _CAUSE_SENTENCES.get(state, "unknown driver failure"), where)
    )


_CAUSE_SENTENCES = {
    "MISSING_SYSTEM_LIBRARY": "the playwright driver node cannot load a system "
                              "library named by the loader output above (for "
                              "example libatomic.so.1 missing from the image)",
    "MISSING_KERNEL": "the chromium build is not installed for the current user "
                      "(pip playwright present, browser binaries absent)",
    "DRIVER_DEAD": "the playwright driver process died mid-run - typical causes: "
                   "another executor instance killed it machine-wide, out-of-memory, "
                   "or CPU/glibc incompatibility of the driver node",
    "PIP_ABSENT": "the playwright python package is not installed in the interpreter "
                  "used for the smoke",
    "RECIPE_GAP": "the shipped browser-kernel recipe defines no probe command - the "
                  "descriptor itself is broken and must be fixed (installkit/recipes/"
                  "recipe-browser-kernel.json)",
    "UNKNOWN": "the kernel command exited non-zero without a known fingerprint; the "
               "raw output is included above",
}


def verdict_from_probe_output(probe_cmds, repair_cmds, runner_rc, stderr,
                              stdout="", container=None):
    """Pure judgement of one probe round (unit-testable without subprocesses)."""
    if not probe_cmds:
        return {"state": "RECIPE_GAP", "guidance": "", "raw": ""}
    if runner_rc == 0 and SMOKE_OK_TOKEN in (stdout or ""):
        return {"state": "OK", "guidance": "", "raw": stdout.strip()}
    state = classify_failure(stderr or stdout)
    machine = container or os.uname().nodename if hasattr(os, "uname") else "local"
    guidance = _guidance(state, machine, container=container is not None,
                         library=missing_library(stderr or stdout))
    return {"state": state, "guidance": guidance, "raw": (stderr or "").strip(),
            "repair_planned": list(repair_cmds)}


def run_selftest(auto_repair=True, timeout_s=DEFAULT_TIMEOUT_S, host=None):
    """Probe the kernel for real; optionally repair via the recipe and re-probe.

    Returns a verdict dict: state OK / MISSING_KERNEL / DRIVER_DEAD /
    PIP_ABSENT / RECIPE_GAP / IMAGE_BOUNDARY (+guidance)."""
    host = host or current_host()
    data = load_recipe()
    probe_cmds = recipe_mod.commands_for(data, "probe", host=host)
    repair_cmds = recipe_mod.commands_for(data, "install", host=host)
    container = os.environ.get("INSTALLKIT_KERNEL_CONTAINER", "").strip()
    targets = probe_cmds

    def _round(cmds):
        last = (0, "", "")
        for c in cmds:
            last = _run(c, timeout_s)
            if last[0] != 0:
                return last
        return last

    rc, out, err = _round(targets)
    verdict = verdict_from_probe_output(targets, repair_cmds, rc, err, out,
                                        container=container or None)
    if verdict["state"] == "OK" or not auto_repair:
        return verdict
    for c in repair_cmds:
        rc, out, err = _run(c, timeout_s)
        if rc != 0:
            state = classify_failure(err or out)
            machine = container or (os.uname().nodename if hasattr(os, "uname") else "local")
            note = _guidance(state, machine, container=bool(container))
            return {"state": "IMAGE_BOUNDARY" if container else state,
                    "guidance": note + "\n- repair step also failed: %s" % (err or out).strip()[:300],
                    "raw": (err or out).strip()}
    rc, out, err = _round(targets)
    return verdict_from_probe_output(targets, repair_cmds, rc, err, out,
                                     container=container or None)


def main(argv=None):
    parser = argparse.ArgumentParser(
        prog="browser_kernel_selftest.py",
        description="execution-chain browser kernel live smoke with autonomous repair")
    sub = parser.add_subparsers(dest="command", required=True)
    p_probe = sub.add_parser("probe", help="launch the kernel, open about:blank, tear down")
    p_probe.add_argument("--host", default="")
    p_probe.add_argument("--json", dest="as_json", action="store_true")
    p_ensure = sub.add_parser("ensure", help="probe, then repair from the recipe and re-probe")
    p_ensure.add_argument("--host", default="")
    p_ensure.add_argument("--no-repair", dest="repair", action="store_false")
    for p in (p_probe, p_ensure):
        p.add_argument("--timeout-s", type=float, default=DEFAULT_TIMEOUT_S)
    args = parser.parse_args(argv)
    verdict = run_selftest(auto_repair=(args.command == "ensure" and args.repair),
                           timeout_s=args.timeout_s, host=args.host or None)
    if getattr(args, "as_json", False):
        print(json.dumps(verdict, ensure_ascii=False))
    else:
        print("browser-kernel smoke: %s" % verdict["state"])
        if verdict["guidance"]:
            print(verdict["guidance"])
    return 0 if verdict["state"] == "OK" else 1


if __name__ == "__main__":
    sys.exit(main())
