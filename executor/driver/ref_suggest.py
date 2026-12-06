"""Nearest-existing-key candidates for missing-reference rejections.

Single source for this judgement: the edit-distance ranking, the candidate
cap and the clause wording live here and nowhere else. The executor never
reads the configuration table, so the cap arrives with the dispatched
envelope (carrier keys, hot key ref.suggest.max-candidates, shipped default
3; absent or out of range means default). User-visible wording is locale
data (driver/locales/ref_suggest.json), never hardcoded in code. Consumers:
the five missing-key raise sites of the single-pass resolver now, and the
server-side save gate mirrors the same ranking through the same carriers.
"""
import json
import os
from typing import Any, Dict, Iterable, List, Optional

CARRIER_LIMIT = "refSuggestMaxCandidates"
CARRIER_LOCALE = "refSuggestLocale"
CONFIG_KEY_LIMIT = "ref.suggest.max-candidates"
DEFAULT_LIMIT = 3
MAX_LIMIT_CEILING = 50

_TEXT_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                          "locales", "ref_suggest.json")
_text_cache: Optional[dict] = None


def _text() -> dict:
    global _text_cache
    if _text_cache is None:
        with open(_TEXT_FILE, "r", encoding="utf-8") as handle:
            _text_cache = json.load(handle)
    return _text_cache


TEXT = _text()


def _levenshtein(a: str, b: str) -> int:
    if a == b:
        return 0
    if not a or not b:
        return max(len(a), len(b))
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1,
                           prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[len(b)]


def rank_candidates(missing_key: str, existing_keys: Iterable[Any],
                    limit: int) -> List[str]:
    """Existing key names nearest to the missing one, cap enforced.

    Order: edit distance ascending, ties lexicographic (stable output for
    fixtures). The identical name is never suggested.
    """
    if limit <= 0 or not missing_key:
        return []
    names = {str(k) for k in existing_keys if str(k) != str(missing_key)}
    scored = sorted(names, key=lambda n: (_levenshtein(str(missing_key), n), n))
    return scored[:limit]


def options_from(envelope: dict) -> Dict[str, Any]:
    """Parse the dispatched carriers; invalid or absent falls to defaults."""
    limit = DEFAULT_LIMIT
    raw = (envelope or {}).get(CARRIER_LIMIT)
    try:
        value = int(str(raw).strip())
        if 0 <= value <= MAX_LIMIT_CEILING:
            limit = value
    except (TypeError, ValueError):
        pass
    locale_raw = str((envelope or {}).get(CARRIER_LOCALE) or "zh")
    locale = "en" if locale_raw.lower().startswith("en") else "zh"
    return {"limit": limit, "locale": locale}


def entry_path(domain: str, locale: str) -> str:
    return str(_text()["domains"].get(domain, {}).get(locale, ""))


def bare_keys(names: Iterable[str], prefix: str) -> List[str]:
    """Strip a scope prefix so suggestions show the name a user can use."""
    return [str(n)[len(prefix):] if str(n).startswith(prefix) else str(n)
            for n in names]


def clause(domain: str, missing_keys: List[str], existing_keys: Iterable[Any],
           options: Dict[str, Any]) -> str:
    """Candidate + entry-path sentence appended to a rejection message."""
    limit = int(options.get("limit", DEFAULT_LIMIT))
    locale = options.get("locale", "zh")
    text = _text()
    labels = text["labels"][locale]
    joiner = text["joiner"][locale]
    conj = text["conj"][locale]
    parts: List[str] = []
    ranked = [(k, rank_candidates(k, existing_keys, limit))
              for k in missing_keys]
    with_c = [(k, c) for k, c in ranked if c]
    if with_c:
        if len(with_c) == 1:
            body = joiner.join(with_c[0][1])
        else:
            body = conj.join(k + "->" + joiner.join(c) for k, c in with_c)
        parts.append(labels["candidates"] + labels["colon"] + body)
    path = entry_path(domain, locale)
    if path:
        parts.append(labels["entry"] + labels["colon"] + path)
    if not parts:
        return ""
    return conj + conj.join(parts)


def raise_missing(exc_cls: Any, domain: str, missing: Any,
                  existing: Iterable[Any], options: Optional[dict]) -> None:
    """Raise the domain rejection; with options the candidate clause is
    appended while the original sentence stays byte-identical in front."""
    missing_list = list(missing)
    exc = exc_cls(missing_list)
    if options:
        suffix = clause(domain, missing_list, existing, options)
        if suffix:
            exc.args = (str(exc) + suffix,)
    raise exc
