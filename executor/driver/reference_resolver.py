"""Single-pass reference resolver collapsing the nine-function pipeline.

One full-tree traversal indexes every string leaf with its namespace role;
the namespace dispatch table then applies the string kernels in the exact
historical stage order (ENV, DATA, VAR/RUN, global, alias, credential gates,
gen, session). Stage boundaries keep the legacy error precedence: a missing
key in an earlier namespace aborts before any later namespace kernel runs,
and the first-seen document order of every missing journal is preserved.

Equivalence is byte-level by construction: the kernels are the very same
functions env_resolver's legacy pipeline walks with (single source, R40),
so the golden spectrum in tests/test_single_pass_reference_equivalence.py
must hold for every one of the 14 reference forms x 4 branch shapes.

Ordering defenses live in the table, not in call discipline:
* _ROLE_DATA (dataVars) stops after ENV — it is popped before the DATA pass;
* _ROLE_POOL (vars/aliases) stops after DATA — popped before VAR;
* the auth credential gate is a stage boundary between ALIAS and GEN, so a
  {{CRED:sk}} nested in a gen template can never be swallowed into a digest;
* PACK is retired: neither a reserved alias head nor a kernel, and the
  envelope tail gate in env_resolver refuses any surviving {{PACK:...}}
  token, so a legacy draft can never execute against a namespace that was
  never opened.

The server-side assembly semantics (core injects vault values before
dispatch; the save gate accepts both cred dialects) are unchanged by design:
the executor only consumes and gates, it never reverse-queries the vault.
"""
from __future__ import annotations

from typing import Any, Dict, List, Optional, Tuple

from driver import env_resolver
from driver import ref_suggest
from driver.env_resolver import (
    DataKeyMissingError,
    EnvPlaceholderError,
    GlobalVarUndefinedError,
    SessionArtifactMissingError,
    VarStore,
    VarUndefinedError,
    leftover_cred_ref_keys,
    leftover_cred_refs,
    substitute_alias,
    substitute_data,
    substitute_env,
    substitute_gen,
    substitute_global,
    substitute_mock,
    substitute_session,
    substitute_vars,
)

CRED_GATE_MESSAGE = "credential leftover gate tripped"

_ROLE_FULL = 0    # survives every namespace stage
_ROLE_POOL = 1    # vars/aliases: ENV then DATA, popped before VAR
_ROLE_DATA = 2    # dataVars: ENV only, popped before DATA

_POPPED_KEYS = ("dataVars", "vars", "aliases", "_sessionArtifacts",
                "refSuggestMaxCandidates", "refSuggestLocale")
_POOL_KEYS = ("vars", "aliases")

# Dispatch table: stage order == historical walk order. Each entry names the
# kernel and the role that stops before it.
_STAGE_STOP = {
    "DATA": _ROLE_DATA,
    "VAR": _ROLE_POOL,
    "GLOBAL": _ROLE_POOL,
    "ALIAS": _ROLE_POOL,
    "GEN": _ROLE_POOL,
    "SESSION": _ROLE_POOL,
}

# Instrumentation: every full-tree index pass counts one. The collapse claim
# (7 -> 1) is measured through count_traversals, never asserted by hand.
_tree_walks = 0


class _Cell:
    __slots__ = ("value", "role")

    def __init__(self, value: str, role: int) -> None:
        self.value = value
        self.role = role


def _child_role(key: str, parent_role: int) -> int:
    if parent_role != _ROLE_FULL:
        return parent_role
    if key == "dataVars":
        return _ROLE_DATA
    if key in _POOL_KEYS:
        return _ROLE_POOL
    return _ROLE_FULL


