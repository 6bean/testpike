#!/usr/bin/env bash
# Shared slot-stack bootstrap for this chain's detached E2E windows (single
# source, R40: every window script consumes these helpers instead of copying
# the transient-unit recipe). Guarantees admin/core/api/ai-service + the vite
# preview of the built bundle are live on THIS chain's slot ports, never on
# another slot's: ports and unit names derive from the loaded chain env.
#
# Caller contract: REPO_ROOT set, `tools/ops/load_chain_env.sh` sourced, SLOT
# (the TP_CHAIN_SLOT key of the loaded env), LIVE (tick log) and WINDOW_TAG
# (log prefix) exported, and `say` defined by the caller.

# Single-source jar resolution: the pom version moved to 0.1.0-SNAPSHOT at the
# 2026-11-23 release cut, but several window scripts pinned the old literal
# name, so their staleness guards probed a leftover file — silent zero-hit
# (run_slot_pack) or hard FATAL (l3 probes). Version-agnostic by construction:
# newest repackaged jar under the role's target/.
role_jar() { # role -> absolute path of the current boot jar (empty when none)
  ls -t "$REPO_ROOT/$1"/target/testpike-$1-*.jar 2>/dev/null \
    | grep -Ev 'original|plain|sources' | head -1
}

# Fail loudly when a role's sources are newer than that same role's artifact.
# The comparison must be per-role: measuring every module against one jar both
# raises false reds (observed 2026-11-13: core sources vs the admin jar -> a
# freshly repacked core flagged stale, window preflight burned for nothing) and
# lets a genuinely stale module pass. Roles come from the caller (default = the
# three user-facing services); a requested role with no built jar is a red,
# never a silent pass.
check_jars_fresh() {
  local roles="$*" role jar newest rc=0 basis out mrc built
  [ -n "$roles" ] || roles="admin core api"
  for role in $roles; do
    jar="$(role_jar "$role")"
    if [ -z "$jar" ]; then
      say "$WINDOW_TAG: FAIL $role has no built jar under $role/target (package it first)"
      rc=1
      continue
    fi
    # Manifest-first: the sidecar written at successful `mvn package`
    # pins the exact build moment of these bytes; repackaged mtimes are not
    # evidence. Without a matching manifest the gate falls back to the
    # conjunctive mtime comparison and announces it on the verdict line.
    basis=""
    out="$(python3 "$REPO_ROOT/tools/ops/jar_manifest.py" check "$REPO_ROOT" "$role" "$jar" 2>/dev/null)"
    mrc=$?
    if [ "$mrc" -eq 0 ]; then
      built="${out##*built_at=}"; built="${built%% *}"
      basis=" manifest@${out##*head=}"
      newest="$(find "$REPO_ROOT/$role/src/main" -type f -newermt "@$built" 2>/dev/null | head -1)"
    else
      if [ "$mrc" -eq 2 ]; then basis=" (no build manifest; mtime conjunctive fallback)"
      else basis=" (manifest invalid for these bytes; mtime conjunctive fallback)"; fi
      newest="$(find "$REPO_ROOT/$role/src/main" -type f -newer "$jar" 2>/dev/null | head -1)"
    fi
    if [ -n "$newest" ]; then
      say "$WINDOW_TAG: FAIL $role jar stale vs $newest (build first, do not start the window on a stale jar)$basis"
      rc=1
    else
      say "$WINDOW_TAG: OK $role jar covers sources$basis"
    fi
  done
  if [ "$rc" -eq 0 ]; then
    echo "JARFRESH-EXIT=0 (fresh: $roles)"
  else
    echo "JARFRESH-EXIT=1"
  fi
  return $rc
}

# Reconcile this slot's RabbitMQ vhost + permissions before booting the stack.
# A slot released by a retired chain has its vhost deleted with the slot, so a
# window launched on a recycled slot died with AMQP reply-code 530 "vhost not
# found" (observed 2026-11-22 slot1: core unit flapped, window EXIT=3). The
# reconciler tool is owner-scoped and idempotent (PUT on an existing vhost is a
# no-op), so running it on every window start is free and closes the missing-
# bootstrap structural gap instead of relying on a manual step.
ensure_slot_mq_vhost() {
  if ! out="$(python3 "$REPO_ROOT/tools/ops/ensure_slot_vhost.py" 2>&1)"; then
    say "$WINDOW_TAG: FAIL mq vhost reconcile failed: $(echo "$out" | tail -1)"
    return 1
  fi
  say "$WINDOW_TAG: mq vhost $(echo "$out" | tr '\n' ' ')"
}

