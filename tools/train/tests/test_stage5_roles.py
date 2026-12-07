"""Stage 5 LoRA per role (owner decision 2026-12-07): role split of the stage 5 rows, model formats per base, kernel role
mode settings, and no row in two roles."""
import json, os, sys, tempfile, unittest
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "stage5"))
import roles


def row(source, kind="", answer='{"tool":"createBox","w":1,"d":1,"h":1}', sample="s"):
    return {"messages": [{"role": "system", "content": "SYS"}, {"role": "user", "content": "Task: x " + sample}, {"role": "assistant", "content": answer}],
            "weights": [0, 0, 1], "source": source, "kind": kind, "sample": sample}


class Roles(unittest.TestCase):
    def test_role_of(self):
        self.assertEqual("worker", roles.role_of(row("team_worker")))
        self.assertEqual("worker", roles.role_of(row("team_skill")))
        self.assertEqual("worker", roles.role_of(row("replay", "task")))
        self.assertEqual("retry", roles.role_of(row("team_retry")))
        self.assertEqual("retry", roles.role_of(row("team_nudge")))
        self.assertEqual("judge", roles.role_of(row("team_judge")))
        self.assertEqual("plan", roles.role_of(row("team_plan")))
        self.assertIsNone(roles.role_of(row("replay", "right", '{"name":"P1"}')))   # a map line: the coordinator's, no worker role

    def test_split_formats_and_eval(self):
        rs = [row("team_worker", sample=f"w{i}") for i in range(40)] + [row("team_retry", sample=f"r{i}") for i in range(20)] + \
             [row("team_judge", sample=f"j{i}") for i in range(20)] + [row("team_plan", sample=f"p{i}") for i in range(20)] + [row("replay", "right", '{"name":"x"}')]
        d = tempfile.mkdtemp()
        rep = roles.split(rs, d, "gemma3-1b")
        self.assertEqual({"worker": 40, "retry": 20, "judge": 20, "plan": 20}, {k: v["train"] + v["eval"] for k, v in rep.items()})
        g3 = [json.loads(l) for l in open(os.path.join(d, "worker_train.jsonl"))]
        self.assertEqual("user", g3[0]["messages"][0]["role"])      # Gemma 3: system folded in
        self.assertEqual([0, 1], g3[0]["weights"])
        d2 = tempfile.mkdtemp(); roles.split(rs, d2, "gemma4-e2b")
        e2b = [json.loads(l) for l in open(os.path.join(d2, "plan_train.jsonl"))]
        self.assertEqual("system", e2b[0]["messages"][0]["role"])   # Gemma 4: the app's own format
        # eval held out from the same pool, never the same sample in train and eval, no sample in two roles
        for role in rep:
            tr = {json.loads(l)["sample"] for l in open(os.path.join(d, role + "_train.jsonl"))}
            ev = {json.loads(l)["sample"] for l in open(os.path.join(d, role + "_eval.jsonl"))}
            self.assertFalse(tr & ev); self.assertTrue(ev)

    def test_duplicates_once_and_one_step_plans_capped(self):
        one = lambda i: row("team_plan", answer=json.dumps({"steps": [{"title": "t", "do": f"d{i}"}]}), sample=f"p{i}")
        two = lambda i: row("team_plan", answer=json.dumps({"steps": [{"title": "t", "do": f"d{i}"}, {"title": "c", "do": "copy", "call": {"tool": "copy", "body": "last", "n": 1}}]}), sample=f"q{i}")
        rs = [one(i) for i in range(300)] + [two(i) for i in range(50)] + [two(0)]
        d = tempfile.mkdtemp(); rep = roles.split(rs, d, "gemma4-e2b")
        self.assertEqual(roles.ONE_STEP_PLANS + 50, rep["plan"]["train"] + rep["plan"]["eval"])

    def test_kernel_settings(self):
        self.assertEqual(roles.BASES["gemma3-1b"], roles.kernel_env("gemma3-1b", "retry")["S5_BASE"])
        e = roles.kernel_env("gemma4-e2b", "plan")
        self.assertEqual("plan", e["S5_ROLE"]); self.assertIn("gemma-4", e["S5_BASE"]); self.assertEqual("1", e["S5_SPLIT_GPUS"])


if __name__ == "__main__":
    unittest.main()
