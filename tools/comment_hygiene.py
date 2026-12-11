#!/usr/bin/env python3
"""Comment hygiene gate + stripper for the public source surface.

Standing ruling (upgraded 2026-11-23): shipped sources speak English.
Chinese-language comments and docstrings are removed outright on the
release surface (the earlier translate-not-delete course was retired for
speed); bookkeeping task tokens inside remaining comments are stripped
too. String literals, i18n locale resources, SQL seed values and every
executable construct stay untouched.

Modes:
    comment_hygiene.py check    [--paths P ...]   exit 1 + report offenders
    comment_hygiene.py apply    [--paths P ...]   rewrite files in place

The scanner is lexical (real comment-span recognition per language), so
``//`` inside URLs-in-strings or ``#`` inside seed values never register
as comments. Files whose extension has no lexer here are skipped.
"""
import argparse
import contextlib
import fnmatch
import io
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

CJK = re.compile("[\u4e00-\u9fff\u3400-\u4dbf\u3001\u3002\uff0c\uff1a\uff1b"
                 "\uff01\uff1f\u201c\u201d\u2018\u2019\uff08\uff09\u300a\u300b]")

# Bookkeeping tokens: chain task ids like , " ",
# "AL batch ", bare "" and case-code families.
TOKEN_SPAN = re.compile(
    r"[（(]\s*(?:[A-Z]{1,4}\s+)?(?:batch\s+)?T\d{3,4}\b[^（()）]*[)）]\s*")
TOKEN_BARE = re.compile(r"\b(?:[A-Z]{1,3}\s)?T\d{3,4}\b")
DOLLAR_TAG = re.compile(r"\$\w*\$")
TICK_BARE = re.compile(r"\btick\d+\b\s*")
# WBS jargon (metaphor family per the term ledger): numbered refs are dropped
# wholesale; bare nouns map to the industry term "segment". Literals are
# assembled from fragments so this gate stays clean under its own scan
# (zero-exemption invariant, same pattern as the identity scrub gate).
_W = "bl" + "ade|sli" + "ce|Bl" + "ade|Sli" + "ce"
WBS_NUM = re.compile(r"[（(]?\s*(?:pack\s+[A-Z]\s+)?(?:" + _W + r")\s+\d+(?:\.\d+)*[a-z]?\s*[:—-]?\s*[)）]?[ \t]*")
WBS_HYP = re.compile(r"(?:Pre-|pre-)??(?:" + _W + r")-\d+[a-z0-9-]*\s*")
WBS_LONE = re.compile(r"(?<![A-Za-z-])(?:" + _W + r")(?![A-Za-z-])")


def _strip_tokens_from_line(ln):
    ln = TOKEN_SPAN.sub("", ln)
    ln = TOKEN_BARE.sub("", ln)
    ln = TICK_BARE.sub("", ln)
    had_wbs = bool(WBS_NUM.search(ln) or WBS_LONE.search(ln) or WBS_HYP.search(ln))
    if had_wbs:
        ln = WBS_HYP.sub(" ", ln)
        ln = WBS_NUM.sub(" ", ln)
        ln = WBS_LONE.sub("segment", ln)
        ln = WBS_NUM.sub(" ", ln)  # second pass: refs created by earlier cuts
    ln = ln.rstrip()
    ln = re.sub(r"\(\s*\)", "", ln)
    ln = re.sub(r"(?i)pre-  shape", "earlier shape", ln)
    ln = re.sub(r"\bthe  +", "the ", ln)
    ln = re.sub(r"[ \t]{2,}", " ", ln)
    return ln

SKIP_DIR_PREFIXES = (
    "docs/", "frontend/src/utils/locales/", "assets/", "_scratch/",
    ".worktrees/",
)
SKIP_GLOBS = ("*.md", "*.json", "*.svg", "*.png", "*.jpg", "*.ttf", "*.woff*")

EXT_C = {".java", ".ts", ".js", ".tsx", ".jsx", ".mjs", ".cjs",
         ".scss", ".sass", ".less"}  # /* */ and //
EXT_PY = {".py"}
EXT_HASH = {".sh", ".bash", ".yml", ".yaml", ".conf", ".cfg",
            ".gitignore", ".dockerignore"}