# Pure clock comparison: did <pid> start at/after the artifact's last write?
# Split from the port lookup so the self-test can pin both branches against
# a known pid (this shell) without depending on a booted stack.
_pid_is_current_against() { # pid jar -> 0 current, 1 superseded
  local pid="$1" jar="$2" elapsed started mtime jarbase
  elapsed=$(ps -o etimes= -p "$pid" 2>/dev/null | tr -d ' ')
  [ -n "$elapsed" ] || return 1
  # Identity before time: the process must actually run THIS jar file, not
  # merely have booted after the current jar's mtime (observed 2026-11-27:
  # tp-e2e-api-slot0's ExecStart pinned the retired 1.0.0 path; the JVM had
  # booted one minute after the fresh 0.1.0 jar landed, so the time check
  # alone read it "current" and the reswap was skipped indefinitely).
  jarbase="$(basename "$jar")"
  if ! tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -qF -- "$jarbase"; then
    return 1
  fi
  started=$(( $(date +%s) - elapsed ))
  mtime=$(stat -c %Y "$jar" 2>/dev/null) || return 1
  [ "$started" -ge "$mtime" ]
}

# The listener pid on a port. Owner comes from the PORT, never from a unit
# name: the same slot port may be served by the transient tp-e2e unit or by
# a service-form unit an earlier repair round started by hand (observed
# 2026-11-22 slot1: the superseded admin JVM sat behind tp-svc-admin-8181,
# so a unit-name lookup read "no process" and would pass a stale jar — this
# self-test's first shape — while the health probe still answered 200).
_role_port_pid() { # port -> pid (empty when none)
  ss -tlnpH "sport = :$1" 2>/dev/null | sed -n 's/.*pid=\([0-9][0-9]*\).*/\1/p' | head -1
}

# The systemd user unit that currently owns <pid>'s lifecycle: the last
# component of its cgroup path minus the type suffix. Transient units created
# with systemd-run --user live under the user manager's segment, so that
# basename is directly addressable by systemctl --user. Empty when the
# process sits on a segment/root itself (no addressable unit) or the cgroup is
# unreadable — the caller treats undecidable as "no owner unit", which keeps
# the nominal restart path and lets the pid-change assertion below catch any
# false green.
_pid_owner_unit() { # pid -> unit name (empty when none)
  local cg last
  cg=$(awk -F'::' '/^0::/{print $2}' "/proc/$1/cgroup" 2>/dev/null | tail -1)
  [ -n "$cg" ] || return 0
  last="${cg##*/}"
  case "$last" in
    *.service|*.scope) echo "${last%.*}" ;;
    *) echo "" ;;
  esac
}

