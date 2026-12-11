#!/usr/bin/env bash
# testPike dev-stack service launcher — one service = one JVM (java -jar hosting).
# Single source for launch/stop/jar-build semantics (R40): ops scripts and
# verification harnesses consume this file, no second copy of the logic.
#
# Why: `mvn spring-boot:run` keeps an extra host JVM (~250-400M) per service
# solely to supervise the forked app child. Direct `java -jar` hosting drops
# the host; unit semantics (auto-restart, log location, port, JVM dev flags)
# are unchanged.
#
# Credential red line: callers must `source .env` (or the slot env) before
# invoking; nothing here inlines or echoes secrets.

# Jar naming authority: target/testpike-<module>-*.jar (plain jar excluded).
# Ports default to the AGENTS.md port table and accept env overrides so
# chain-slot runs (slot env exports *_PORT) reuse the same launcher.
# REPO_ROOT falls back to this file's own repo so sourcing this launcher
# alone is safe (the former silent-dependency form produced "cd: null
# directory" and a false "launched" line when the caller left it unset).
REPO_ROOT="${REPO_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"

# Per-module JVM flags. One ceiling for every service is wrong in both
# directions: a bare JVM reserves 1/4 of the guest (3.6 GiB of this 14 GB WSL
# balloon) no matter what the service does, while the modules differ by an
# order of magnitude in what they actually hold. Live heaps measured during a
# full-spectrum window: api 36, mock 67, admin 105, core 175, ai-service 245
# MiB. The ceilings below leave 2-4x the measured working set, and the whole
# stack's worst case becomes ~3.3 GiB instead of 18 GiB unbounded.
# Precedence: TP_JAVA_OPTS_<MODULE> > TP_JAVA_OPTS > TP_JVM_XMX_MB_<MODULE> >
# TP_JVM_XMX_MB > these defaults. Both raw overrides are deliberate acts:
# raise one when a window proves the module's ceiling short (e.g.
# big-document extraction), never as a blanket shrug. The budget keys carry
# only the number (MB, 256..4096) so an install sizes every JVM from one
# .env face without spelling flags; hot update = edit .env, then restart
# the stack. An out-of-range value refuses the launch before java starts.
TP_JAVA_COMMON="${TP_JAVA_COMMON:--XX:TieredStopAtLevel=1}"
TP_JVM_XMX_FLOOR=256
TP_JVM_XMX_CEIL=4096
TP_JVM_STACK_MODULES="admin api core ai-service mock-server"

tp_xmx_guard() { # value key-literal module -> 0 when a usable heap budget
    local value="$1" key="$2" module="$3"
    case "$value" in
        ''|*[!0-9]*) : ;;
        *) [ "$value" -ge "$TP_JVM_XMX_FLOOR" ] && [ "$value" -le "$TP_JVM_XMX_CEIL" ] && return 0 ;;
    esac
    printf 'JVM heap budget refused for %s: key %s is set to "%s", outside the supported range %s-%s MB. Fix the value in the install .env (repo .env, or the chain slot env file for parallel chains), then restart the stack (the window recipe or tools/ops/e2e_slot_stack.sh) to apply it. Unsetting both TP_JVM_XMX_MB and TP_JVM_XMX_MB_<MODULE> restores the shipped per-module defaults.\n' \
        "$module" "$key" "$value" "$TP_JVM_XMX_FLOOR" "$TP_JVM_XMX_CEIL" >&2
    return 1
}

tp_java_opts_for() { # module -> JVM flags for that module's JVM
    local module="$1" key override xkey xmx
    key="TP_JAVA_OPTS_$(printf '%s' "$module" | tr 'a-z-' 'A-Z_')"
    override="${!key:-}"
    if [ -n "$override" ]; then printf '%s' "$override"; return; fi
    if [ -n "${TP_JAVA_OPTS:-}" ]; then printf '%s' "$TP_JAVA_OPTS"; return; fi
    xkey="TP_JVM_XMX_MB_$(printf '%s' "$module" | tr 'a-z-' 'A-Z_')"
    if [ -n "${!xkey:-}" ]; then
        tp_xmx_guard "${!xkey}" "$xkey" "$module" || return 8
        printf '%s' "$TP_JAVA_COMMON -Xmx${!xkey}m"; return
    fi
    if [ -n "${TP_JVM_XMX_MB:-}" ]; then
        tp_xmx_guard "$TP_JVM_XMX_MB" "TP_JVM_XMX_MB" "$module" || return 8
        printf '%s' "$TP_JAVA_COMMON -Xmx${TP_JVM_XMX_MB}m"; return
    fi
    case "$module" in
        # Request/response bridge: controllers plus Feign pass-through, no
        # large in-memory buffers. 105 MiB measured, 512 MiB ceiling.
        admin)       printf '%s' "$TP_JAVA_COMMON -Xms128m -Xmx512m" ;;
        # Open API surface: thin routing and DTO mapping, 36 MiB measured.
        api)         printf '%s' "$TP_JAVA_COMMON -Xms128m -Xmx384m" ;;
        # Business services, schedulers and report assembly: 175 MiB measured,
        # needs headroom for Excel/JSON assembly under load.
        core)        printf '%s' "$TP_JAVA_COMMON -Xms256m -Xmx1g" ;;
        # LLM orchestration and document parsing: 245 MiB measured; large
        # prompts and extraction payloads are the one place this stack grows.
        ai-service)  printf '%s' "$TP_JAVA_COMMON -Xms256m -Xmx1g" ;;
        # Stub responses and resident load: 67 MiB measured.
        mock-server) printf '%s' "$TP_JAVA_COMMON -Xms128m -Xmx384m" ;;
        # Unknown module: middle of the road rather than a 3.6 GiB ceiling.
        *)           printf '%s' "$TP_JAVA_COMMON -Xms256m -Xmx1g" ;;
    esac
}