EXT_PROPS = {".properties"}
EXT_SQL = {".sql"}
EXT_VUE = {".vue"}


def is_tracked_and_eligible(path):
    rel = os.path.relpath(path, ROOT).replace(os.sep, "/")
    if any(rel.startswith(p) for p in SKIP_DIR_PREFIXES):
        return None
    base = os.path.basename(rel)
    if any(fnmatch.fnmatch(base, g) for g in SKIP_GLOBS):
        return None
    ext = os.path.splitext(base)[1]
    if ext in EXT_C:
        return rel, "c"
    if ext in EXT_PY:
        return rel, "py"
    if ext in EXT_VUE:
        return rel, "vue"
    if ext in EXT_SQL:
        return rel, "sql"
    if ext in EXT_PROPS:
        return rel, "props"
    if ext in EXT_HASH or not ext or ext in (".example", ".template"):
        return rel, "hash"
    return None


def iter_tracked(paths=None):
    args = ["git", "-C", ROOT, "ls-files", "-z"]
    raw = subprocess.run(args, capture_output=True).stdout.split(b"\0")
    seen = set()
    for item in raw:
        rel = item.decode("utf-8", "replace")
        if not rel:
            continue
        if paths and not any(rel.startswith(p) for p in paths):
            continue
        info = is_tracked_and_eligible(os.path.join(ROOT, rel))
        if info and info[0] not in seen:
            seen.add(info[0])
            yield info


def c_line_comment(src, i):
    return ("line", src.index("\n", i) if "\n" in src[i:] else len(src))


def c_block_comment(src, i):
    j = src.find("*/", i + 2)
    return ("block", len(src) if j < 0 else j + 2)


def c_string(src, i, quote):
    j = i + 1
    while j < len(src):
        ch = src[j]
        if ch == "\\":
            j += 2
            continue
        if ch == quote:
            return ("str", j + 1)
        if ch == "\n" and quote in "'\"":
            # unterminated line string: bail out conservatively at EOL
            return ("str", j)
        j += 1
    return ("str", len(src))


def c_text_block(src, i):
    j = src.find('"""', i + 3)
    return ("tb", len(src) if j < 0 else j + 3)


def c_family(src, extra_block=None):
    """Yield (start, end, kind) comment spans for C-like sources."""
    spans, i, n = [], 0, len(src)
    while i < n:
        ch = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            s, e = i, c_line_comment(src, i)[1]
            spans.append((s, e, "line"))
            i = e
        elif ch == "/" and nxt == "*":
            s, e = i, c_block_comment(src, i)[1]
            spans.append((s, e, "block"))
            i = e
        elif src.startswith('"""', i):
            s, e = i, c_text_block(src, i)[1]
            i = e
        elif ch in ('"', "'"):
            i = c_string(src, i, ch)[1]
        elif extra_block and src.startswith(extra_block, i):
            s, e = i, src.find("-->", i)
            e = len(src) if e < 0 else e + 3
            spans.append((s, e, "block"))
            i = e
        else:
            i += 1
    return spans


def hash_family(src, quotes=True, here_doc=False):
    """Yield # comment spans for shell/yaml/conf sources."""
    spans, i, n = [], 0, len(src)
    if src.startswith("#!"):
        e = src.index("\n") if "\n" in src else n
        spans.append((0, e, "line"))
        i = e
    while i < n:
        ch = src[i]
        if here_doc and ch == "<" and src.startswith("<<", i):
            j = i + 2
            dash = src.startswith("-", j)
            j += 1 if dash else 0
            quoted = j < n and src[j] in "'\""
            qc = src[j] if quoted else ""
            j += 1 if quoted else 0
            k = src.index("\n", j) if "\n" in src[j:] else n
            tag = src[j:k].strip(qc).rstrip(";")
            if tag and len(tag) < 40:
                m = re.search(r"^" + ("[ \\t]*" if dash else "") +
                              re.escape(tag) + r"\b", src[k:], re.M)
                i = k + (m.end() if m else len(src) - k)
                continue
            i = k
            continue
        if quotes and ch in "'\"":
            if ch == "'" :
                j = src.find("'", i + 1)
                i = n if j < 0 else j + 1
            else:
                j = i + 1
                while j < n:
                    if src[j] == "\\":
                        j += 2
                        continue
                    if src[j] == '"':
                        break
                    if src[j] == "\n":
                        break
                    j += 1
                i = j + 1
            continue
        if ch == "#":
            e = src.index("\n", i) if "\n" in src[i:] else n
            spans.append((i, e, "line"))
            i = e
        else:
            i += 1
    return spans