# True when <pid> works inside THIS chain's tree (R47 owner check, the same
# cwd-equality form service_launcher's stop_port_by_owner uses). A unit whose
# process runs in another worktree is a conflict we report, never restart.
_pid_cwd_is_tree() { # pid -> 0 tree-owned, 1 foreign/undecidable
  local cwd
  cwd=$(readlink "/proc/$1/cwd" 2>/dev/null) || return 1
  case "$cwd" in
    "$REPO_ROOT"|"$REPO_ROOT"/*) return 0 ;;
    *) return 1 ;;
  esac
}

# True when the process LISTENING on the role port carries the current jar.
# A health 200 alone cannot prove that: a rebuild landing under a running
# process leaves the old binary on its open fd (observed 2026-11-22 slot1:
# admin booted 01:13 vs jar 02:46 -> window burned; then core served a
# deleted jar -> NoClassDefFoundError on every DB request while health kept
# answering). Undecidable (no pid found) counts as superseded, never as
# green — the restart path re-boots or fails loudly, which is cheaper than
# a window lost to a stale JVM mid-run.
_role_process_is_current() { # port jar -> 0 current, 1 superseded/unknown
  local pid
  pid=$(_role_port_pid "$1")
  [ -n "$pid" ] || return 1
  _pid_is_current_against "$pid" "$2"
}

# Two-sided fixture (R43: every detector branch must prove it fires).
# Deterministic half: this shell's own pid against two temp artifacts —
# older mtime -> current, future mtime -> superseded. Live half: when the
# slot's core port has a listener, probe the port-ownership path once.
e2e_slot_stack_selftest() {
  local rc=0 probe_dir started
  probe_dir="$(mktemp -d "${TMPDIR:-/tmp}/t294-stack-selftest.XXXXXX")"
  probe_dir="$(cd "$probe_dir" && pwd)"   # macOS-style /tmp symlink would break rm -rf guards
  trap 'rm -rf "$probe_dir"' RETURN
  started=$(date -d "$(ps -o lstart= -p $$ 2>/dev/null)" +%s 2>/dev/null) || started=$(( $(date +%s) - 60 ))
  : > "$probe_dir/current.jar"; : > "$probe_dir/superseded.jar"; : > "$probe_dir/retired.jar"
  touch -d "@$((started - 3600))" "$probe_dir/current.jar"
  touch -d "@$(( $(date +%s) + 120 ))" "$probe_dir/superseded.jar"
  touch -d "@$((started - 3600))" "$probe_dir/retired.jar"
  # Fixtures carry the jar name in their argv so the identity check sees the
  # process as running that exact jar. `bash -c CMD ARG` puts ARG in argv[2]
  # (visible in /proc/pid/cmdline); the sleep runs backgrounded because bash
  # would exec-optimize a final simple command and shed the argv. GNU sleep
  # itself rejects stray positional operands, so it must not receive them.
  ( exec bash -c 'sleep 60 & wait' "$probe_dir/current.jar" ) & cur_pid=$!
  ( exec bash -c 'sleep 60 & wait' "$probe_dir/superseded.jar" ) & sup_pid=$!
  ( exec bash -c 'sleep 60 & wait' "$probe_dir/retired.jar" ) & ret_pid=$!
  sleep 0.5   # let the subshells exec so /proc argv carries the jar name
  if _pid_is_current_against "$cur_pid" "$probe_dir/current.jar"; then
    say "SELFTEST: negative case clean (jar older than process -> current)"
  else
    say "SELFTEST: FAIL current jar read as superseded"; rc=1
  fi
  if _pid_is_current_against "$sup_pid" "$probe_dir/superseded.jar"; then
    say "SELFTEST: FAIL superseded jar read as current"; rc=1
  else
    say "SELFTEST: positive case fired (jar newer than process -> superseded)"
  fi
  if _pid_is_current_against "$ret_pid" "$probe_dir/current.jar"; then
    say "SELFTEST: FAIL process argv pins another jar yet read as current (identity branch silent)"; rc=1
  else
    say "SELFTEST: identity case fired (argv runs a different jar -> superseded despite older mtime)"
  fi
  for _fx in "$cur_pid" "$sup_pid" "$ret_pid"; do
    pkill -P "$_fx" 2>/dev/null
    kill "$_fx" 2>/dev/null
  done
  local core_pid
  core_pid=$(_role_port_pid "${CORE_PORT:-}")
  if [ -n "$core_pid" ]; then
    say "SELFTEST: live probe core port ${CORE_PORT} listener pid=$core_pid -> verdict $( _role_process_is_current "$CORE_PORT" "$(ls -t "$REPO_ROOT"/core/target/testpike-core-*.jar 2>/dev/null | grep -Ev 'original|plain|sources' | head -1)" && echo current || echo superseded )"
    local core_unit
    core_unit=$(_pid_owner_unit "$core_pid")
    if [ -n "$core_unit" ]; then
      say "SELFTEST: owner-unit derivation live: pid $core_pid sits under unit '$core_unit', tree-owned=$( _pid_cwd_is_tree "$core_pid" && echo yes || echo no )"
    else
      say "SELFTEST: FAIL owner-unit derivation empty for a live stack listener (pid $core_pid) — restart would target the nominal unit name again"; rc=1
    fi
  else
    say "SELFTEST: live probe skipped (nothing listening on core port ${CORE_PORT:-unset})"
  fi
  # Deterministic foreign-cwd fixture: a process working outside this tree
  # must read as NOT tree-owned, so the reswap path refuses to restart a
  # unit another chain's worktree holds (R47 owner discipline, both sides).
  local neg_pid
  ( cd / && exec sleep 3 ) & neg_pid=$!
  if _pid_cwd_is_tree "$neg_pid"; then
    say "SELFTEST: FAIL pid with cwd=/ read as tree-owned"; rc=1
  else
    say "SELFTEST: negative case clean (foreign cwd -> not tree-owned)"
  fi
  kill "$neg_pid" 2>/dev/null
  # Start-channel selection (R43 both sides): an unknown unit name can never be
  # persistent, and a unit that has an installed station fragment must read
  # persistent — otherwise the recipe re-launches a transient clone under the
  # same name and systemd refuses it, which is what cost two preflight attempts.
  # The oracle is the filesystem, independent of the systemctl-based probe.
  if [ "$(_runner_start_channel tp-e2e-runner-slot-zz-absent)" = transient ]; then
    say "SELFTEST: start-channel negative case clean (no fragment -> transient)"
  else
    say "SELFTEST: FAIL unknown unit read as persistent"; rc=1
  fi
  local _frag_file _installed_unit
  for _frag_file in "$HOME"/.config/systemd/user/tp-e2e-runner-slot*.service; do
    [ -f "$_frag_file" ] || continue
    _installed_unit="${_frag_file##*/}"; _installed_unit="${_installed_unit%.service}"
    break
  done
  if [ -n "$_installed_unit" ]; then
    local _ch
    _ch="$(_runner_start_channel "$_installed_unit")"
    if [ "$_ch" = persistent ]; then
      say "SELFTEST: start-channel positive case fired (installed station $_installed_unit -> persistent)"
    else
      say "SELFTEST: FAIL installed station $_installed_unit read as $_ch"; rc=1
    fi
  else
    say "SELFTEST: start-channel positive case skipped (no installed station unit in this user config)"
  fi
  return $rc
}