# Budget ledger for install-side reporting (resource_tiers.py consumes it):
# one "module mb" row per JVM service of a stack, resolved through the SAME
# tp_java_opts_for precedence above — never a second copy of the numbers
# (R40). A module whose budget key is refused prints "module refused" so
# the ledger reports the refusal honestly instead of folding it to a value.
tp_jvm_budget_ledger() {
    local m opts v unit
    for m in $TP_JVM_STACK_MODULES; do
        if ! opts=$(tp_java_opts_for "$m" 2>/dev/null); then
            printf '%s refused\n' "$m"
            continue
        fi
        v=$(printf '%s' "$opts" | sed -n 's/.*-Xmx\([0-9][0-9]*\)\([gm]\).*/\1\2/p' | head -1)
        unit="${v##*[0-9]}"
        v="${v%[gm]}"
        [ "$unit" = "g" ] && v=$((v * 1024))
        printf '%s %s\n' "$m" "${v:-unknown}"
    done
}

# Continuous-log governance : one service = one role log, and every
# append-only log gets a capped archive roll instead of a history-wiping
# truncate. Paths/rolling logic single-sourced here (R40) — ops scripts and
# the startup self-check all consume these, no second copy.
# shellcheck source=log_roll.sh
. "$(dirname "${BASH_SOURCE[0]}")/log_roll.sh"
tp_svc_log_path() { # role -> per-role service log path (slot overlay honored)
    # Slot identity is part of the name: a chain slot that wrote its role log
    # into the shared /tmp/testpike-svc-<role>.log made attribution impossible
    # (two chains appending one file = the noise ledger cannot name the owner
    # of a signature). slot0 keeps the historic name so the main stack and the
    # ledger baseline stay stable; every other slot gets a "-slot<N>" suffix,
    # still matched by the ledger's "/tmp/testpike-svc-*.log" glob family.
    # Identity source is the chain env key TP_CHAIN_SLOT (never a hardcoded
    # slot number here, R48); TP_SVC_LOG_DIR remains the directory override.
    local _slot="${TP_CHAIN_SLOT:-0}"
    if [ "$_slot" = "0" ]; then
        echo "${TP_SVC_LOG_DIR:-/tmp}/testpike-svc-$1.log"
    else
        echo "${TP_SVC_LOG_DIR:-/tmp}/testpike-svc-$1-slot${_slot}.log"
    fi
}

tp_module_version() { # module -> reactor version declared for it ("" when unreadable)
    local pom="$REPO_ROOT/$1/pom.xml" version=""
    [ -f "$pom" ] && version="$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$pom" | head -1)"
    if [ -z "$version" ] && [ -f "$REPO_ROOT/pom.xml" ]; then
        version="$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$REPO_ROOT/pom.xml" | head -1)"
    fi
    printf '%s' "$version"
}

tp_jar() { # module -> jar path ("" when absent); absolute so every launch
    # channel resolves the jar regardless of the caller's working directory
    # (2026-11-04 evidence: relative paths broke "Unable to access jarfile"
    # when the mock-server unit was re-launched from a different cwd).
    #
    # Resolution rule: the reactor version owns the artifact, never the filename
    # order. A leftover jar from a previous version used to shadow the current
    # build ("ls | head -1" picked 0.1.0 over 0.2.0), so services booted code
    # from before the version bump and the freshness gate rebuilt the current
    # jar and then resolved the stale one again. Version first, newest artifact
    # as fallback when no version can be read.
    local module="$1" version jar candidates
    candidates="$(ls "$REPO_ROOT/$module"/target/testpike-"$module"-*.jar 2>/dev/null | grep -v '\.original$')"
    [ -n "$candidates" ] || return 0
    version="$(tp_module_version "$module")"
    if [ -n "$version" ]; then
        jar="$(printf '%s\n' "$candidates" | grep -F -- "-$version.jar" | head -1)"
        if [ -n "$jar" ]; then printf '%s\n' "$jar"; return 0; fi
        echo "JAR_VERSION_ABSENT $module: no artifact for version $version, falling back to the newest jar" >&2
    fi
    printf '%s\n' "$candidates" | xargs -r ls -t 2>/dev/null | head -1
}

tp_ensure_jar() { # module -> prints jar path on stdout ONLY (status notes go to stderr so callers can capture the path cleanly)
    local jar
    jar="$(tp_jar "$1")"
    if [ -n "$jar" ]; then
        # Freshness gate: rebuild when any module source (or the shared common/)
        # is newer than the packaged jar. The old check only built a MISSING jar,
        # so a present-but-stale one booted as-is and the whole verification
        # window ran on old code (R46: stale services void results; observed on
        # slot3 2026-11-06 — core jar 01:41 vs core-side commit 05:37).
        if [ -n "$(find "$REPO_ROOT/$1/src" "$REPO_ROOT/common/src" -type f \
                \( -name '*.java' -o -name '*.xml' -o -name '*.yml' -o -name '*.yaml' -o -name '*.properties' \) \
                -newer "$jar" -print -quit 2>/dev/null)" ]; then
            echo "JAR_STALE $1: sources newer than $jar, rebuilding" >&2
            jar=""
        else
            echo "JAR_PRESENT $1=$jar" >&2; echo "$jar"; return 0
        fi
    fi
    echo "JAR_BUILD $1: mvn -pl $1 -am package -DskipTests" >&2
    ( cd "$REPO_ROOT" && mvn -q -pl "$1" -am package -DskipTests ) || return 1
    ( cd "$REPO_ROOT" && python3 tools/ops/jar_manifest.py write "$REPO_ROOT" "$1" >/dev/null 2>&1 ) \
      || echo "MANIFEST-WRITE-WARN $1 (gates fall back to mtime conjunctive)" >&2
    tp_jar "$1"
}