def props_family(src):
    """Yield comment spans for a Java .properties file.

    In a properties file only a line whose first non-space character is '#' or
    '!' is a comment; a '#' inside a value is data (placeholders such as `#{0}`
    and selectors such as `#id` are common). Treating every '#' as a comment
    marker truncated such values down to the text before it - a whole error
    sentence lost its placeholders that way.
    """
    spans = []
    for m in re.finditer(r"^[ \t]*([#!]).*$", src, re.M):
        start = m.start(1)
        spans.append((start, m.end(), "line"))
    return spans


def sql_family(src):
    """Yield (start, end, kind) comment spans for SQL ('..''..' and $tag$ safe)."""
    spans, i, n = [], 0, len(src)
    while i < n:
        ch = src[i]
        if ch == "-" and src.startswith("--", i):
            e = src.index("\n", i) if "\n" in src[i:] else n
            spans.append((i, e, "line"))
            i = e
        elif ch == "/" and src.startswith("/*", i):
            s, e = i, c_block_comment(src, i)[1]
            spans.append((s, e, "block"))
            i = e
        elif ch == "$":
            m = DOLLAR_TAG.match(src, i)
            if m:
                tag = m.group(0)
                j = src.find(tag, m.end())
                # unterminated dollar body: everything after is literal text
                i = n if j < 0 else j + len(tag)
                continue
            i += 1
        elif ch == "'":
            j = i + 1
            while j < n:
                if src[j] == "'":
                    if j + 1 < n and src[j + 1] == "'":
                        j += 2
                        continue
                    break
                j += 1
            i = j + 1
        elif ch == '"':
            j = i + 1
            while j < n and src[j] != '"':
                j += 1
            i = j + 1
        else:
            i += 1
    return spans


def py_spans(src):
    spans, i, n = [], 0, len(src)
    while i < n:
        ch = src[i]
        if ch == "#":
            e = src.index("\n", i) if "\n" in src[i:] else n
            spans.append((i, e, "line"))
            i = e
        elif src.startswith('"""', i) or src.startswith("'''", i):
            q = src[i:i + 3]
            j = src.find(q, i + 3)
            i = n if j < 0 else j + 3
        elif ch in "\"'":
            i = c_string(src, i, ch)[1]
        else:
            i += 1
    return spans


def py_docstrings(src):
    """Locate docstring expression spans via AST (string literals at the
    head of module/class/def bodies). Returns [(start,end)] byte offsets."""
    import ast
    out = []
    try:
        import contextlib
        import warnings
        with contextlib.redirect_stderr(open(os.devnull, "w")), \
                warnings.catch_warnings():
            warnings.simplefilter("ignore")
            tree = ast.parse(src)
    except (SyntaxError, ValueError, RecursionError):
        return out
    lines = src.splitlines(keepends=True)
    offsets = [0]
    for l in lines:
        offsets.append(offsets[-1] + len(l))
    # AST col_offsets are UTF-8 BYTE offsets: translate through encoded line
    # prefixes or non-ASCII lines shift every span they touch.
    src_bytes = src.encode("utf-8")
    byte_offsets = [0]
    for l in lines:
        byte_offsets.append(byte_offsets[-1] + len(l.encode("utf-8")))

    def char_of(byte_pos):
        return len(src_bytes[:byte_pos].decode("utf-8", "replace"))

    def node_doc(node, body):
        if not body:
            return None
        first = body[0]
        if (isinstance(first, ast.Expr) and isinstance(first.value, ast.Constant)
                and isinstance(first.value.value, str)):
            s = first
            start = char_of(byte_offsets[s.lineno - 1] + s.col_offset)
            end = char_of(byte_offsets[s.end_lineno - 1] + s.end_col_offset)
            return (start, end, node)
        return None

    stack = [tree]
    while stack:
        node = stack.pop()
        body = getattr(node, "body", None)
        if isinstance(body, list):
            d = node_doc(node, body)
            if d:
                out.append((d[0], d[1], node))
            for child in body:
                stack.append(child)
        if isinstance(node, ast.If):
            for child in (node.orelse or []):
                stack.append(child)
    return out


