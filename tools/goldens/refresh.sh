#!/usr/bin/env bash
# Usage: tools/goldens/refresh.sh <branch>
#
# Dispatches the `android` workflow on <branch> with record-screenshots=true, waits for the new run whose
# head SHA is the branch tip, downloads its `screenshot-goldens` artifact and copies it into the repo. It
# never commits. Steps and the why: docs/agents/screenshot-goldens.md.
#
# Needs: gh (signed in), run from a checkout of <branch> whose HEAD is pushed.
# Env (for tests): GOLDENS_POLL_SECONDS (default 15), GOLDENS_FIND_TIMEOUT (seconds for the run to appear,
# default 300), GOLDENS_RUN_TIMEOUT (seconds for the record job to finish, default 3600).
set -euo pipefail

WORKFLOW="android.yml"
ARTIFACT="screenshot-goldens"
RECORD_JOB="record-goldens"
POLL="${GOLDENS_POLL_SECONDS:-15}"
FIND_TIMEOUT="${GOLDENS_FIND_TIMEOUT:-300}"
RUN_TIMEOUT="${GOLDENS_RUN_TIMEOUT:-3600}"
GOLDEN_PATH='([A-Za-z0-9_][A-Za-z0-9_.-]*/)+src/test/screenshots/[A-Za-z0-9_][A-Za-z0-9_.-]*\.png'

die() { echo "refresh.sh: $1" >&2; exit "${2:-1}"; }

[ "$#" -eq 1 ] && [ -n "$1" ] || die "usage: tools/goldens/refresh.sh <branch>" 2
branch="$1"
case "$branch" in mvp | main) die "refusing to record goldens on $branch: run it on your ticket branch" 2 ;; esac

root="$(git rev-parse --show-toplevel)" || die "not inside a git checkout"
cd "$root"

require_pushed_checkout_of() {
  local current
  current="$(git branch --show-current)"
  [ "$current" = "$1" ] || die "this checkout is on '${current:-detached HEAD}', not '$1'"
  tip="$(git ls-remote --exit-code origin "refs/heads/$1" | cut -f1)" \
    || die "'$1' is not on origin: push it first"
  [ "$(git rev-parse HEAD)" = "$tip" ] || die "local HEAD differs from origin/$1 ($tip): push or pull first"
}
require_pushed_checkout_of "$branch"

# Prints "<run id> <head sha>" per dispatched run of the workflow on the branch.
list_runs() {
  gh run list --workflow "$WORKFLOW" --branch "$branch" --event workflow_dispatch --limit 30 \
    --json databaseId,headSha --jq '.[] | "\(.databaseId) \(.headSha)"'
}

runs_before="$(list_runs)" || die "cannot list the runs of $WORKFLOW on $branch"
newest_run_before_dispatch="$(printf '%s\n' "$runs_before" | cut -d' ' -f1 | sort -n | tail -n 1)"
newest_run_before_dispatch="${newest_run_before_dispatch:-0}"

echo "Dispatching $WORKFLOW on $branch ($tip) with record-screenshots=true"
gh workflow run "$WORKFLOW" --ref "$branch" -f record-screenshots=true >/dev/null

waited=0
while :; do
  run_id="$({ list_runs || true; } | awk -v b="$newest_run_before_dispatch" -v t="$tip" '$1 > b && $2 == t { print $1 }' | sort -n | head -n 1)"
  [ -n "$run_id" ] && break
  [ "$waited" -ge "$FIND_TIMEOUT" ] && die "no new run for $tip appeared within ${FIND_TIMEOUT}s"
  sleep "$POLL"
  waited=$((waited + POLL))
done

echo "Waiting for job $RECORD_JOB in run $run_id"
waited=0
while :; do
  conclusion="$(gh run view "$run_id" --json jobs --jq ".jobs[] | select(.name == \"$RECORD_JOB\") | .conclusion" || true)"
  [ -n "$conclusion" ] && break
  [ "$waited" -ge "$RUN_TIMEOUT" ] && die "job $RECORD_JOB in run $run_id did not finish within ${RUN_TIMEOUT}s"
  sleep "$POLL"
  waited=$((waited + POLL))
done
[ "$conclusion" = "success" ] || die "job $RECORD_JOB in run $run_id ended '$conclusion'"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
gh run download "$run_id" -n "$ARTIFACT" -D "$tmp"

reject_files_outside_goldens() {
  local bad
  bad="$(cd "$1" && find . ! -type d ! -type f; printf '%s\n' "$files" | grep -Evx "$GOLDEN_PATH" || true)"
  [ -z "$bad" ] || die "artifact has files outside */src/test/screenshots/, nothing copied:
$bad"
}
files="$(cd "$tmp" && find . -type f | sed 's|^\./||')"
reject_files_outside_goldens "$tmp"
[ -n "$files" ] || die "artifact $ARTIFACT from run $run_id is empty"

cp -R "$tmp/." "$root/"
echo "Copied $(printf '%s\n' "$files" | wc -l | tr -d ' ') goldens from run $run_id. Not committed:"
git status --short -- '*/src/test/screenshots/*'