_quiesce_runner_for_reswap() { # park this slot's station while jars are swapped
  # The executor station heartbeats register/heartbeat/claim against the
  # backend ports on a fixed cadence. Restarting a role under it makes those
  # calls fail and the api side logs "downstream service unreachable" ERROR
  # storms (observed 2026-12-02 slot2: 3 signatures during a core jar swap,
  # R70 zero-residue duty). Stop the station only when it is live AND owned
  # by this worktree (R47 owner rule); ensure_backend_stack resumes it once
  # every role passes health.
  local unit="tp-e2e-runner-slot${SLOT}" pid
  pid=$(systemctl --user show "$unit.service" -p MainPID --value)
  [ "${pid:-0}" = "0" ] && return 0
  if ! _pid_cwd_is_tree "$pid"; then
    say "$WINDOW_TAG: runner $unit pid $pid is not owned by this tree — leaving it running (owner rule)"
    return 0
  fi
  systemctl --user stop "$unit.service" 2>/dev/null || true
  TP_RUNNER_QUIESCED=1
  say "$WINDOW_TAG: runner $unit parked for the jar swap (resumes after all roles pass health)"
}

_resume_runner_after_boot() { # undo _quiesce_runner_for_reswap, idempotent
  local unit="tp-e2e-runner-slot${SLOT}"
  [ "${TP_RUNNER_QUIESCED:-}" = "1" ] || return 0
  TP_RUNNER_QUIESCED=
  if [ "$(systemctl --user show "$unit.service" -p MainPID --value)" = "0" ]; then
    systemctl --user start "$unit.service" 2>/dev/null \
      || say "$WINDOW_TAG: runner $unit has no unit to start — ensure_executor_runner will launch it"
    say "$WINDOW_TAG: runner $unit resumed after the stack passed health"
  fi
  return 0
}

