#!/usr/bin/env bash
# Records the screenshot goldens for a pushed branch on CI and leaves them in the working tree (HEM-83).
#
#   tools/goldens/refresh.sh <branch>
#
# Dispatches the `android` workflow on <branch> with record-screenshots=true, waits for the new run whose
# head SHA is the branch tip, downloads its `screenshot-goldens` artifact and copies it into the repo. It
# never commits. Steps and the why: docs/agents/screenshot-goldens.md.
#
# Needs: gh (signed in), run from a checkout of <branch> whose HEAD is pushed.
# Env: GOLDENS_POLL_SECONDS (default 10) and GOLDENS_FIND_TIMEOUT (seconds to wait for the run to appear,
# default 300), both for tests.
set -euo pipefail

WORKFLOW="android.yml"
ARTIFACT="screenshot-goldens"
JOB="record-goldens"
POLL="${GOLDENS_POLL_SECONDS:-10}"
FIND_TIMEOUT="${GOLDENS_FIND_TIMEOUT:-300}"

die() { echo "refresh.sh: $*" >&2; exit 1; }

if [ "$#" -ne 1 ] || [ -z "$1" ]; then
  echo "usage: tools/goldens/refresh.sh <branch>" >&2
  exit 2
fi
branch="$1"
case "$branch" in
  mvp | main | refs/heads/mvp | refs/heads/main)
    echo "refresh.sh: refusing to record goldens on $branch: run it on your ticket branch" >&2
    exit 2
    ;;
esac

root="$(git rev-parse --show-toplevel)" || die "not inside a git checkout"
cd "$root"

# The goldens belong to this branch's code: refuse a checkout of another branch, or one that differs from
# what CI will build.
current="$(git symbolic-ref --quiet --short HEAD || true)"
[ "$current" = "$branch" ] || die "this checkout is on '${current:-detached HEAD}', not '$branch'"
tip="$(git ls-remote --exit-code origin "refs/heads/$branch" | cut -f1)" \
  || die "'$branch' is not on origin: push it first"
[ "$(git rev-parse HEAD)" = "$tip" ] || die "local HEAD differs from origin/$branch ($tip): push or pull first"

# Runs that already exist, so an older run on the same SHA is never taken for ours.
list_runs() {
  gh run list --workflow "$WORKFLOW" --branch "$branch" --event workflow_dispatch --limit 30 \
    --json databaseId,headSha --jq '.[] | "\(.databaseId) \(.headSha)"'
}
baseline=0
while read -r id _; do
  [ -n "${id:-}" ] && [ "$id" -gt "$baseline" ] && baseline="$id"
done < <(list_runs)

echo "Dispatching $WORKFLOW on $branch ($tip) with record-screenshots=true"
gh workflow run "$WORKFLOW" --ref "$branch" -f record-screenshots=true >/dev/null

run_id=""
waited=0
while [ -z "$run_id" ]; do
  while read -r id sha; do
    if [ -n "${id:-}" ] && [ "$id" -gt "$baseline" ] && [ "$sha" = "$tip" ]; then
      if [ -z "$run_id" ] || [ "$id" -lt "$run_id" ]; then run_id="$id"; fi
    fi
  done < <(list_runs)
  [ -n "$run_id" ] && break
  [ "$waited" -ge "$FIND_TIMEOUT" ] && die "no new run for $tip appeared within ${FIND_TIMEOUT}s"
  sleep "$POLL"
  waited=$((waited + POLL))
done
echo "Waiting for run $run_id"

# gradle-check in the same run fails until the new goldens are committed, so the run's overall result says
# nothing: only the record-goldens job counts.
gh run watch "$run_id" --interval "$POLL" >/dev/null || true
conclusion="$(gh run view "$run_id" --json jobs --jq ".jobs[] | select(.name == \"$JOB\") | .conclusion")"
[ "$conclusion" = "success" ] || die "job $JOB in run $run_id ended '${conclusion:-missing}'"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
gh run download "$run_id" -n "$ARTIFACT" -D "$tmp"

# Only regular PNG files under a module's src/test/screenshots/ may land in the tree: no links, no `..`.
unsafe_files() {
  find . ! -type d ! -type f -print
  find . -type f -print | sed 's|^\./||' | while read -r f; do
    case "/$f/" in
      */../* | */./*) echo "$f" ;;
      *) printf '%s\n' "$f" | grep -Eqx '([A-Za-z0-9_.-]+/)+src/test/screenshots/[A-Za-z0-9_.-]+\.png' || echo "$f" ;;
    esac
  done
}
bad="$(cd "$tmp" && unsafe_files)"
[ -z "$bad" ] || die "artifact has files outside */src/test/screenshots/, nothing copied:
$bad"
count="$(cd "$tmp" && find . -type f | wc -l | tr -d ' ')"
[ "$count" -gt 0 ] || die "artifact $ARTIFACT from run $run_id is empty"

(cd "$tmp" && find . -type f -print) | while read -r f; do
  mkdir -p "$(dirname "$root/$f")"
  cp "$tmp/$f" "$root/$f"
done

echo "Copied $count goldens from run $run_id. Not committed:"
git status --short -- '*/src/test/screenshots/*'
