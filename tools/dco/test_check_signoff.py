import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_signoff

ANA = ("Ana", "ana@example.com")
DEPENDABOT = (check_signoff.DEPENDABOT_LOGIN, check_signoff.DEPENDABOT_EMAIL)
SIGNED_BY_ANA = "\n\nSigned-off-by: Ana <ana@example.com>"


class CheckSignoffTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.repo = folder.name
        self.git("init", "-q", "-b", "mvp")
        self.base = self.commit("unsigned commit before the PR")

    def git(self, *args, author=ANA):
        name, email = author
        env = {
            **os.environ, "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_SYSTEM": os.devnull,
            "GIT_AUTHOR_NAME": name, "GIT_AUTHOR_EMAIL": email,
            "GIT_COMMITTER_NAME": name, "GIT_COMMITTER_EMAIL": email,
        }
        run = subprocess.run(["git", *args], cwd=self.repo, env=env, check=True, capture_output=True, text=True)
        return run.stdout.strip()

    def commit(self, message, author=ANA):
        self.git("commit", "-q", "--allow-empty", "-m", message, author=author)
        return self.git("rev-parse", "HEAD")

    def unsigned(self, pr_author="ana"):
        return [row[0] for row in check_signoff.unsigned(self.base, "HEAD", pr_author, cwd=self.repo)]

    def test_a_signed_commit_passes(self):
        self.commit("Add a thing" + SIGNED_BY_ANA)
        self.assertEqual([], self.unsigned())

    def test_only_the_unsigned_commit_is_reported(self):
        self.commit("First" + SIGNED_BY_ANA)
        bad = self.commit("Second, with no sign-off")
        self.commit("Third" + SIGNED_BY_ANA)
        self.assertEqual([bad], self.unsigned())

    def test_a_sign_off_by_someone_else_does_not_count(self):
        bad = self.commit("Add a thing\n\nSigned-off-by: Bo <bo@example.com>")
        self.assertEqual([bad], self.unsigned())

    def test_one_of_several_sign_offs_is_enough(self):
        self.commit("Add a thing" + SIGNED_BY_ANA + "\nSigned-off-by: Bo <bo@example.com>")
        self.assertEqual([], self.unsigned())

    def test_the_email_case_does_not_matter(self):
        self.commit("Add a thing\n\nSigned-off-by: Ana <Ana@Example.com>")
        self.assertEqual([], self.unsigned())

    def test_a_sign_off_quoted_in_the_text_does_not_count(self):
        bad = self.commit("Explain sign-off" + SIGNED_BY_ANA + "\n\nThat line is needed.")
        self.assertEqual([bad], self.unsigned())

    def test_a_merge_commit_needs_no_sign_off(self):
        self.git("checkout", "-q", "-b", "topic")
        self.commit("Topic" + SIGNED_BY_ANA)
        self.git("checkout", "-q", "mvp")
        self.commit("Moved on" + SIGNED_BY_ANA)
        self.git("merge", "-q", "--no-ff", "-m", "Merge topic", "topic")
        self.assertEqual([], self.unsigned())

    def test_dependabot_is_allowed_without_a_sign_off(self):
        self.commit("ci: bump an action", author=DEPENDABOT)
        self.assertEqual([], self.unsigned(pr_author=check_signoff.DEPENDABOT_LOGIN))

    def test_a_dependabot_commit_on_someone_elses_pr_is_not_exempt(self):
        bad = self.commit("ci: bump an action", author=DEPENDABOT)
        self.assertEqual([bad], self.unsigned(pr_author="ana"))

    def test_another_authors_commit_on_a_dependabot_pr_is_not_exempt(self):
        bad = self.commit("Fix the bump")
        self.assertEqual([bad], self.unsigned(pr_author=check_signoff.DEPENDABOT_LOGIN))


if __name__ == "__main__":
    unittest.main()