ensure_role() { # role port unit jar
  local role="$1" port="$2" unit="$3" jar="$4"
  # Log names come from the launcher's single-source derivation (R40): this
  # helper used to copy the "role + slot" shape inline, which drifted the
  # moment the derivation changed. The caller contract already sourced the
  # chain env, so TP_CHAIN_SLOT — the slot identity the derivation reads —
  # is present here by construction.
  # shellcheck source=service_launcher.sh
  . "$REPO_ROOT/tools/ops/service_launcher.sh"
  local log
  log="$(tp_svc_log_path "$role")"
  if [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "http://localhost:${port}/actuator/health")" = "200" ]; then
    if _role_process_is_current "$port" "$jar"; then
      say "$WINDOW_TAG: stack $role already green on $port (owner-untouched)"
      return 0
    fi
    say "$WINDOW_TAG: stack $role green on $port but the running JVM predates the current jar — reswapping before the window"
  fi
  # A transient unit can be loaded-but-unhealthy: it is still active after a
  # previous window rewrote its jar under the running JVM (health probe then
  # resets), or it lingers dead-but-loaded until --collect reaps it. Creating
  # the unit again with systemd-run fails with "already loaded or has a
  # fragment file" in both shapes, so restart first — idempotent for active
  # units and a plain boot for failed ones — and only fall back to creating
  # the transient unit when no unit object exists to restart.
  # Reswap shape (defect ticket, three parts):
  #  1. The restart target is the port OWNER's unit, resolved from the
  #     listening pid's cgroup — never the nominal tp-e2e name. Observed
  #     2026-11-22 slot1 r20: core@8183 was really held by tp-svc-core-8183,
  #     `restart tp-e2e-core-slot1` failed, the fallback systemd-run boot
  #     could not bind the occupied port, and the OLD process kept answering
  #     health 200 — a false green that only the pid-granular preflight
  #     caught, one full window late.
  #  2. A new transient unit is created only when NOTHING owns the port: if
  #     this tree owns an unrestartable unit, fail loudly instead of
  #     stacking a colliding second JVM on the same port.
  #  3. BOOT_OK requires the listener pid to have CHANGED and to carry the
  #     current jar; health 200 from the pre-restart pid is a hard red.
  local old_pid owner_unit restart_unit="$unit"
  _quiesce_runner_for_reswap
  old_pid=$(_role_port_pid "$port")
  if [ -n "$old_pid" ]; then
    owner_unit=$(_pid_owner_unit "$old_pid")
    if [ -n "$owner_unit" ] && _pid_cwd_is_tree "$old_pid"; then
      case "$owner_unit" in
        tp-svc-*|tp-e2e-*)
          restart_unit="$owner_unit"
          [ "$owner_unit" != "$unit" ] && \
            say "$WINDOW_TAG: stack $role port owner is unit $owner_unit (pid $old_pid, this tree) — restarting the owner, not the nominal $unit"
          ;;
        *)
          # The listener sits in a unit that is NOT a stack service unit. On
          # 2026-12-01 the four JVMs had been launched from an interactive
          # session, so their cgroup was the agent runtime unit; the reswap
          # restarted THAT unit, taking the runtime and every service down and
          # killing the window on a 150s health timeout. Only stack service
          # units may be restarted in place: any other owner is retired at the
          # listener pid (tree ownership already proven above) and a fresh
          # stack unit is booted in its place.
          say "$WINDOW_TAG: stack $role port owner unit $owner_unit is not a stack service unit (pid $old_pid, this tree) — retiring the listener by owner instead of restarting its unit"
          kill "$old_pid" 2>/dev/null
          local _wait
          for _wait in $(seq 1 30); do
            [ -z "$(_role_port_pid "$port")" ] && break
            sleep 1
          done
          if [ -n "$(_role_port_pid "$port")" ]; then
            kill -9 "$old_pid" 2>/dev/null
            for _wait in $(seq 1 15); do
              [ -z "$(_role_port_pid "$port")" ] && break
              sleep 1
            done
          fi
          if [ -n "$(_role_port_pid "$port")" ]; then
            say "$WINDOW_TAG: stack BOOT_FAIL $role port $port still owned after retiring pid $old_pid"
            return 1
          fi
          old_pid=""
          ;;
      esac
    fi
  fi
  # A transient-unit restart reuses its BAKED ExecStart: when the unit pins a
  # different jar file than the one under test, restart can never reswap
  # (observed 2026-11-27: tp-e2e-api-slot0 kept serving the retired 1.0.0 path
  # across restarts after the pom version moved — the identity guard correctly
  # turned every window BOOT_FAIL). The only effective form is retire-and-
  # recreate, gated to a tree-owned unit exactly like the restart path.
  if [ "$restart_unit" = "$unit" ]; then
    local _exec
    _exec="$(systemctl --user show "$restart_unit" -p ExecStart --value 2>/dev/null || true)"
    if [ -n "$_exec" ] && ! printf '%s' "$_exec" | grep -qF -- "$jar"; then
      say "$WINDOW_TAG: stack $role unit $restart_unit ExecStart pins a stale jar path — retiring the transient unit before recreating on the current jar"
      systemctl --user stop "$restart_unit" 2>/dev/null || true
      systemctl --user reset-failed "$restart_unit" 2>/dev/null || true
      for _ in $(seq 1 30); do
        [ -z "$(_role_port_pid "$port")" ] && break
        sleep 1
      done
      old_pid=""
    fi
  fi
  # Explicit --server.port pins the role's port: the slot env carries a legacy
  # SERVER_PORT key which Spring relaxed-binding would otherwise map onto
  # server.port for EVERY role (observed: core hijacked onto admin's port).
  if ! systemctl --user restart "$restart_unit" 2>/dev/null; then
    if [ -n "$old_pid" ] && [ "$restart_unit" != "$unit" ]; then
      say "$WINDOW_TAG: stack BOOT_FAIL $role owner unit $restart_unit failed to restart; refusing to create a colliding unit on $port"
      return 1
    fi
    # Transient units source the shared launcher too (R40): the old bare
    # `java -jar` here started this channel without TP_JAVA_OPTS, so its JVMs
    # took the 1/4-balloon heap default while the persistent-unit channel was
    # capped — two flag postures for one stack.
    systemd-run --user --collect --unit="$unit" /bin/bash -c \
      "cd $REPO_ROOT; . tools/ops/load_chain_env.sh; . tools/ops/service_launcher.sh; { tp_jvm_opts=\$(tp_java_opts_for '$role') || exit 8; }; exec java \$tp_jvm_opts -jar $jar --server.port=$port >> $log 2>&1"
  fi
  local deadline=${TP_BOOT_DEADLINE_S:-150} elapsed=0
  while [ "$elapsed" -lt "$deadline" ]; do
    [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "http://localhost:${port}/actuator/health")" = "200" ] && {
      local new_pid
      new_pid=$(_role_port_pid "$port")
      if [ -n "$old_pid" ] && [ "$new_pid" = "$old_pid" ]; then
        say "$WINDOW_TAG: stack BOOT_FAIL $role health answered by the SAME pre-restart pid $old_pid — restart did not take over the port (false green caught)"
        return 1
      fi
      if ! _role_process_is_current "$port" "$jar"; then
        say "$WINDOW_TAG: stack BOOT_FAIL $role health 200 but the listener still does not carry the current jar"
        return 1
      fi
      say "$WINDOW_TAG: stack BOOT_OK $role $port (listener pid ${new_pid:-?}${old_pid:+, replaced $old_pid})"
      return 0; }
    systemctl --user is-active "$restart_unit" >/dev/null 2>&1 || {
      say "$WINDOW_TAG: stack BOOT_FAIL $role unit $restart_unit died; log tail:"; tail -12 "$log"; return 1; }
    sleep 3; elapsed=$((elapsed + 3))
  done
  say "$WINDOW_TAG: stack BOOT_FAIL $role health timeout ${deadline}s"; return 1
}