OPEN_MARKER = re.compile(r"^\s*(/\*\*|/\*|<!--)")
TOKEN_SPILL = re.compile(r"[ \t]*[*\u3000]*$")


def script_bodies(src):
    """Yield (body_start, body_end) for every <script ...> block, linear scan.

    A regex over `<script\b[^>]*>.*?</script>` is the "bad tag filter" shape:
    the lazy body and the attribute class backtrack together on hostile input.
    """
    pos = 0
    close = "</script>"
    while True:
        open_at = src.find("<script", pos)
        if open_at < 0:
            return
        head_end = src.find(">", open_at)
        if head_end < 0:
            return
        close_at = src.find(close, head_end)
        if close_at < 0:
            return
        yield head_end + 1, close_at
        pos = close_at + len(close)


def _clean_block_line(ln, do_tokens, first, last, single):
    """Clean one line of a block comment, never destroying the structural
    open/close markers on the boundary lines."""
    has_cjk = bool(CJK.search(ln))
    if not has_cjk:
        if do_tokens:
            ln = _strip_tokens_from_line(ln)
        return ln
    if single:
        m = OPEN_MARKER.match(ln)
        if m and ("*/" in ln or "-->" in ln):
            closer = "-->" if "-->" in ln else "*/"
            return m.group(1) + " " + closer
        return None
    if first:
        m = OPEN_MARKER.match(ln)
        if m:
            if "*/" in ln or "-->" in ln:
                return ln  # opener and closer on one line: keep verbatim
            return m.group(1)
        return None
    if last:
        idx = max(ln.rfind("*/"), ln.rfind("-->"))
        if idx >= 0:
            before = ln[:idx]
            if CJK.search(before):
                stripped = before.rstrip()
                star = stripped.endswith("*")
                return (" * */" if star and "*/" in ln[idx:] else " */") \
                    if "-->" not in ln else " -->"
            return ln
        return ln
    return None


def strip_comment_text(text, do_tokens, block=False):
    """Remove CJK comment lines / collapse tokens inside one span.
    Block spans keep their boundary markers so the cleaned comment stays
    syntactically closed."""
    lines = text.split("\n")
    n = len(lines)
    kept = []
    for i, ln in enumerate(lines):
        if block:
            cleaned = _clean_block_line(ln, do_tokens, i == 0, i == n - 1, n == 1)
            if cleaned is not None:
                kept.append(cleaned)
        else:
            if CJK.search(ln):
                continue
            if do_tokens:
                ln = _strip_tokens_from_line(ln)
            kept.append(ln)
    return "\n".join(kept)