# Mock traffic plane launch defaults. The loader serves EVERY published space
# when no handle is named (multi-space mode), which is what the platform
# promises: a space published on the mock pages must answer on the traffic
# plane without touching any launcher. Naming one handle through
# TP_RESIDENT_SPACE_KEY switches the plane back to the historical single-space
# mode and every other space answers 503 "no rule snapshot pinned" — that is
# only ever correct for a fixture window that deliberately isolates one space,
# never for the resident plane (field report: a resident plane started with a
# pinned fixture handle made the cards of every other space dead).
# One injection helper feeds both launch channels (nohup and transient unit)
# so a unit-launched mock server gets the same defaults without a second copy
# of the logic.
tp_mock_default_args() { # [already-passed extra args...] -> one flag per line
    case "$*" in
        *mock.load.space-key*) : ;;
        *) # An explicitly named space keeps the historical single-space mode;
           # otherwise the loader polls every published space (multi-space).
           if [ -n "${TP_RESIDENT_SPACE_KEY:-}" ]; then
               printf '%s\n' "--testpike.mock.load.space-key=${TP_RESIDENT_SPACE_KEY}"
           fi ;;
    esac
    case "$*" in
        *mock.load.core-base-url*) : ;;
        *) printf '%s\n' "--testpike.mock.load.core-base-url=${TP_CORE_BASE:-http://localhost:8083}" ;;
    esac
}

tp_start() { # module port logfile [extra spring args...]
    local module="$1" port="$2" log="$3"; shift 3
    if [ "$module" = "mock-server" ]; then
        local -a _mock_defaults=()
        mapfile -t _mock_defaults < <(tp_mock_default_args "$@")
        set -- "$@" "${_mock_defaults[@]}"
    fi
    local jar boot_anchor
    [ -d "$REPO_ROOT" ] || { echo "LAUNCH_ABORT REPO_ROOT invalid: $REPO_ROOT" >&2; return 1; }
    # nohup children inherit the caller's environment, so the presence check
    # runs here (the transient-unit path checks inside ExecStart instead, where
    # its own layered env is authoritative).
    tp_precheck_required_env "$module" || return 1
    tp_precheck_port_free "$module" "$port" || return 1
    boot_anchor="$(tp_log_anchor "$log")"
    jar="$(tp_ensure_jar "$module")" || return 1
    [ -n "$jar" ] || { echo "LAUNCH_ABORT $module produced no jar" >&2; return 1; }
    # Heap-budget rc gate: command substitution alone would swallow a
    # refusal (tp_java_opts_for rc=8) and boot java with NO cap — fail-open.
    local jvm_opts
    jvm_opts="$(tp_java_opts_for "$module")" \
        || { echo "LAUNCH_ABORT $module JVM heap budget refused (see message above)" >&2; return 1; }
    ( cd "$REPO_ROOT" && nohup java $jvm_opts -jar "$jar" \
        --server.port="$port" "$@" >> "$log" 2>&1 & )
    echo "$module launched via jar (port=$port log=$log jar=$jar)"
    sleep 2
    pgrep -f "java .*-jar .*testpike-${module}-" >/dev/null \
      || { echo "LAUNCH_ABORT $module java process died within 2s (see $log)" >&2; return 1; }
    tp_wait_boot "$module" "$port" "$log" "$boot_anchor"
}

tp_port_pid() { # port -> owning pids (authoritative stop target: never kill by cmdline guess)
    ss -ltnp 2>/dev/null | grep -E ":$1\b" | grep -oP 'pid=\K[0-9]+' | sort -u
}

# --- boot verdict single source (startup-failure root cure, R53 family) -----------------
# Why: the old success criterion was "alive 2s after spawn" plus the DONE line the
# caller prints. A dev JVM can stay up 5-30s, then log APPLICATION FAILED TO START
# and exit — every restart recipe still reported success ("tail-line false green";
# measured 2026-11-05: two waves, five dead services, all tail lines passed).
# Now every launch channel: pre-check port + required config keys, then scan ONLY
# the bytes appended since this boot started (byte anchor, so a shared log file
# like tick-live never leaks a previous run's verdict) until health returns 200 or
# a failure signature names the service with its reason lines.
tp_log_anchor() { stat -c %s "$1" 2>/dev/null || echo 0; }

tp_new_log_slice() { # log anchor -> only bytes appended after that anchor
    tail -c +"$(( ${2:-0} + 1 ))" "$1" 2>/dev/null
}

tp_liveness_ok() { # module [unit] -> 0 while the booting process/unit is still alive
    if [ -n "${2:-}" ]; then
        systemctl --user is-active "$2" >/dev/null 2>&1
    else
        pgrep -f "java .*-jar .*testpike-$1-" >/dev/null 2>&1
    fi
}

