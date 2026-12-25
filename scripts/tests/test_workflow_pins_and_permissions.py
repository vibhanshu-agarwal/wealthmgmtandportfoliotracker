"""Every third-party action is pinned to a commit and every workflow declares its token scope.

A tag can be moved to different code after review; a 40-character commit cannot. The trailing
comment records which release the commit is.
"""
import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
WORKFLOWS = sorted((REPO / ".github" / "workflows").glob("*.y*ml"))
ACTIONS = sorted((REPO / ".github" / "actions").glob("*/action.y*ml"))

USES = re.compile(r"""(?m)^[ \t]*(?:- )?["']?uses["']?[ \t]*:[ \t]*(.+?)[ \t]*$""")
PINNED = re.compile(r"[\w.-]+/[\w./-]+@[0-9a-f]{40} # v\d+(\.\d+)*")


class WorkflowPinsAndPermissionsTest(unittest.TestCase):
    def test_every_non_local_uses_is_pinned_to_a_commit(self):
        seen = 0
        commits: dict[str, set[str]] = {}
        for path in WORKFLOWS + ACTIONS:
            for value in USES.findall(path.read_text(encoding="utf-8")):
                if value.startswith("./"):
                    continue
                seen += 1
                with self.subTest(file=path.name, uses=value):
                    self.assertRegex(value, rf"\A{PINNED.pattern}\Z")
                action, _, commit = value.split(" ")[0].partition("@")
                commits.setdefault(action, set()).add(commit)
        self.assertGreater(seen, 0, "an empty scan would make this test vacuous")
        for action, used in commits.items():
            with self.subTest(action=action):
                self.assertEqual(1, len(used), used)

    def test_every_workflow_has_top_level_permissions(self):
        self.assertGreater(len(WORKFLOWS), 0)
        for path in WORKFLOWS:
            with self.subTest(workflow=path.name):
                self.assertRegex(path.read_text(encoding="utf-8"), r"(?m)^permissions:")


if __name__ == "__main__":
    unittest.main()