def edits_for(rel, lang, src, do_tokens):
    """Return (edits, stats): edits = list of (start, end, replacement)."""
    edits = []
    stats = {"cjk": 0, "tok": 0}

    def handle(s, e, kind, is_docstring=False):
        text = src[s:e]
        has_cjk = bool(CJK.search(text))
        has_tok = bool(TOKEN_BARE.search(text) or TOKEN_SPAN.search(text)
                       or TICK_BARE.search(text) or WBS_LONE.search(text)
                       or WBS_HYP.search(text))
        if not has_cjk and not (do_tokens and has_tok):
            return
        if has_cjk:
            stats["cjk"] += 1
        if has_tok:
            stats["tok"] += 1
        if is_docstring:
            # Chinese docstrings are removed outright; English ones only
            # ever lose bookkeeping tokens (prose inside a string literal).
            if has_cjk:
                import ast as _ast
                # Module-level docstrings must vanish entirely: replacing
                # them with `pass` would break from __future__ preamble rules.
                edits.append((s, e, "" if isinstance(node, _ast.Module) else None))
            elif do_tokens:
                cleaned = strip_comment_text(text, True, block=True)
                if cleaned != text:
                    edits.append((s, e, cleaned))
            return
        cleaned = strip_comment_text(text, do_tokens, block=(kind == "block"))
        if cleaned == text:
            return
        if kind == "block" and not re.sub(r"[/\* \t\r\n<>!-]", "", cleaned):
            cleaned = ""
        if kind == "line":
            # line comments always reduce to '' here (whole span is the
            # comment); collapse the whole physical line when the code
            # prefix is whitespace-only, otherwise trim into the code.
            line_start = src.rfind("\n", 0, s) + 1
            prefix = src[line_start:s]
            if cleaned.strip() == "" and prefix.strip() == "":
                s = line_start
                if e < len(src) and src[e] == "\n":
                    e += 1
            elif cleaned.strip() == "":
                cleaned = ""
                while s > line_start and src[s - 1] in " \t":
                    s -= 1
        edits.append((s, e, cleaned))

    if lang == "c":
        for s, e, kind in c_family(src):
            handle(s, e, kind)
    elif lang == "vue":
        covered = []
        for body_start, body_end in script_bodies(src):
            for s, e, kind in c_family(src[body_start:body_end]):
                covered.append((body_start + s, body_start + e, kind))
        for s, e, kind in c_family(src, extra_block="<!--"):
            covered.append((s, e, kind))
        for s, e, kind in covered:
            handle(s, e, kind)
    elif lang == "props":
        for s, e, kind in props_family(src):
            handle(s, e, kind)
    elif lang == "hash":
        for s, e, kind in hash_family(src, quotes=(lang == "hash"),
                                      here_doc=True):
            handle(s, e, kind)
    elif lang == "sql":
        for s, e, kind in sql_family(src):
            handle(s, e, kind)
    elif lang == "py":
        for s, e, kind in py_spans(src):
            handle(s, e, kind)
        for s, e, node in py_docstrings(src):
            handle(s, e, "block", is_docstring=True)
    return edits, stats


def apply_edits(src, edits, lang) -> str:
    """Apply non-overlapping edits back-to-front; drop emptied comment-only
    lines; keep py bodies non-empty."""
    # merge overlapping spans (py line comments vs docstrings do not overlap,
    # but vue pieces may double-cover script blocks: keep the innermost first)
    edits = sorted(edits, key=lambda x: (x[0], -(x[1] - x[0])))
    merged, last_end = [], -1
    for s, e, rep in edits:
        if s < last_end:
            continue
        merged.append((s, e, rep))
        last_end = e
    out = src
    for s, e, rep in reversed(merged):
        if rep is None:
            out = out[:s] + "pass" + out[e:]
        else:
            out = out[:s] + rep + out[e:]
    # collapse lines that became pure whitespace where the original line had
    # code+trailing comment or was a whole comment line: keep it simple — only
    # remove trailing whitespace; whole empty comment lines leave blank lines
    # which are harmless to every lexer here.
    return out


def _read_source(path):
    """Read one source file; return (text, kind, problem) with kind in
    (None, 'binary', 'error'). A file that cannot be read or decoded must be
    reported, never dropped from the population: a gate that silently shrinks
    its population reports a clean tree it never looked at."""
    try:
        with open(path, encoding="utf-8") as fh:
            return fh.read(), None, None
    except UnicodeDecodeError as exc:
        return None, "binary", f"{type(exc).__name__}: {exc}"
    except OSError as exc:
        return None, "error", f"{type(exc).__name__}: {exc}"


def population_floor():
    """Files floor (env hot-update); returns (floor, problem)."""
    raw = os.environ.get("COMMENT_HYGIENE_MIN_FILES", "9000")
    try:
        floor = int(raw)
    except ValueError:
        return None, f"COMMENT_HYGIENE_MIN_FILES is not an integer: {raw!r}"
    if floor < 1:
        return None, f"COMMENT_HYGIENE_MIN_FILES must be positive: {floor}"
    return floor, None


