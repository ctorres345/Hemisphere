# Refreshing screenshot goldens

The Roborazzi screenshot tests compare Compose renders with the PNG goldens in each module's
`src/test/screenshots/` (`ScreenshotConventionPlugin` in `build-logic/`). This page is the whole
procedure for updating them. Follow it instead of rebuilding it from memory.

## When the goldens need a refresh

- Your change alters what a screenshot test draws: layout, tokens, copy, icons, a new state.
- You add or rename a screenshot test (a new golden, or an old one that no test writes any more).
- `gradle-check` fails on the PR with a Roborazzi comparison error and the new look is the intended
  one. If it is not intended, fix the code instead (see "When the comparison fails" below).

## The goldens are Linux renders

CI records the goldens on Ubuntu. macOS draws some shape edges differently (rounded outlines
anti-alias another way), so `./gradlew check` runs `verifyRoborazziDebug` only on Linux and skips
the comparison on a Mac. A green local `check` on a Mac says nothing about the goldens.

A local `./gradlew recordRoborazziDebug` is fine for looking at a render. Never commit its output:
throw it away with `git restore --source=HEAD -- '*/src/test/screenshots/'` (and `git clean` for new
files) before you go on.

## Steps

1. Push the branch with the UI change. Its `gradle-check` will fail until the new goldens are
   committed. That is expected; do not "fix" it any other way.
2. From a checkout of that branch, with HEAD equal to what you pushed:

   ```bash
   tools/goldens/refresh.sh cesar/<KEY>
   ```

   The script dispatches the `android` workflow on the branch with `record-screenshots=true`, waits
   for the new run whose head SHA is the branch tip (an older run on the same commit is never
   used), checks that its `record-goldens` job passed, downloads the `screenshot-goldens` artifact
   and copies it into the tree. It refuses `mvp`, `main`, another checked-out branch and an
   unpushed HEAD. It rejects an artifact holding anything but PNGs under `*/src/test/screenshots/`,
   so nothing else can be overwritten. It does not commit.

   By hand, the same thing is: `gh workflow run android.yml --ref cesar/<KEY> -f
   record-screenshots=true`, wait for that run, `gh run download <run-id> -n screenshot-goldens -D
   <tmp>`, then copy `<tmp>` over the repo root (the artifact keeps repo paths). The run's overall
   result is failure because its `gradle-check` still sees the old goldens; only `record-goldens`
   counts.
3. Look at the changed PNGs (`git status`, open them) and check each change is one you meant.
4. Commit them: `git add '*/src/test/screenshots/*.png'` and a commit such as
   `HEM-<n>: Re-record screenshot goldens on CI`, with your DCO sign-off.
5. The commit changes the tree, so the review gate's earlier stamp and mark no longer match. Run
   `python3 <gate> run-check --stamp`, the `prove.py run` proofs and `python3 <gate> --mark ...`
   again, as the review-loop's `references/record.md` describes (`<gate>` is the user-level hook it
   names, never the repo copy under `.claude/hooks/`). The Mac check skips the comparison, so it
   passes. Then `python3 <gate> attest`, update the PR body's gate lines, and push. `gradle-check`
   on CI now compares against the new goldens.

Plan the record run before the final review round, so the goldens commit is not the last surprise.

## When the comparison fails

On a `gradle-check` failure CI uploads the `roborazzi-diffs` artifact (kept 7 days) with the
expected, actual and diff images from each module's `build/outputs/roborazzi/`:

```bash
gh run download <run-id> -n roborazzi-diffs -D /tmp/roborazzi-diffs
```

If the actual image is the look you want, refresh the goldens as above. If not, the diff shows what
to fix in the code.