tp_precheck_port_free() { # module port -> abort when something already listens before boot
    local module="$1" port="$2" pid cwd
    for pid in $(tp_port_pid "$port"); do
        cwd="$(readlink "/proc/$pid/cwd" 2>/dev/null)"
        case "$cwd" in
            "$REPO_ROOT"|"$REPO_ROOT"/*)
                echo "PRECHECK_ABORT $module: port $port still held by this tree's pid $pid (restart flow must stop it first)" >&2 ;;
            *)
                echo "PRECHECK_ABORT $module: port $port held by foreign pid $pid ($cwd)" >&2 ;;
        esac
        return 1
    done
    return 0
}

# Values are NEVER echoed — only the missing key names are reported, so a config
# mistake can be fixed from .env without the log leaking a secret (credential red line).
tp_precheck_required_env() { # module -> names-only presence check of boot-critical keys
    local module="$1" key missing=""
    case "$module" in
        mock-server|frontend) return 0 ;;
    esac
    for key in DB_URL DB_USERNAME DB_PASSWORD RABBITMQ_HOST RABBITMQ_USERNAME RABBITMQ_PASSWORD REDIS_HOST; do
        [ -n "${!key:-}" ] || missing="$missing $key"
    done
    if [ -n "$missing" ]; then
        echo "PRECHECK_ABORT $module: required config keys absent from chain env:$missing (see $REPO_ROOT/.env; values are never logged)" >&2
        return 1
    fi
    return 0
}

# Ownership double-check for the green verdict (r200 defect account): health 200
# alone only proves "something answers on the port". A leftover JVM from an
# earlier window can hold the port and mask a failed restart as success.
# Unit channel: the answering pid must equal the unit's MainPID (authoritative
# ownership, same basis as the stop-side guard). Nohup channel has no unit, so
# the owner must match this tree's cwd, this module's cmdline, and have started
# within TP_BOOT_LSTART_GRACE_S of the verdict entry (an orphan is always older
# than the current boot). Unresolvable pid/pid-start reports BOOT_OWNER_UNKNOWN
# on stderr and never folds into a silent green.
tp_boot_owner_ok() { # module port unit boot_entry_epoch -> 0 when the port owner belongs to this launch
    local module="$1" port="$2" unit="$3" boot_entry="$4"
    local owners pid mainpid="" cwd start grace
    owners="$(tp_port_pid "$port")"
    if [ -z "$owners" ]; then
        echo "BOOT_OWNER_UNKNOWN $module port $port: owning pid not resolvable via ss" >&2
        return 0
    fi
    if [ -n "$unit" ]; then
        mainpid="$(systemctl --user show "$unit" -p MainPID --value 2>/dev/null)"
        for pid in $owners; do
            if [ -z "$mainpid" ] || [ "$mainpid" = "0" ] || [ "$pid" != "$mainpid" ]; then
                echo "BOOT_OWNER_MISMATCH $module port $pid answers but unit $unit MainPID=${mainpid:-none}" >&2
                return 1
            fi
        done
        return 0
    fi
    grace="${TP_BOOT_LSTART_GRACE_S:-30}"
    for pid in $owners; do
        cwd="$(readlink "/proc/$pid/cwd" 2>/dev/null)"
        case "$cwd" in
            "$REPO_ROOT"|"$REPO_ROOT"/*) ;;
            *) echo "BOOT_OWNER_MISMATCH $module port held by pid $pid cwd=${cwd:-unknown} (not this tree)" >&2; return 1 ;;
        esac
        if ! tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q "testpike-${module}-"; then
            echo "BOOT_OWNER_MISMATCH $module port held by pid $pid whose cmdline is not this module's jar" >&2
            return 1
        fi
        start="$(stat -c %Y "/proc/$pid" 2>/dev/null || true)"
        if [ -z "$start" ]; then
            echo "BOOT_OWNER_UNKNOWN $module pid $pid start time unreadable" >&2
            continue
        fi
        if [ "$start" -lt $((boot_entry - grace)) ]; then
            echo "BOOT_OWNER_MISMATCH $module pid $pid answered health but predates this boot (started $((boot_entry - start))s before verdict entry, grace ${grace}s) — stale JVM holding the port" >&2
            return 1
        fi
    done
    return 0
}

tp_wait_boot() { # module port log anchor [unit] -> BOOT_OK on health 200 owned by this launch; BOOT_FAIL names service + reason
    local module="$1" port="$2" log="$3" anchor="${4:-0}" unit="${5:-}"
    local deadline="${TP_BOOT_DEADLINE_S:-120}" health_path="${TP_HEALTH_PATH:-/actuator/health}"
    local elapsed=0 slice boot_entry
    boot_entry="$(date +%s)"
    while [ "$elapsed" -lt "$deadline" ]; do
        slice="$(tp_new_log_slice "$log" "$anchor")"
        if printf '%s\n' "$slice" | grep -q "APPLICATION FAILED TO START"; then
            echo "BOOT_FAIL $module (port $port): APPLICATION FAILED TO START — reason lines:" >&2
            printf '%s\n' "$slice" | grep -A 12 "APPLICATION FAILED TO START" >&2
            return 1
        fi
        if ! tp_liveness_ok "$module" "$unit"; then
            echo "BOOT_FAIL $module (port $port): process exited before health — last log lines:" >&2
            printf '%s\n' "$slice" | tail -12 >&2
            return 1
        fi
        if [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 \
                "http://localhost:${port}${health_path}" 2>/dev/null)" = "200" ]; then
            if ! tp_boot_owner_ok "$module" "$port" "$unit" "$boot_entry"; then
                echo "BOOT_FAIL $module (port $port): health answered by a process outside this launch — see BOOT_OWNER_MISMATCH line above" >&2
                return 1
            fi
            echo "BOOT_OK $module (port $port, health $health_path)"
            return 0
        fi
        sleep 2
        elapsed=$((elapsed + 2))
    done
    echo "BOOT_FAIL $module (port $port): health not green within ${deadline}s — last log lines:" >&2
    tp_new_log_slice "$log" "$anchor" | tail -12 >&2
    return 1
}

# --- transient-unit mode -----------------------------------------------------
# Why: nohup children share the caller's systemd scope; when the caller's unit
# retires, the scope control-group kill drains every forked JVM at once
# (slot1 stack drain, 2026-11-04 evidence: boot script main gone -> all four
# services and their sockets disappeared together). Resident per-service
# transient units keep each JVM's lifecycle independent from whoever boots it.
TP_SLOT_ENV="${TP_SLOT_ENV:-}"          # optional slot overlay file (absolute or repo-relative), layered on top of the tree .env

# Resolve this chain's slot env file (single source for the boot/restart recipes).
# chain_slot.py env-path refuses the main tree ON PURPOSE: slot 0 must never be
# issued a separate slot file. That refusal is not a missing configuration - the
# main chain's single configuration source is the repo .env itself, exactly what
# load_chain_env.sh loads (measured 2026-11-30: a main-chain window restore branch
# died on SLOT_ENV_MISSING because every recipe asked env-path and nothing else).
tp_resolve_slot_env() { # $1 = repo root; echoes the env file, rc=1 when none
    local _root="${1:?tp_resolve_slot_env needs the repo root}" _out
    _out="$(python3 "$_root/scripts/chain_slot.py" env-path --no-create 2>/dev/null || true)"
    if [ -n "$_out" ]; then printf '%s\n' "$_out"; return 0; fi
    if [ -f "$_root/.env" ] && [ ! -L "$_root/.env" ] \
       && grep -qE '^TP_CHAIN_SLOT=0$' "$_root/.env" 2>/dev/null; then
        printf '%s\n' "$_root/.env"; return 0
    fi
    return 1
}
# node resolution must not depend on the caller's PATH: the transient-unit
# environment is the systemd user manager's default PATH, which hides both
# nvm-style and ~/.local/bin installs (2026-11-04 evidence: the vite unit
# silently never spawned under a unit-run boot script).
if [ -z "${TP_NODE_BIN:-}" ]; then
    for _node_candidate in "$(command -v node 2>/dev/null)" \
                           "$HOME/.local/bin/node" /usr/local/bin/node /usr/bin/node; do
        [ -x "${_node_candidate:-}" ] && { TP_NODE_BIN="$_node_candidate"; break; }
    done
    TP_NODE_BIN="${TP_NODE_BIN:-}"
fi

tp_unit_name() { echo "tp-svc-$1-$2"; }

tp_start_unit() { # module port logfile [extra spring args...]
    local module="$1" port="$2" log="$3"; shift 3
    local unit jar boot_anchor
    [ -d "$REPO_ROOT" ] || { echo "LAUNCH_ABORT REPO_ROOT invalid: $REPO_ROOT" >&2; return 1; }
    # Slot-overlay leak guard (2026-11-18 evidence): a shell that exported
    # TP_SLOT_ENV=...slot6.env ran the MAIN-slot reload recipe; the value was
    # baked literally into every transient unit's ExecStart, so four main-chain
    # services served testpike_slot6 while the E2E fixtures wrote testpike —
    # reads silently saw zero rows. The overlay's slot number must equal THIS
    # chain's slot; a foreign one aborts the launch (fail-closed, never bake).
    if [ -n "${TP_SLOT_ENV:-}" ]; then
        local _ov_slot _cur_slot
        _ov_slot="$(basename "$TP_SLOT_ENV" | sed -nE 's/.*slot([0-9]+)\.env$/\1/p')"
        if [ -n "$_ov_slot" ]; then
            _cur_slot="${TP_CHAIN_SLOT:-}"
            [ -n "$_cur_slot" ] || _cur_slot="$(python3 "$REPO_ROOT/scripts/chain_slot.py" current_slot 2>/dev/null || true)"
            if [ -n "$_cur_slot" ] && [ "$_cur_slot" != "$_ov_slot" ]; then
                echo "LAUNCH_ABORT $module: TP_SLOT_ENV=slot${_ov_slot} but this chain is slot${_cur_slot} (leaked foreign overlay; unset TP_SLOT_ENV or load this chain's own)" >&2
                return 1
            fi
        fi
    fi
    unit="$(tp_unit_name "$module" "$port")"
    local _pid _cwd
    if systemctl --user is-active "$unit" >/dev/null 2>&1; then
        _pid="$(systemctl --user show "$unit" -p MainPID --value 2>/dev/null || echo 0)"
        _cwd="$(readlink "/proc/${_pid:-0}/cwd" 2>/dev/null || true)"
        if [ "$_pid" != "0" ] && [ -n "$_cwd" ] && [ "$_cwd" != "$REPO_ROOT" ]; then
            echo "$module unit $unit pid=$_pid runs from $_cwd — foreign tree, never restarted here" >&2
            return 0
        fi
        jar="$(tp_jar "$module")"
        # Second staleness axis: sources newer than the packaged jar. The
        # process-vs-jar compare alone misses the case where the unit booted
        # right after its jar was built and the worktree then moved on
        # (2026-11-29 evidence: core booted 02:50 with jar 02:49, a fix landed
        # 04:54 — "already active" would serve three stale hours of sources).
        # tp_ensure_jar owns the src-vs-jar gate and the rebuild (single
        # source, R40); once it returns a fresh jar the mtime compare below
        # naturally routes into the restart path.
        if [ -n "$jar" ] && [ -n "$(find "$REPO_ROOT/$module/src" "$REPO_ROOT/common/src" -type f \
                \( -name '*.java' -o -name '*.xml' -o -name '*.yml' -o -name '*.yaml' -o -name '*.properties' \) \
                -newer "$jar" -print -quit 2>/dev/null)" ]; then
            echo "$module sources newer than $jar — rebuilding via the freshness gate" >&2
            jar="$(tp_ensure_jar "$module")" || return 1
            [ -n "$jar" ] || { echo "LAUNCH_ABORT $module rebuild produced no jar" >&2; return 1; }
        fi
        if [ -n "$jar" ] && [ "$_pid" != "0" ] \
           && [ "$(stat -c %Y "$jar" 2>/dev/null || echo 0)" -gt "$(stat -c %Y "/proc/$_pid" 2>/dev/null || echo 0)" ]; then
            # Fresh-runtime guard: "active" is not "current". A unit that
            # booted before the jar under test was rebuilt serves stale
            # classes, and an in-place jar swap additionally breaks lazy
            # class loading — request threads died inside logback
            # (NoClassDefFoundError on PackagingDataCalculator) without ever
            # writing a response, so the L3 client hung to a fake
            # ReadTimeout (slot6, 2026-11-27: core booted 11:46, jar rebuilt
            # 12:35). Restart the tree-owned unit instead of skipping it.
            echo "$module unit stale (jar rebuilt after pid $_pid booted) — restarting $unit"
            tp_reseat_unit "$module" "$unit" "$jar" "$log" "$port"
            _rc=$?
            [ "$_rc" -eq 200 ] || return "$_rc"
        elif tp_probe_http "$port" "${TP_HEALTH_PATH:-/actuator/health}"; then
            echo "$module unit already active: $unit"
            return 0
        else
            # "active" is not "serving": a plane killed by a peer teardown is
            # still unreaped when the next fixture calls in, so probe the port
            # instead of returning a blind success (dead 18085 evidence above).
            echo "$module unit active but port $port not serving — restarting $unit"
            tp_reseat_unit "$module" "$unit" "$jar" "$log" "$port"
            _rc=$?
            [ "$_rc" -eq 200 ] || return "$_rc"
        fi
    fi
    tp_precheck_port_free "$module" "$port" || return 1
    tp_roll_if_needed "$log"   # fresh start boundary: archive oversized log instead of inheriting an unbounded file
    boot_anchor="$(tp_log_anchor "$log")"
    jar="$(tp_ensure_jar "$module")" || return 1
    [ -n "$jar" ] || { echo "LAUNCH_ABORT $module produced no jar" >&2; return 1; }
    # Configuration loading goes through the one authorized entry
    # (tools/ops/load_chain_env.sh: tree .env + identity/slot consistency
    # validation, fail-closed). The former inline "set -a; . ./.env" here both
    # bypassed that validation and hard-prefixed the slot overlay with "./",
    # which broke every absolute overlay path — the core unit then died inside
    # 2s before exec java, leaving an empty service log (2026-11-04 slot1 boot
    # evidence). The overlay is layered only when the file exists; a
    # repo-relative or absolute path both resolve correctly from REPO_ROOT.
    # The whole ExecStart body runs inside one redirected brace group: the
    # pre-check's PRECHECK_ABORT line must land in the SAME service log the
    # boot verdict reads — a journal-only message would make "read the log tail"
    # blind to exactly the failure class this rule exists to catch.
    systemd-run --user --collect --unit="$unit" /usr/bin/env bash -c \
        "{ cd '$REPO_ROOT' && . '$REPO_ROOT/tools/ops/load_chain_env.sh' && { [ -z '${TP_SLOT_ENV}' ] || [ ! -f '${TP_SLOT_ENV}' ] || . '${TP_SLOT_ENV}'; } && . '$REPO_ROOT/tools/ops/service_launcher.sh' && { tp_precheck_required_env '$module' || exit 9; } && { tp_jvm_opts=\$(tp_java_opts_for '$module') || exit 8; } && exec java \$tp_jvm_opts -jar '$jar' --server.port='$port' $*; } >> '$log' 2>&1" \
        >/dev/null 2>&1 || { echo "LAUNCH_ABORT $module transient unit spawn failed" >&2; return 1; }
    echo "$module launched via transient unit $unit (port=$port log=$log)"
    sleep 2
    systemctl --user is-active "$unit" >/dev/null \
      || { echo "LAUNCH_ABORT unit $unit not active (see $log)" >&2; return 1; }
    tp_wait_boot "$module" "$port" "$log" "$boot_anchor" "$unit"
}

# Port liveness probe for units that report "active". systemctl says a unit
# was not reaped, not that its socket answers: between SIGTERM delivery and
# systemd reaping (and after a peer-worker teardown kills a resident plane)
# is-active stays true while the port is already dead, so a blind success
# return folds a dead plane into a successful start (2026-12-10 evidence:
# mock unit booted 14:45:26, SIGTERM 14:46:05, launcher still returned
# "already active" rc=0 over a dead 18085).
tp_probe_http() { # port [path] -> 0 when the endpoint answers HTTP 200
    local port="$1" path="${2:-/}"
    [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 \
        "http://127.0.0.1:${port}${path}" 2>/dev/null)" = "200" ]
}

# Shared re-seat path for both staleness axes in tp_start_unit (jar moved on,
# or the port stopped answering): restart when the unit's ExecStart pins this
# jar, otherwise retire it so the caller launches fresh. rc 0/1 = restarted
# with the boot verdict reported; rc 200 = unit retired, relaunch requested.
tp_reseat_unit() { # module unit jar log port
    local module="$1" unit="$2" jar="$3" log="$4" port="$5" boot_anchor
    if [ -n "$jar" ] \
       && systemctl --user show "$unit" -p ExecStart --value 2>/dev/null | grep -qF "'$jar'"; then
        tp_roll_if_needed "$log"
        boot_anchor="$(tp_log_anchor "$log")"
        systemctl --user restart "$unit" >/dev/null 2>&1 \
          || { echo "LAUNCH_ABORT restart $unit failed (see $log)" >&2; return 1; }
        sleep 2
        tp_wait_boot "$module" "$port" "$log" "$boot_anchor" "$unit"
        return $?
    fi
    echo "$module unit $unit ExecStart pins a different jar — retiring it for a fresh launch"
    systemctl --user stop "$unit" >/dev/null 2>&1 || true
    systemctl --user reset-failed "$unit" >/dev/null 2>&1 || true
    return 200
}

# Resident mock-server on the transient-unit channel: a nohup launch shares
# the caller's cgroup, so a gateway restart or slot teardown silently drains
# the channel (defect 29 evidence, 2026-11). The unit keeps its lifecycle
# independent from whoever boots it; defaults are pinned through the same
# single-source injection helper as the nohup path.
tp_start_mock_unit() { # port [logfile] [extra spring args...]
    local port="$1"; shift
    local log="/tmp/testpike-svc-mock-server.log"
    [ "$#" -gt 0 ] && { log="$1"; shift; }
    local -a _mock_defaults=()
    # Defaults are computed against the caller's own flags so an explicitly
    # pinned space-key/core-base from a fixture never gets duplicated
    # (last-wins silently re-pointed resident planes in the mvn era).
    mapfile -t _mock_defaults < <(tp_mock_default_args "$@")
    tp_start_unit mock-server "$port" "$log" "${_mock_defaults[@]}" "$@"
}

# Demo fixture site (executor/serve_fixtures.py, port 8899 on purpose kept
# off the slot band by scripts/slot_topology.py). Windows must never launch
# it with a detached `setsid ... &` orphan (R57: no paired recycle at the
# creation point); the transient-unit channel gives ownership, log placement
# and a same-channel stop for the window-close reclaim.
tp_fixture_station_unit() { echo "tp-fixture-station-slot${TP_CHAIN_SLOT:-0}"; }

tp_start_fixture_station_unit() { # [port] -> idempotent bring-up on the unit channel
    local port="${1:-${TP_FIXTURE_SITE_PORT:-8899}}"
    local unit log deadline
    unit="$(tp_fixture_station_unit)"
    log="/tmp/testpike-fixture-station-slot${TP_CHAIN_SLOT:-0}.log"
    if curl -fsS -o /dev/null -m 2 "http://127.0.0.1:${port}/login"; then
        echo "STATION_ALIVE ${port} (no launch, existing owner kept)"
        return 0
    fi
    # A stale --collect unit can still hold the name; restart re-arms it.
    # The station reads its database handle from DB_TARGET_*/DB_PASSWORD, and a
    # systemd --user unit does not inherit this shell's environment, so the
    # chain configuration must be loaded inside the unit command itself (same
    # shape as the journey-window recipes that launch this script inline).
    systemd-run --user --collect --unit="$unit" \
        --working-directory="$REPO_ROOT" \
        /bin/bash -c "export PATH=/usr/local/bin:/usr/bin:/bin:\${PATH:-}; . tools/ops/load_chain_env.sh || exit 1; exec /usr/bin/python3 -u executor/serve_fixtures.py >> '$log' 2>&1" \
        || systemctl --user restart "$unit" >/dev/null 2>&1 || true
    deadline=$(( $(date +%s) + ${TP_FIXTURE_STATION_BOOT_S:-30} ))
    while [ "$(date +%s)" -lt "$deadline" ]; do
        if curl -fsS -o /dev/null -m 2 "http://127.0.0.1:${port}/login"; then
            echo "STATION_UP ${port} unit=$unit log=$log"
            return 0
        fi
        sleep 0.5
    done
    echo "STATION_REFUSED port=${port} unit=${unit}.service log=${log} boot_budget_s=${TP_FIXTURE_STATION_BOOT_S:-30} recipe=tools/ops/service_launcher.sh tp_start_fixture_station_unit" >&2
    return 1
}