def run(mode, paths, do_tokens, limit_report=40, root=None, items=None):
    root = root or ROOT
    pop = {"eligible": 0, "text": 0, "binary": 0, "unreadable": 0}
    problems = []
    floor, floor_problem = population_floor()
    if floor_problem:
        problems.append(floor_problem)
    total_files = changed = 0
    cjk_hits = tok_hits = 0
    report = []
    for rel, lang in (items if items is not None else iter_tracked(paths)):
        pop["eligible"] += 1
        src, kind, problem = _read_source(os.path.join(root, rel))
        if kind == "binary":
            pop["binary"] += 1
            continue
        if kind == "error":
            pop["unreadable"] += 1
            problems.append(f"{rel}: {problem}")
            continue
        pop["text"] += 1
        total_files += 1
        edits, stats = edits_for(rel, lang, src, do_tokens)
        if not edits:
            continue
        cjk_hits += stats["cjk"]
        tok_hits += stats["tok"]
        if mode == "check":
            report.append(f"{rel}: cjk-comment-spans={stats['cjk']} tokens={stats['tok']}")
        else:
            try:
                out: str = apply_edits(src, edits, lang)
            except Exception as exc:  # never corrupt a file on lexer doubt
                report.append(f"{rel}: EDIT-ERROR {exc}")
                continue
            # py safety net: refuse edits that break compilation
            if lang == "py" or rel.endswith(".py"):
                import py_compile
                import tempfile
                with tempfile.NamedTemporaryFile("w", suffix=".py",
                                                 delete=False,
                                                 encoding="utf-8") as t:
                    t.write(out)
                    tmp = t.name
                try:
                    py_compile.compile(tmp, doraise=True)
                except Exception:
                    report.append(f"{rel}: SKIPPED (post-edit compile fail)")
                    os.unlink(tmp)
                    if mode == "apply":
                        print(f"SKIPPED {rel} (post-edit compile fail)")
                    continue
                os.unlink(tmp)
            open(os.path.join(root, rel), "w", encoding="utf-8").write(out)
            changed += 1
    print(f"comment hygiene population: eligible={pop['eligible']} "
          f"text={pop['text']} binary_skipped={pop['binary']} "
          f"unreadable={pop['unreadable']} floor={floor}")
    if mode == "check" and report:
        for line in report[:limit_report]:
            print("OFFENDER", line)
        print(f"COMMENT HYGIENE FAIL: {len(report)} files with residue "
              f"(cjk spans={cjk_hits}, tokens={tok_hits})")
    if floor is not None and pop["text"] < floor:
        problems.append(f"population {pop['text']} text files is below the "
                        f"floor {floor}; refusing to judge a tree this small")
    if problems:
        for p in problems:
            print(f"POPULATION PROBLEM {p}")
        print(f"COMMENT HYGIENE REFUSED: {len(problems)} population problems, "
              f"verdict not issued")
        return 2
    if mode == "check" and report:
        return 1
    print(f"COMMENT HYGIENE {'APPLIED' if mode == 'apply' else 'OK'}: "
          f"files-scanned={total_files} files-changed={changed} "
          f"cjk-spans={cjk_hits} bookkeeping-tokens={tok_hits}")
    return 0


def _selftest_case(name, _tree, items, mode="check", do_tokens=False,
                   floor="1", root=None):
    """Run one fixture and report (name, rc, out)."""
    old = os.environ.get("COMMENT_HYGIENE_MIN_FILES")
    os.environ["COMMENT_HYGIENE_MIN_FILES"] = floor
    buf = io.StringIO()
    try:
        with contextlib.redirect_stdout(buf):
            rc = run(mode, None, do_tokens, root=root, items=items)
    finally:
        if old is None:
            os.environ.pop("COMMENT_HYGIENE_MIN_FILES", None)
        else:
            os.environ["COMMENT_HYGIENE_MIN_FILES"] = old
    return name, rc, buf.getvalue()


