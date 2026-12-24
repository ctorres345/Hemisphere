"""Fails when a commit of a pull request has no DCO sign-off by its author (CONTRIBUTING.md).

Usage: python3 tools/dco/check_signoff.py --base SHA --head SHA [--pr-author LOGIN]

Every commit in BASE..HEAD needs a `Signed-off-by: Name <email>` line with the commit author's email. Two kinds
are exempt: merge commits, as in the DCO GitHub App, and Dependabot's own commits on a PR that Dependabot opened.
"""

import argparse
import re
import subprocess
import sys

DEPENDABOT_LOGIN = "dependabot[bot]"
DEPENDABOT_EMAIL = "49699333+dependabot[bot]@users.noreply.github.com"
FIELDS = ("%H", "%an", "%ae", "%s", "%(trailers:key=Signed-off-by,valueonly)")


def commits(base, head, cwd=None):
    """[(sha, name, email, subject, sign-offs)] of the non-merge commits in base..head."""
    log = subprocess.run(
        ["git", "log", "-z", "--no-merges", "--format=" + "%x1f".join(FIELDS), f"{base}..{head}"],
        cwd=cwd, check=True, capture_output=True, encoding="utf-8", errors="replace",
    ).stdout
    return [tuple(entry.split("\x1f", len(FIELDS) - 1)) for entry in log.split("\0") if entry]


def is_signed(email, signoffs):
    return email.lower() in (found.lower() for found in re.findall(r"<([^<>]+)>[ \t]*$", signoffs, re.M))


def unsigned(base, head, pr_author="", cwd=None):
    """[(sha, name, email, subject)] of the commits that need a sign-off and have none."""
    return [
        (sha, name, email, subject)
        for sha, name, email, subject, signoffs in commits(base, head, cwd)
        if not is_signed(email, signoffs)
        and not (pr_author == DEPENDABOT_LOGIN and email == DEPENDABOT_EMAIL)
    ]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--base", required=True)
    parser.add_argument("--head", required=True)
    parser.add_argument("--pr-author", default="")
    args = parser.parse_args(argv)
    missing = unsigned(args.base, args.head, args.pr_author)
    for sha, name, email, subject in missing:
        print(f"{sha[:10]} {subject}\n    needs: Signed-off-by: {name} <{email}>")
    if missing:
        print("\nThe line must be in the last paragraph of the commit message, with the author's email.")
        print("How to sign off commits: CONTRIBUTING.md, \"Sign your commits (DCO)\".")
        return 1
    print("Every commit is signed off.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
