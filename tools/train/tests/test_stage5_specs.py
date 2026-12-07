"""Stage 5 specs (docs/ai/STAGE5.md): frozen team (120) / worker (200) test sets, training specs, grammar, separation."""
import json, os, re, sys, unittest
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "stage5")); sys.path.insert(0, os.path.join(HERE, "..", "evalsets"))
import specs
from neardup import EvalIndex

GRAMMAR = re.compile(open(os.path.join(HERE, "..", "stage5", "grammar.txt"), encoding="utf-8").read())


def named(line):
    return line.replace("$1", "Body 1").replace("$2", "Body 2")


class Stage5Specs(unittest.TestCase):
    def test_frozen_sizes_and_shares(self):
        team, worker = specs.team_test_set(), specs.worker_test_set()
        self.assertEqual(120, len(team)); self.assertEqual(200, len(worker))
        kinds = {k: sum(1 for s in team if s["kind"] == k) for k, _ in specs.TEAM_TEST}
        self.assertEqual({"part": 40, "then": 30, "planner": 20, "retry": 15, "skill": 15}, kinds)
        self.assertEqual(60, sum(1 for s in team if s["lang"] == "ar"))
        for c in specs.WORKER_CMDS: self.assertEqual(20, sum(1 for w in worker if w["command"] == c))
        self.assertEqual(len(team), len({s["id"] for s in team})); self.assertEqual(len(worker), len({w["id"] for w in worker}))

    def test_deterministic(self):
        self.assertEqual(specs.team_test_set(), specs.team_test_set())
        self.assertEqual(specs.train_specs(300), specs.train_specs(300))

    def test_every_gold_line_is_in_the_app_grammar(self):
        lines = [named(c) for s in specs.team_test_set() + specs.train_specs(600) for st in s["steps"] for c in st["calls"]]
        lines += [w["gold"] for w in specs.worker_test_set()]
        bad = [l for l in lines if not GRAMMAR.fullmatch(l)]
        self.assertEqual([], bad[:5])

    def test_requests_name_the_size_the_reviewer_checks(self):
        for s in specs.team_test_set():
            self.assertTrue(s["request"].startswith(("team: ", "فريق: ")), s["request"])
            self.assertEqual(3, len(s["steps"][0]["size"]))

    def test_train_never_near_the_frozen_sets(self):
        ix = EvalIndex()
        for s in specs.team_test_set(): ix.add("team_test", {"prompt": s["request"]})
        for w in specs.worker_test_set(): ix.add("worker_test", {"prompt": w["task"]})
        tr = specs.train_specs(1250)
        hits = [s["request"] for s in tr if ix.why({"prompt": s["request"]})]
        self.assertEqual([], hits[:3])
        self.assertTrue(all(s["split"] == "train" for s in tr))

    def test_train_shares(self):
        tr = specs.train_specs(1250)
        c = {}
        for s in tr: c[s["kind"]] = c.get(s["kind"], 0) + 1
        self.assertEqual({"part": 300, "then": 150, "retry": 200, "nudge": 100, "planner": 250, "skill": 100, "judge": 150}, c)
        self.assertAlmostEqual(0.5, sum(1 for s in tr if s["lang"] == "ar") / len(tr), delta=0.02)


if __name__ == "__main__":
    unittest.main()