tp_stop_fixture_station_unit() { # window-close reclaim, only this chain's unit name
    local unit; unit="$(tp_fixture_station_unit)"
    systemctl --user stop "$unit" >/dev/null 2>&1 || true
    echo "STATION_STOPPED ${unit}"
}

tp_start_vite_unit() { # port logfile
    local port="$1" log="$2" unit
    unit="tp-svc-vite-$port"
    if systemctl --user is-active "$unit" >/dev/null 2>&1; then
        # Same serving-probe contract as tp_start_unit: report a unit ready
        # only when its port answers, restart when it is unreaped but silent.
        if tp_probe_http "$port" "/"; then
            echo "vite unit already active: $unit"
            return 0
        fi
        echo "vite unit active but port $port not answering — restarting $unit"
        systemctl --user restart "$unit" >/dev/null 2>&1 \
          || { echo "LAUNCH_ABORT restart vite unit $unit failed (see $log)" >&2; return 1; }
        _vite_deadline=$(( $(date +%s) + ${TP_VITE_ACTIVE_PROBE_S:-30} ))
        while [ "$(date +%s)" -lt "$_vite_deadline" ]; do
            tp_probe_http "$port" "/" && { echo "vite unit recovered: $unit"; return 0; }
            sleep 1
        done
        echo "LAUNCH_ABORT vite unit $unit still not answering on port $port (see $log)" >&2
        return 1
    fi
    [ -n "$TP_NODE_BIN" ] || { echo "LAUNCH_ABORT node binary not resolved for vite unit" >&2; return 1; }
    [ -d "$REPO_ROOT/frontend" ] || { echo "LAUNCH_ABORT frontend dir missing under $REPO_ROOT" >&2; return 1; }
    # The transient unit does not inherit the caller's environment, and a
    # long-lived shell may still carry a foreign chain's exports. So the unit
    # loads its OWN chain configuration inside ExecStart (the one validated
    # entry, tools/ops/load_chain_env.sh), and the proxy targets are resolved
    # THERE: loader value (slot .env declares *_PORT) first, shipped defaults
    # second — never the caller's baked values. Without this a slot dev server
    # proxies into the MAIN chain's admin/api (journey-chain E2E hit exactly
    # this on 2026-11-05); baking the caller's ports re-introduced the same
    # class through the back door, which step 3 of the single-source task fixes.
    # Node deps and the vite config both live under frontend/ (package.json is
    # there), so the unit's cwd must be frontend/ — resolving node_modules/vite
    # from the repo root fails with MODULE_NOT_FOUND on every chain worktree
    # (the root node_modules is empty even on main; first slot4 boot hit it
    # on 2026-11-07). The chain-env loader is referenced by absolute path, so
    # the cwd change does not weaken the in-unit proxy-port resolution above.
    systemd-run --user --collect --unit="$unit" /usr/bin/env bash -c \
        "cd '$REPO_ROOT/frontend' && . '$REPO_ROOT/tools/ops/load_chain_env.sh' && exec env \
         TP_ADMIN_PORT=\"\${TP_ADMIN_PORT:-\${ADMIN_PORT:-8081}}\" \
         TP_API_PORT=\"\${TP_API_PORT:-\${API_PORT:-8082}}\" \
         '$TP_NODE_BIN' node_modules/vite/bin/vite.js --port '$port' --strictPort >> '$log' 2>&1" \
        >/dev/null 2>&1 || { echo "LAUNCH_ABORT vite unit spawn failed" >&2; return 1; }
    echo "vite launched via transient unit $unit (port=$port log=$log)"
    sleep 2
    systemctl --user is-active "$unit" >/dev/null \
        || { echo "LAUNCH_ABORT unit $unit not active (see $log)" >&2; return 1; }
}