ensure_backend_stack() { # all four roles on this slot's ports, same transient form
  # Reconcile the MQ vhost first: a slot recycled from a retired chain has no
  # vhost and core then boot-loops with AMQP 530 (observed 2026-11-22 slot1,
  # window EXIT=3). Idempotent, so it runs on every boot from here on.
  ensure_slot_mq_vhost || return 1
  _backend_roles || { _resume_runner_after_boot; return 1; }
  _resume_runner_after_boot
}

_backend_roles() {
  ensure_role admin "$ADMIN_PORT" "tp-e2e-admin-slot${SLOT}" \
    "$(role_jar admin)" || return 1
  ensure_role core "$CORE_PORT" "tp-e2e-core-slot${SLOT}" \
    "$(role_jar core)" || return 1
  ensure_role api "$API_PORT" "tp-e2e-api-slot${SLOT}" \
    "$(role_jar api)" || return 1
  # ai-service is probed by the window preflight on every chain (fixed probe
  # set), so the slot stack must own it too. api belongs here as well: the
  # resident executor runner registers against /internal/executors/register
  # on the api port.
  ensure_role ai-service "$AISERVICE_PORT" "tp-e2e-aiservice-slot${SLOT}" \
    "$(role_jar ai-service)" || return 1
}

# Which start form is legal for a runner unit name on this machine.
# systemd refuses a transient unit whose name already has an installed
# fragment ("Unit ... was already loaded or has a fragment file"), and the
# persistent station installed by tools/ops/executor_station.py uses exactly
# this unit name — so a window recipe that always reaches for systemd-run
# burns its preflight retries on a station it could simply have started
# (observed 2026-12-09 slot 0: two PREFLIGHT=1 attempts on runner-unit FAIL).
# FragmentPath is the authority (no second copy of the install path).
_runner_unit_fragment_path() { # unit -> installed fragment path ('' when none)
  systemctl --user show "${1}.service" -p FragmentPath --value 2>/dev/null
}