def _collect(node: Any, role: int, cells: List[_Cell],
             slots: List[Tuple[Any, Any, _Cell]]) -> Any:
    """The one full-tree traversal: build the skeleton, index string leaves."""
    if isinstance(node, str):
        cell = _Cell(node, role)
        cells.append(cell)
        return cell
    if isinstance(node, dict):
        out: Dict[Any, Any] = {}
        for key, value in node.items():
            child = _collect(value, _child_role(key, role), cells, slots)
            out[key] = child
            if isinstance(child, _Cell):
                slots.append((out, key, child))
        return out
    if isinstance(node, list):
        out_list: List[Any] = []
        for index, value in enumerate(node):
            child = _collect(value, role, cells, slots)
            out_list.append(child)
            if isinstance(child, _Cell):
                slots.append((out_list, index, child))
        return out_list
    return node


def _plain(node: Any) -> Any:
    if isinstance(node, _Cell):
        return node.value
    if isinstance(node, dict):
        return {k: _plain(v) for k, v in node.items()}
    if isinstance(node, list):
        return [_plain(v) for v in node]
    return node


def resolve_reference_envelope(envelope: dict,
                               session_consumed: bool = True,
                               *,
                               base_url: Optional[str] = None,
                               alias_map: Optional[Dict[str, Any]] = None,
                               session_map: Optional[Dict[str, Any]] = None,
                               cred_gate: Optional[Any] = None,
                               store_out: Optional[list] = None,
                               suggest: Any = None,
                               ) -> Tuple[Any, list]:
    """Resolve a dispatched execution envelope in a single indexed pass.

    Returns (resolved_tree, seed_events). Raises the same exception classes
    and texts as the legacy pipeline at the same stage boundaries.

    Production wiring overrides (defaults keep the golden spectrum intact):
    * base_url / alias_map / session_map carry the inputs the dispatched
      envelope keeps outside the tree (the computed env base incl. the mock
      rewrite, the claim payload step_aliases, the runner session artifacts)
      instead of the inline golden carrier keys;
    * cred_gate(kind, sorted_keys) lets the executor raise its own
      user-facing wording when a credential literal survives a gate — the
      gate itself only names the section and the surviving keys; if the hook
      returns without raising, the default ValueError still fires
      (fail closed);
    * store_out appends the built VarStore so the caller keeps consuming the
      pool state downstream (precondition gate, extraction ledger, skip
      reporting) exactly as the legacy pipeline handed it over.
    """
    global _tree_walks
    _tree_walks += 1

    cells: List[_Cell] = []
    slots: List[Tuple[Any, Any, _Cell]] = []
    root: Dict[Any, Any] = {}
    for key, value in envelope.items():
        child = _collect(value, _child_role(key, _ROLE_FULL), cells, slots)
        # A top-level string leaf is itself a cell: register it for the
        # write-back exactly like leaves nested in dicts/lists, otherwise the
        # _Cell object would reach the wire (production envelopes carry
        # urlPath/method as top-level strings; the golden carrier keys are all
        # containers, which is why the spectrum never surfaced this).
        root[key] = child
        if isinstance(child, _Cell):
            slots.append((root, key, child))

    env_map = dict(envelope.get("envVars") or {})
    if session_map is None:
        session_map = dict(envelope.get("_sessionArtifacts") or {})
    base = (base_url
            or str((envelope.get("engine") or {}).get("baseUrl") or "")
            or None)

    # Candidate-hint wiring: None keeps rejections byte-identical (the
    # golden spectrum), True reads the dispatched carrier keys, a dict
    # carries explicit options. Only the wording is appended; classes,
    # stage order and every gate stay where the table put them.
    opts = (ref_suggest.options_from(envelope) if suggest is True
            else (dict(suggest) if suggest else None))

    env_missing: dict = {}
    for cell in cells:
        cell.value = substitute_env(cell.value, env_map, base, env_missing)
    if env_missing:
        ref_suggest.raise_missing(EnvPlaceholderError, "env", env_missing,
                                  env_map, opts)

    data_map = _plain(root.get("dataVars") or {})
    data_missing: dict = {}
    for cell in cells:
        if cell.role > _ROLE_POOL:
            continue
        cell.value = substitute_data(cell.value, data_map, data_missing)
    if data_missing:
        ref_suggest.raise_missing(DataKeyMissingError, "data", data_missing,
                                  data_map, opts)

    pool_view = _plain(root.get("vars") or {})
    pool_leftover = leftover_cred_ref_keys(pool_view)
    if pool_leftover:
        if cred_gate is not None:
            cred_gate("pool", sorted(set(pool_leftover)))
        raise ValueError(CRED_GATE_MESSAGE + ":pool:"
                         + ",".join(sorted(set(pool_leftover))))
    store = VarStore(pool_view,
                     alias_map=(dict(alias_map) if alias_map is not None
                                else _plain(root.get("aliases") or {})))
    if store_out is not None:
        store_out.append(store)

    var_missing: dict = {}
    for cell in cells:
        if cell.role >= _ROLE_POOL:
            continue
        cell.value = substitute_vars(cell.value, store, var_missing)
    if var_missing:
        ref_suggest.raise_missing(VarUndefinedError, "var", var_missing,
                                  store.as_dict(), opts)

    global_missing: dict = {}
    for cell in cells:
        if cell.role >= _ROLE_POOL:
            continue
        cell.value = substitute_global(cell.value, store, global_missing)
    if global_missing:
        ref_suggest.raise_missing(
            GlobalVarUndefinedError, "global", global_missing,
            ref_suggest.bare_keys(store.as_dict(), "global."), opts)

    for cell in cells:
        if cell.role >= _ROLE_POOL:
            continue
        cell.value = substitute_alias(cell.value, store)

    auth_leftover = leftover_cred_refs(_plain(root.get("auth")))
    if auth_leftover:
        if cred_gate is not None:
            cred_gate("auth", sorted(set(auth_leftover)))
        raise ValueError(CRED_GATE_MESSAGE + ":auth:"
                         + ",".join(sorted(set(auth_leftover))))

    seed_events: list = []
    for cell in cells:
        if cell.role >= _ROLE_POOL:
            continue
        cell.value = substitute_gen(cell.value, seed_events)

    session_missing: dict = {}
    if session_consumed:
        for cell in cells:
            if cell.role >= _ROLE_POOL:
                continue
            cell.value = substitute_session(cell.value, session_map,
                                           session_missing)
        if session_missing:
            ref_suggest.raise_missing(SessionArtifactMissingError, "session",
                                      session_missing, session_map, opts)

    for container, key, cell in slots:
        container[key] = cell.value
    for key in _POPPED_KEYS:
        root.pop(key, None)
    env_resolver.assert_pack_namespace_retired(root)
    return root, seed_events


