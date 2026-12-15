#!/usr/bin/env bash
# Classify a failed Maven invocation as a transient dependency-resolution flake
# (safe to retry) or a real suite/build signal (must never retry).
#
# Single source for the java-services retry loop in .github/workflows/ci.yml;
# the fingerprint list used to live inline in the workflow and silently missed
# the "Non-resolvable import POM ... could not be resolved" shape observed on
# the public CI api job, so the job failed without any retry attempt.
#
# Exit codes: 0 = transient resolver flake, 1 = real signal (no retry),
#             2 = usage error (log path missing or unreadable).
#
# Safety invariant: a genuine test failure is never classified transient, so it
# can not be masked by retries. A bare "Tests run:" line is not that signal:
# with -pl common,<module> -am the common module completes its whole suite
# before the target module attempts dependency resolution, so a resolver flake
# on the target module always appears AFTER passing "Tests run:" lines. Only
# failed or errored tests (surefire failure markers) block a retry.
set -u

# Plain-substring fingerprints of Maven resolution failures (grep -F, no regex).
FINGERPRINTS=(
  "DependencyResolutionException"
  "The build could not read"
  "Non-resolvable import POM"
  "could not be resolved"
)

classify() {
  log="$1"
  [ -f "$log" ] || return 2
  if grep -qE 'Tests run:.*(Failures: [1-9]|Errors: [1-9])|<<< (FAILURE|ERROR)!' "$log"; then
    return 1
  fi
  for fp in "${FINGERPRINTS[@]}"; do
    if grep -qF "$fp" "$log"; then
      return 0
    fi
  done
  return 1
}

if [ "${1:-}" = "--selftest" ]; then
  tmpdir="$(mktemp -d)"
  trap 'rm -rf "$tmpdir"' EXIT
  pass=0
  fail=0
  check() {
    # check <expect:0|1> <name> <logfile>
    expect="$1"; name="$2"; logf="$3"
    classify "$logf"
    got=$?
    if [ "$got" -eq "$expect" ]; then
      pass=$((pass + 1))
    else
      fail=$((fail + 1))
      echo "SELFTEST-FAIL case=$name expect=$expect got=$got"
    fi
  }
  cat > "$tmpdir/import-pom.log" <<'EOF'
[ERROR] Non-resolvable import POM: The following artifacts could not be resolved
[ERROR]   org.springframework.boot:spring-boot-dependencies:pom:3.5.3 (absent):
[ERROR]   Could not transfer artifact ... Could not resolve placeholder
EOF
  cat > "$tmpdir/resolver-exception.log" <<'EOF'
[ERROR] Failed to execute goal on project pike-api:
org.eclipse.aether.resolution.ArtifactResolutionException: DependencyResolutionException
EOF
  cat > "$tmpdir/could-not-read.log" <<'EOF'
[FATAL] The build could not read 1 project -> [Help 1]
EOF
  cat > "$tmpdir/real-test-red.log" <<'EOF'
[ERROR] Tests run: 42, Failures: 1, Errors: 0, Skipped: 2
[INFO] BUILD FAILURE
EOF
  cat > "$tmpdir/resolver-noise-after-tests.log" <<'EOF'
[ERROR] Tests run: 7, Failures: 0, Errors: 1
[ERROR] some assertion text mentioning could not be resolved downstream
EOF
  cat > "$tmpdir/compile-error.log" <<'EOF'
[ERROR] /src/Main.java:[10,4] cannot find symbol
[INFO] BUILD FAILURE
EOF
  cat > "$tmpdir/reactor-common-green-resolver-flake.log" <<'EOF'
[INFO] Running com.sixbean.testpike.common.LockWatchdogTest
[WARNING] Tests run: 8092, Failures: 0, Errors: 0, Skipped: 2
[ERROR] Failed to read artifact descriptor for io.gatling:gatling-core:jar:3.13.5
[ERROR]   Caused by: The following artifacts could not be resolved: io.gatling:gatling-core:pom:3.13.5 (absent): status code: 429, reason phrase: Too Many Requests (429)
[INFO] BUILD FAILURE
EOF
  cat > "$tmpdir/test-failure-with-resolver-error.log" <<'EOF'
[ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.2 s <<< FAILURE!
[ERROR] Failed to read artifact descriptor for org.postgresql:postgresql:jar:42.7.7
[ERROR]   Caused by: The following artifacts could not be resolved: org.postgresql:postgresql:pom:42.7.7 (absent)
EOF
  cat > "$tmpdir/tests-pass-then-compile-error.log" <<'EOF'
[WARNING] Tests run: 40, Failures: 0, Errors: 0, Skipped: 1
[ERROR] /src/Main.java:[10,4] cannot find symbol
[INFO] BUILD FAILURE
EOF
  check 0 "positive-import-pom" "$tmpdir/import-pom.log"
  check 0 "positive-resolver-exception" "$tmpdir/resolver-exception.log"
  check 0 "positive-could-not-read" "$tmpdir/could-not-read.log"
  check 0 "positive-reactor-common-green-resolver-flake" "$tmpdir/reactor-common-green-resolver-flake.log"
  check 1 "negative-real-test-red" "$tmpdir/real-test-red.log"
  check 1 "negative-resolver-phrase-after-tests" "$tmpdir/resolver-noise-after-tests.log"
  check 1 "negative-test-failure-with-resolver-error" "$tmpdir/test-failure-with-resolver-error.log"
  check 1 "negative-tests-pass-then-compile-error" "$tmpdir/tests-pass-then-compile-error.log"
  check 1 "negative-compile-error" "$tmpdir/compile-error.log"
  echo "MVN-TRANSIENT-SELFTEST pass=$pass fail=$fail"
  [ "$fail" -eq 0 ] || exit 1
  exit 0
fi

if [ "${1:-}" = "" ]; then
  echo "usage: mvn_transient_failure.sh <maven-log-file> | --selftest" >&2
  exit 2
fi
classify "$1"