_runner_start_channel() { # unit -> persistent | transient
  local frag
  frag="$(_runner_unit_fragment_path "$1")"
  if [ -n "$frag" ] && [ -f "$frag" ]; then
    printf 'persistent'
  else
    printf 'transient'
  fi
}

ensure_executor_runner() { # this chain's own executor station, slot-suffixed unit name
  # Spectrum shapes that feed the executor claim queue (survey/explore acts)
  # are only observable while SOME runner serves this slot's api port: without
  # journal writes empty candidate pools — a false red that costs whole windows.
  # Owner posture (R47): the unit name carries the slot, and a live unit whose
  # process cwd is not this worktree is a conflict we report instead of touching.
  local unit="tp-e2e-runner-slot${SLOT}" pid cwd
  pid=$(systemctl --user show "$unit.service" -p MainPID --value)
  if [ "${pid:-0}" != "0" ]; then
    cwd=$(readlink "/proc/$pid/cwd" 2>/dev/null)
    if [ "$cwd" != "$REPO_ROOT" ]; then
      say "$WINDOW_TAG: FAIL runner unit $unit is live on another worktree (pid $pid cwd=${cwd:-unreadable}) — owner conflict, resolve the slot claim before launching the window"
      return 1
    fi
    say "$WINDOW_TAG: runner $unit already active (pid $pid, this worktree)"
    return 0
  fi
  local channel frag
  channel="$(_runner_start_channel "$unit")"
  if [ "$channel" = persistent ]; then
    frag="$(_runner_unit_fragment_path "$unit")"
    # The installed station belongs to whichever tree wrote it; starting another
    # chain's station here would register a foreign executor against this slot's
    # api port and steal its claim rows (R47 owner rule).
    local frag_wdir
    frag_wdir="$(grep -m1 '^WorkingDirectory=' "$frag" 2>/dev/null | cut -d= -f2-)"
    if [ -n "$frag_wdir" ] && [ "$frag_wdir" != "$REPO_ROOT" ]; then
      say "$WINDOW_TAG: FAIL runner unit $unit is installed for another worktree (WorkingDirectory=$frag_wdir) — owner conflict, resolve the slot claim before launching the window"
      return 1
    fi
    say "$WINDOW_TAG: runner $unit has a persistent station unit -> systemctl start (a transient clone of the same name would be refused)"
    systemctl --user start "$unit.service" \
      || { say "$WINDOW_TAG: FAIL persistent station start refused"; return 1; }
  else
    say "$WINDOW_TAG: runner $unit absent -> launching this chain's executor station"
    systemd-run --user --collect --unit="$unit" /usr/bin/bash -c \
      "export PATH=\"\$HOME/.local/bin:/usr/local/bin:/usr/bin:/bin:\${PATH:-}\"; cd $REPO_ROOT; . tools/ops/load_chain_env.sh; export EXECUTOR_NAME=executor-\${TP_CHAIN_NAME:-chain}-slot${SLOT}; exec /usr/bin/python3 -u executor/runner.py >> /tmp/testpike-svc-runner-slot${SLOT}.log 2>&1" \
      || { say "$WINDOW_TAG: FAIL runner launch refused"; return 1; }
  fi
  local elapsed=0 deadline=${TP_RUNNER_BOOT_DEADLINE_S:-90}
  while [ "$elapsed" -lt "$deadline" ]; do
    pid=$(systemctl --user show "$unit.service" -p MainPID --value)
    [ "${pid:-0}" != "0" ] && { say "$WINDOW_TAG: runner UP pid=$pid after ${elapsed}s"; return 0; }
    sleep 3; elapsed=$((elapsed + 3))
  done
  say "$WINDOW_TAG: FAIL runner still not active after ${deadline}s; log tail:"
  tail -12 "/tmp/testpike-svc-runner-slot${SLOT}.log" 2>/dev/null
  return 1
}

