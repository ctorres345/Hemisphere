#!/usr/bin/env bash
# Tests for refresh.sh with a stub `gh` and a throwaway repo; no network. Run: bash tools/goldens/test_refresh.sh
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
script="$here/refresh.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
fails=0
run_timeout=0
golden="$work/repo/feature/browser/src/test/screenshots"

# A stub gh. `run list` fails if $STUB/list_fails exists, else prints $STUB/before until `workflow run` is
# called, then $STUB/after. `run view` prints the next line of $STUB/conclusion (the last line repeats)
# and records the run id it was asked about. `run download` records its run id and copies $STUB/artifact.
mkdir -p "$work/bin"
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
case "$1 $2" in
  "workflow run") echo "$*" >"$STUB/dispatched" ;;
  "run list") [ -f "$STUB/list_fails" ] && exit 1; if [ -f "$STUB/dispatched" ]; then cat "$STUB/after"; else cat "$STUB/before"; fi ;;
  "run view")
    echo "$3" >"$STUB/viewed"
    head -n 1 "$STUB/conclusion"
    if [ "$(wc -l <"$STUB/conclusion")" -gt 1 ]; then sed -i.bak 1d "$STUB/conclusion"; fi ;;
  "run download")
    echo "$3" >"$STUB/downloaded"
    shift 2
    while [ "$#" -gt 0 ]; do [ "$1" = "-D" ] && dest="$2"; shift; done
    cp -R "$STUB/artifact/." "$dest/" ;;
  *) echo "stub gh: unexpected $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/gh"

# A repo with an origin, on branch cesar/HEM-1, pushed, with one golden. The stub's artifact holds a new
# version of it and a new golden.
setup() {
  rm -rf "$work/origin.git" "$work/repo" "$work/stub"
  git init -q --bare "$work/origin.git"
  git init -q -b mvp "$work/repo"
  (
    cd "$work/repo"
    git config user.email t@example.com && git config user.name t
    mkdir -p feature/browser/src/test/screenshots
    echo old >feature/browser/src/test/screenshots/a.png
    git add . && git commit -qm init
    git remote add origin "$work/origin.git"
    git switch -qc cesar/HEM-1 && git push -q origin cesar/HEM-1 mvp 2>/dev/null
  )
  mkdir -p "$work/stub/artifact/feature/browser/src/test/screenshots"
  echo new >"$work/stub/artifact/feature/browser/src/test/screenshots/a.png"
  echo new >"$work/stub/artifact/feature/browser/src/test/screenshots/b.png"
  echo success >"$work/stub/conclusion"
  tip="$(git -C "$work/repo" rev-parse HEAD)"
  local older_run_same_sha=5 run_other_sha=7 our_run=9
  printf '%s %s\n' "$older_run_same_sha" "$tip" >"$work/stub/before"
  printf '%s %s\n%s %s\n%s %s\n' "$our_run" "$tip" "$run_other_sha" 0000000000000000000000000000000000000000 \
    "$older_run_same_sha" "$tip" >"$work/stub/after"
}

run() {
  (cd "$work/repo" && PATH="$work/bin:$PATH" STUB="$work/stub" GOLDENS_POLL_SECONDS=0 \
    GOLDENS_FIND_TIMEOUT=0 GOLDENS_RUN_TIMEOUT="$run_timeout" bash "$script" "$@") >"$work/out" 2>&1
}
check() {
  local name="$1"; shift
  if "$@"; then echo "ok   $name"; else echo "FAIL $name" >&2; sed 's/^/     /' "$work/out" >&2; fails=$((fails + 1)); fi
}
# Runs the script on <branch>, expecting exit <code> ("fail" for any non-zero) and <text> in its output.
expect() {
  local code="$1" text="$2" got; shift 2
  run "$@"; got=$?
  if [ "$code" = fail ]; then [ "$got" -ne 0 ]; else [ "$got" -eq "$code" ]; fi && grep -q -- "$text" "$work/out"
}
untouched() { [ "$(cat "$golden/a.png")" = old ] && [ ! -e "$golden/b.png" ]; }
refused() { expect "$@" && [ ! -f "$work/stub/dispatched" ]; }

setup
check "no branch: refused" refused 2 usage
check "mvp: refused" refused 2 refusing mvp
check "main: refused" refused 2 refusing main
check "other branch: refused" refused fail "not 'cesar/HEM-2'" cesar/HEM-2
(cd "$work/repo" && echo x >x && git add x && git commit -qm local)
check "unpushed HEAD: refused" refused fail "push or pull" cesar/HEM-1

copied() {
  expect 0 "Copied 2 goldens" cesar/HEM-1 && [ "$(cat "$work/stub/viewed")" = 9 ] && [ "$(cat "$work/stub/downloaded")" = 9 ] \
    && [ "$(cat "$golden/a.png")" = new ] && [ -f "$golden/b.png" ] \
    && [ "$(git -C "$work/repo" rev-list --count HEAD)" = 1 ] \
    && grep -q "record-screenshots=true" "$work/stub/dispatched"
}
setup
check "new run on the tip: goldens copied, not committed" copied
setup
printf '\n\nsuccess\n' >"$work/stub/conclusion"
run_timeout=5
check "record job still running: waits for it" copied
run_timeout=0

setup
cp "$work/stub/before" "$work/stub/after"
check "only an older run on the SHA: not used" eval 'expect fail "no new run" cesar/HEM-1 && untouched'
setup
touch "$work/stub/list_fails"
check "runs cannot be listed: refused before dispatch" refused fail "cannot list" cesar/HEM-1
setup
echo failure >"$work/stub/conclusion"
check "failed record job: stops" eval "expect fail \"ended 'failure'\" cesar/HEM-1 && untouched"
setup
: >"$work/stub/conclusion"
check "record job never finishes: stops" eval 'expect fail "did not finish" cesar/HEM-1 && untouched'

for evil in app/build.gradle.kts feature/browser/src/test/screenshots/notes.txt a.png \
  .git/src/test/screenshots/c.png; do
  setup
  mkdir -p "$(dirname "$work/stub/artifact/$evil")" && echo evil >"$work/stub/artifact/$evil"
  check "artifact file $evil: nothing copied" eval 'expect fail outside cesar/HEM-1 && untouched'
done
setup
ln -s /etc/hosts "$work/stub/artifact/feature/browser/src/test/screenshots/c.png"
check "symlink in artifact: nothing copied" eval 'expect fail outside cesar/HEM-1 && untouched'

[ "$fails" -eq 0 ] && echo "all passed" || { echo "$fails failed" >&2; exit 1; }
