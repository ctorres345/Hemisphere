# Refreshing screenshot goldens

The Roborazzi screenshot tests compare Compose renders with the PNG goldens in each module's
`src/test/screenshots/` (`ScreenshotConventionPlugin` in `build-logic/`). This is how to update them.

## When the goldens need a refresh

- Your change alters what a screenshot test draws: layout, tokens, copy, icons, a new state.
- You add or rename a screenshot test (a new golden, or an old one that no test writes any more).
- `gradle-check` fails on the PR with a Roborazzi comparison error and the new look is the intended
  one (see "When the comparison fails").

## The goldens are Linux renders

CI records the goldens on Ubuntu. macOS draws some shape edges differently (rounded outlines
anti-alias another way), so `./gradlew check` runs `verifyRoborazziDebug` only on Linux and skips
the comparison on a Mac. A green local `check` on a Mac says nothing about the goldens.

A local `./gradlew recordRoborazziDebug` is fine for looking at a render. Never commit its output:
throw it away with `git restore --source=HEAD -- '*/src/test/screenshots/*'` (and `git clean -f -- '*/src/test/screenshots/*'` for new files, after a look at `git clean -n` with
the same path) before you go on.

## Steps

1. Push the branch with the UI change. Its `gradle-check` will fail until the new goldens are
   committed. That is expected; do not "fix" it any other way.
2. From a checkout of that branch, with HEAD equal to what you pushed:

   ```bash
   tools/goldens/refresh.sh cesar/<KEY>
   ```

   It dispatches the `android` workflow there with `record-screenshots=true`, waits for the new
   run on the branch tip (never an older run on the same commit) until its `record-goldens` job
   passes, downloads the `screenshot-goldens` artifact and copies it into the tree. It does not
   commit. It refuses `mvp`, `main`, another checked-out branch and an unpushed HEAD, and it copies
   nothing if the artifact holds anything but PNGs under `*/src/test/screenshots/`.

   By hand: `gh workflow run android.yml --ref cesar/<KEY> -f record-screenshots=true`, wait for
   that run's `record-goldens` job (the run as a whole fails, since its `gradle-check` still sees
   the old goldens), `gh run download <run-id> -n screenshot-goldens -D <tmp>`, then copy `<tmp>`
   over the repo root: the artifact keeps repo paths.
3. Look at the changed PNGs (`git status`, open them) and check each change is one you meant.
   After a renamed or removed test, `git rm` its old PNG by hand: the script only adds and
   overwrites files, the artifact still carries the old tracked one, and Roborazzi does not flag
   a golden that no test reads.
4. Commit them: `git add '*/src/test/screenshots/*.png'` and a commit such as
   `HEM-<n>: Re-record screenshot goldens on CI`, with your DCO sign-off.
5. The commit changes the tree, so the review gate's earlier stamp and mark no longer match. Run
   `python3 <gate> run-check --stamp`, the `prove.py run` proofs and `python3 <gate> --mark ...`
   again, as the review-loop's `references/record.md` describes (`<gate>` is the user-level hook it
   names, never the repo copy under `.claude/hooks/`). The Mac check skips the comparison, so it
   passes. Then `python3 <gate> attest`, update the PR body's gate lines, and push. `gradle-check`
   on CI now compares against the new goldens.

## When the comparison fails

On a `gradle-check` failure CI uploads the `roborazzi-diffs` artifact (kept 7 days) with the
expected, actual and diff images from each module's `build/outputs/roborazzi/`:

```bash
gh run download <run-id> -n roborazzi-diffs -D /tmp/roborazzi-diffs
```

If the actual image is the look you want, refresh the goldens as above. If not, the diff shows what
to fix in the code.