ensure_executor_runner_settled() { # ensure_executor_runner + the preflight settle window
  # e2e_window_preflight FAILs while the runner unit changed state within
  # TP_PREFLIGHT_RUNNER_SETTLE_S (claim-queue rows would not be settled yet),
  # so a recipe that launches the station now and gates later must age it
  # first. Second consumer (fleet-bands + chat-awaiting) reached, so the
  # wait block lives here once instead of being copied per recipe (R40).
  local unit="tp-e2e-runner-slot${SLOT}.service" was
  was="$(systemctl --user show "$unit" -p ActiveState --value)"
  ensure_executor_runner || return 1
  if [ "$was" != "active" ]; then
    local settle=$(( ${TP_PREFLIGHT_RUNNER_SETTLE_S:-90} + 5 ))
    say "$WINDOW_TAG: runner launched this round; waiting ${settle}s settle window before preflight"
    sleep "$settle"
  fi
  return 0
}

derive_runner_posture() { # $1 = log tag; stdin = the spectrum's node list (R40 single source)
  # Runner posture derived from declared nodes, never asserted by hand: the
  # queue regex lives only in the preflight tool, so every launch re-reads the
  # specs. yes  -> this chain's executor station must be live (queue-feeding
  # acts otherwise journal empty candidate pools and burn whole windows on
  # false reds); no -> the designed queue-free opt-out is exported;
  # unknown -> no waiver and no auto-launch: the preflight grades the runner
  # strictly and names the gap in seconds instead of burning the cap.
  # Caller owns the failure anchor (rc 1 = station launch/health failed).
  local tag="${1:-$WINDOW_TAG}" need
  need=$(/usr/bin/python3 "$REPO_ROOT/tools/verification/e2e_window_preflight.py" \
    --repo-root "$REPO_ROOT" --queue-need --node-list /dev/stdin \
    | sed -n 's/^PREFLIGHT-QUEUE-NEED=//p')
  say "$tag: stage=runner-posture queue-need=${need:-unknown}"
  if [ "${need:-}" = "yes" ]; then
    # Settled variant, not the bare launch: preflight fails a window whose
    # runner unit changed state within the stability window (claim-queue rows
    # would be unsettled), so a posture that just launched the station must
    # age it here or the same window aborts one step later (r22b evidence).
    ensure_executor_runner_settled || return 1
  elif [ "${need:-}" = "no" ]; then
    export TP_PREFLIGHT_RUNNER_REQUIRED=0
  else
    say "$tag: WARN queue-need unreadable — runner graded strictly this window"
  fi
  return 0
}

ensure_frontend_preview() { # vite preview of the built bundle on the slot vite port
  # The proxy map in vite.config routes /api and /open to this slot's backends
  # — a bare static file server has no proxy and every relative API call would
  # hit the file server instead.
  if [ ! -d frontend/dist ] || [ -n "$(find frontend/src -newer frontend/dist/index.html -type f 2>/dev/null | head -1)" ]; then
    ( cd frontend && export PATH=$HOME/.local/bin:$PATH && timeout 600 npm run build ) || {
      say "$WINDOW_TAG: FAIL npm build"; return 1; }
  fi
  if [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "http://localhost:${VITE_PORT}/")" != "200" ]; then
    systemd-run --user --collect --unit="tp-e2e-frontend-slot${SLOT}" /bin/bash -c \
      "export PATH=$HOME/.local/bin:/usr/local/bin:\$PATH; cd $REPO_ROOT/frontend && exec env TP_ADMIN_PORT=$ADMIN_PORT TP_API_PORT=$API_PORT npx vite preview --host 127.0.0.1 --port $VITE_PORT --strictPort >> /tmp/testpike-svc-frontend-slot${SLOT}.log 2>&1"
    for _ in $(seq 1 10); do
      [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "http://localhost:${VITE_PORT}/")" = "200" ] && break
      sleep 2
    done
  fi
  [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "http://localhost:${VITE_PORT}/")" = "200" ] || {
    say "$WINDOW_TAG: FAIL frontend serve $VITE_PORT"; return 1; }
}
