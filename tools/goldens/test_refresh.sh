#!/usr/bin/env bash
# Tests for refresh.sh with a stub `gh` and a throwaway repo; no network. Run: bash tools/goldens/test_refresh.sh
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
script="$here/refresh.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
fails=0
pass() { echo "ok   $1"; }
fail() { echo "FAIL $1" >&2; fails=$((fails + 1)); }

# A stub gh. `run list` prints $STUB/before until `workflow run` is called, then $STUB/after. `run download`
# copies $STUB/artifact. `run view` prints $STUB/conclusion.
mkdir -p "$work/bin"
cat >"$work/bin/gh" <<'STUB'
#!/usr/bin/env bash
case "$1 $2" in
  "workflow run") echo "$*" >"$STUB/dispatched" ;;
  "run list") if [ -f "$STUB/dispatched" ]; then cat "$STUB/after"; else cat "$STUB/before"; fi ;;
  "run watch") echo "$3" >"$STUB/watched" ;;
  "run view") cat "$STUB/conclusion" ;;
  "run download")
    shift 2
    while [ "$#" -gt 0 ]; do [ "$1" = "-D" ] && dest="$2"; shift; done
    cp -R "$STUB/artifact/." "$dest/" ;;
  *) echo "stub gh: unexpected $*" >&2; exit 1 ;;
esac
STUB
chmod +x "$work/bin/gh"

# A repo with an origin, on branch cesar/HEM-1, pushed.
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
  # An older dispatched run on the same SHA (id 5) must be ignored; 7 is another SHA; 9 is ours.
  printf '5 %s\n' "$tip" >"$work/stub/before"
  printf '9 %s\n7 %s\n5 %s\n' "$tip" 0000000000000000000000000000000000000000 "$tip" >"$work/stub/after"
}

run() { (cd "$work/repo" && PATH="$work/bin:$PATH" STUB="$work/stub" GOLDENS_POLL_SECONDS=0 \
  GOLDENS_FIND_TIMEOUT=0 bash "$script" "$@") >"$work/out" 2>&1; }

setup
run; [ $? -eq 2 ] && grep -q usage "$work/out" && pass "no branch: refused" || fail "no branch: refused"
for b in mvp main; do
  run "$b"; [ $? -eq 2 ] && grep -q refusing "$work/out" && [ ! -f "$work/stub/dispatched" ] \
    && pass "$b: refused" || fail "$b: refused"
done

setup
run cesar/HEM-2; [ $? -ne 0 ] && grep -q "not 'cesar/HEM-2'" "$work/out" && pass "other branch: refused" \
  || fail "other branch: refused"

setup
(cd "$work/repo" && echo x >x && git add x && git commit -qm local)
run cesar/HEM-1; [ $? -ne 0 ] && grep -q "push or pull" "$work/out" && pass "unpushed HEAD: refused" \
  || fail "unpushed HEAD: refused"

setup
if run cesar/HEM-1 && [ "$(cat "$work/stub/watched")" = 9 ] \
  && [ "$(cat "$work/repo/feature/browser/src/test/screenshots/a.png")" = new ] \
  && [ -f "$work/repo/feature/browser/src/test/screenshots/b.png" ] \
  && [ "$(git -C "$work/repo" rev-list --count HEAD)" = 1 ] \
  && grep -q "record-screenshots=true" "$work/stub/dispatched"; then
  pass "new run on the tip: goldens copied, not committed"
else fail "new run on the tip: goldens copied, not committed"; cat "$work/out"; fi

setup
cp "$work/stub/before" "$work/stub/after"  # only the old run on this SHA exists
run cesar/HEM-1; [ $? -ne 0 ] && grep -q "no new run" "$work/out" \
  && [ "$(cat "$work/repo/feature/browser/src/test/screenshots/a.png")" = old ] \
  && pass "only an older run on the SHA: not used" || fail "only an older run on the SHA: not used"

setup
echo failure >"$work/stub/conclusion"
run cesar/HEM-1; [ $? -ne 0 ] && grep -q "ended 'failure'" "$work/out" && pass "failed record job: stops" \
  || fail "failed record job: stops"

for evil in "app/build.gradle.kts" "feature/browser/src/test/screenshots/notes.txt" "a.png"; do
  setup
  mkdir -p "$(dirname "$work/stub/artifact/$evil")" && echo evil >"$work/stub/artifact/$evil"
  run cesar/HEM-1; [ $? -ne 0 ] && grep -q "outside" "$work/out" \
    && [ "$(cat "$work/repo/feature/browser/src/test/screenshots/a.png")" = old ] \
    && pass "artifact file $evil: nothing copied" || fail "artifact file $evil: nothing copied"
done

setup
ln -s /etc/hosts "$work/stub/artifact/feature/browser/src/test/screenshots/c.png"
run cesar/HEM-1; [ $? -ne 0 ] && grep -q "outside" "$work/out" && pass "symlink in artifact: nothing copied" \
  || fail "symlink in artifact: nothing copied"

[ "$fails" -eq 0 ] && echo "all passed" || { echo "$fails failed" >&2; exit 1; }