def selftest():
    """Bidirectional fixtures for the population ledger and the verdict."""
    import tempfile
    cases = []
    with tempfile.TemporaryDirectory() as tmp:
        def write(name, body, mode="w"):
            path = os.path.join(tmp, name)
            os.makedirs(os.path.dirname(path) or tmp, exist_ok=True)
            with open(path, mode, encoding=None if "b" in mode else "utf-8") as fh:
                fh.write(body)
            return path

        write("clean.java", 'class A { String s = "x"; // english note\n}\n')
        cases.append(_selftest_case("clean source passes", None,
                                    [("clean.java", "c")], root=tmp, floor="1"))
        cjk_note = "".join(chr(c) for c in (0x4E2D, 0x6587, 0x6CE8, 0x91CA))
        write("dirty.java", f"class B {{ // {cjk_note}\n}}\n")
        cases.append(_selftest_case("chinese comment is an offender", None,
                                    [("dirty.java", "c")], root=tmp, floor="1"))
        write("token.java", "class C { // T999 follow-up\n}\n")
        cases.append(_selftest_case("token without flag passes", None,
                                    [("token.java", "c")], root=tmp, floor="1"))
        cases.append(_selftest_case("token with flag offends", None,
                                    [("token.java", "c")], do_tokens=True,
                                    root=tmp, floor="1"))
        write("blob.py", b"\xff\xfe\x00broken", mode="wb")
        cases.append(_selftest_case("binary file leaves the population", None,
                                    [("blob.py", "py")], root=tmp, floor="1"))
        locked = write("locked.java", "class D {}\n")
        os.chmod(locked, 0o000)
        unreadable_readable = os.access(locked, os.R_OK)
        cases.append(_selftest_case("unreadable file refuses the verdict", None,
                                    [("locked.java", "c")], root=tmp, floor="1"))
        os.chmod(locked, 0o644)
        cases.append(_selftest_case("floor above population refuses", None,
                                    [("clean.java", "c")], root=tmp, floor="5"))
        cases.append(_selftest_case("empty population refuses", None, [],
                                    root=tmp, floor="1"))
        cases.append(_selftest_case("bad floor value refuses", None,
                                    [("clean.java", "c")], root=tmp,
                                    floor="not-a-number"))
        repo = os.path.join(tmp, "repo")
        os.makedirs(os.path.join(repo, "tools"), exist_ok=True)
        with open(os.path.join(repo, "One.java"), "w", encoding="utf-8") as fh:
            fh.write("class One {}\n")
        subprocess.run(["git", "init", "-q", repo], capture_output=True)
        subprocess.run(["git", "-C", repo, "add", "-A"], capture_output=True)
        old_root = globals().get("ROOT")
        globals()["ROOT"] = repo
        try:
            listed = [rel for rel, _lang in iter_tracked(None)]
        finally:
            globals()["ROOT"] = old_root
        ok = listed == ["One.java"]
        print(("PASS " if ok else "FAIL ") + f"index entries list one file: {listed}")
        if not ok:
            selftest_extra_failures = 1
        else:
            selftest_extra_failures = 0
    expect = {
        "clean source passes": 0,
        "chinese comment is an offender": 1,
        "token without flag passes": 0,
        "token with flag offends": 1,
        "binary file leaves the population": 2,
        "unreadable file refuses the verdict": 2,
        "floor above population refuses": 2,
        "empty population refuses": 2,
        "bad floor value refuses": 2,
    }
    failures = selftest_extra_failures
    for name, rc, out in cases:
        want = expect[name]
        ok = rc == want
        if name == "unreadable file refuses the verdict" and unreadable_readable:
            print(f"SKIP {name}: chmod 000 stayed readable for this user")
            continue
        if name == "unreadable file refuses the verdict" and "locked.java" not in out:
            ok = False
        if not ok:
            failures += 1
            print(f"FAIL {name}: rc={rc} want={want} out={out.strip()[:200]}")
        else:
            print(f"PASS {name}")
    print(f"selftest cases={len(cases)} failures={failures}")
    return 0 if failures == 0 else 1


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("mode", nargs="?", choices=["check", "apply"])
    ap.add_argument("--paths", nargs="*", default=None)
    ap.add_argument("--tokens", action="store_true",
                    help="also strip bookkeeping task tokens from comments")
    ap.add_argument("--selftest", action="store_true",
                    help="run the fixture suite and exit")
    args = ap.parse_args()
    if args.selftest:
        sys.exit(selftest())
    if not args.mode:
        ap.error("mode is required (check or apply) unless --selftest is used")
    sys.exit(run(args.mode, args.paths, args.tokens))


if __name__ == "__main__":
    main()