# Wait (bounded) for one pid to truly disappear before its jar may be touched.
# Returns 0 when gone (or when there was no pid), 1 when the process is still
# alive after the bound. A JVM that survived the stop signal lazy-loads classes
# from the jar replaced under it and dies with NoClassDefFoundError, so every
# stop-then-rebuild recipe must gate on this before touching the artifact.
# Bound key SLOT_RESTART_EXIT_WAIT_S, shipped default 60s, hot-reloadable
# through the environment (no hardcoded budgets). A zombie counts as gone: its
# address space is already released, only the entry waits for the parent.
tp_wait_pid_gone() { # pid -> 0 gone within the bound, 1 still alive
    local pid="$1" waited=0 bound="${SLOT_RESTART_EXIT_WAIT_S:-60}" state
    case "$pid" in ""|0) return 0 ;; esac
    while [ -d "/proc/$pid" ]; do
        state="$(awk '{print $3}' "/proc/$pid/stat" 2>/dev/null || echo gone)"
        [ "$state" = "Z" ] && return 0
        if [ "$waited" -ge "$bound" ]; then return 1; fi
        sleep 1
        waited=$((waited + 1))
    done
    return 0
}

stop_port_by_owner() { # port [grace_seconds] -> graceful then force kill of the socket owner(s) THIS repo started
    local port="$1" grace="${2:-5}" pid cwd own
    # Remember the original owners: a JVM that has unbound its listening socket
    # mid-shutdown (graceful shutdown closes Tomcat first, then hangs on a
    # Redis/Rabbit shutdown hook) disappears from ss output while still alive,
    # and the next launch races a living predecessor — measured on 2026-11-06
    # when a core restart reported DONE while the old JVM lingered and the new
    # instance shut itself down one second after start.
    local owners=""
    for pid in $(tp_port_pid "$port"); do
        cwd="$(readlink "/proc/$pid/cwd" 2>/dev/null)"
        case "$cwd" in
            "$REPO_ROOT"|"$REPO_ROOT"/*) owners="$owners $pid" ;;
            *)
                echo "STOP_REFUSED port $port pid $pid belongs to another worktree ($cwd); this chain must not kill it" >&2
                return 1 ;;
        esac
    done
    for pid in $owners; do kill "$pid" 2>/dev/null; done
    sleep "$grace"
    for pid in $(tp_port_pid "$port"); do
        cwd="$(readlink "/proc/$pid/cwd" 2>/dev/null)"
        case "$cwd" in
            "$REPO_ROOT"|"$REPO_ROOT"/*) kill -9 "$pid" 2>/dev/null ;;
            *) echo "STOP_REFUSED port $port still held by foreign pid $pid ($cwd)" >&2; return 1 ;;
        esac
    done
    # Reap the remembered owners regardless of socket state, up to 15s.
    for pid in $owners; do
        local waited=0
        while kill -0 "$pid" 2>/dev/null && [ "$waited" -lt 15 ]; do
            [ "$waited" -ge "$grace" ] && kill -9 "$pid" 2>/dev/null
            sleep 1
            waited=$((waited + 1))
        done
        if kill -0 "$pid" 2>/dev/null; then
            echo "STOP_ABORT port $port owner pid=$pid survived SIGKILL (unkillable; refusing false-green restart)" >&2
            return 1
        fi
    done
    sleep 2
    pid="$(tp_port_pid "$port" | head -1)"
    [ -z "$pid" ] && return 0
    echo "STOP_ABORT port $port still held by pid=$pid" >&2
    return 1
}