def render_mock_template(node: Any, request: dict,
                         seed_events: list) -> Any:
    """One indexed pass over a mock template: the mock kernel, then gen.

    Mirrors env_resolver.resolve_mock against a single served request:
    echo lookups, cycle cursors and the fail-closed message family are the
    shared kernels; the ${gen.*} pass rides the same seed journal.
    """
    global _tree_walks
    _tree_walks += 1

    cells: List[_Cell] = []
    slots: List[Tuple[Any, Any, _Cell]] = []
    root = _collect(node, _ROLE_FULL, cells, slots)
    state = env_resolver.MockRenderEnv(request, seed_events)
    for cell in cells:
        cell.value = substitute_gen(substitute_mock(cell.value, state),
                                    seed_events)
    for container, key, cell in slots:
        container[key] = cell.value
    return root


def resolve_url(url: str, vars: Dict[str, str],
                env_base_url: Optional[str]) -> str:
    """URL template resolution: the ENV kernel plus the single base join."""
    missing: dict = {}
    resolved = substitute_env(url, vars or {}, env_base_url, missing)
    if missing:
        raise EnvPlaceholderError(list(missing))
    return env_resolver.join_base_url(resolved, env_base_url)


def count_traversals(envelope: dict) -> int:
    """Full-tree passes one envelope resolve actually performs (must be 1)."""
    before = _tree_walks
    resolve_reference_envelope(envelope)
    return _tree_walks - before
