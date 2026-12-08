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


def skill(kind, n=0):
    sysm = {"role": "system", "content": "BASE\nSkills (load one when needed): {\"load_skill\":\"<name>\"}. Names: recipe-flange."}
    u = {"role": "user", "content": f"Bodies: none\nTask: make a flange {n}"}
    call = {"role": "assistant", "content": '{"load_skill":"recipe-flange"}'}
    if kind == "skill:call": ms = [sysm, u, call]
    elif kind == "skill:nocall": ms = [sysm, u, {"role": "assistant", "content": '{"tool":"hole","body":"Box 1","d":4}'}]
    else: ms = [sysm, u, call, {"role": "user", "content": "Result: # Skill: recipe-flange"}, {"role": "assistant", "content": '{"tool":"createCylinder","d":120}'}]
    r = {"messages": ms, "kind": kind, "sample": f"skill_flange_en/{3000 + n}", "src": "skill_calls"}
    if kind == "skill:continue": r["target"] = "last"
    return r


class SkillRows(unittest.TestCase):
    """Owner 2026-12-09: the role adapters are trained ON skill calling (load_skill only when the request needs a skill)."""
    def test_role_and_weights(self):
        for k in ("skill:call", "skill:continue", "skill:nocall"): self.assertEqual("worker", roles.role_of(skill(k)))
        self.assertEqual([0, 0, 1], roles.with_weights(skill("skill:call"))["weights"])
        self.assertEqual([0, 0, 1], roles.with_weights(skill("skill:nocall"))["weights"])
        self.assertEqual([0, 0, 1, 0, 1], roles.with_weights(skill("skill:continue"))["weights"])   # the call and the answer after the skill text
        r = row("team_worker"); self.assertEqual(r, roles.with_weights(r))                              # other rows untouched

    def test_split_keeps_both_formats_and_the_index(self):
        rs = [skill(k, i) for k in ("skill:call", "skill:continue", "skill:nocall") for i in range(40)] + [row("team_judge", sample=f"j{i}") for i in range(20)] + [row("team_plan", sample=f"p{i}") for i in range(20)]
        d = tempfile.mkdtemp(); rep = roles.split(rs, d, "gemma4-e2b")
        self.assertEqual(120, rep["worker"]["train"] + rep["worker"]["eval"])
        w = [json.loads(l) for l in open(os.path.join(d, "worker_train.jsonl"))]
        self.assertTrue(all("load_skill" in x["messages"][0]["content"] for x in w))               # the index stays in the system turn
        self.assertTrue(all(len(x["weights"]) == len(x["messages"]) for x in w))
        for role in ("judge", "plan", "retry"):                                                    # these roles never call a skill
            for l in open(os.path.join(d, role + "_train.jsonl")): self.assertNotIn("load_skill", json.loads(l)["messages"][-1]["content"])
        d3 = tempfile.mkdtemp(); roles.split(rs, d3, "gemma3-1b")
        g = [json.loads(l) for l in open(os.path.join(d3, "worker_train.jsonl"))]
        self.assertTrue(all(len(x["weights"]) == len(x["messages"]) and x["messages"][0]["role"] == "user" for x in g))

    def test_main_takes_only_skill_rows_of_a_stage4_file(self):
        d = tempfile.mkdtemp(); p = os.path.join(d, "s4.jsonl")
        other = {"messages": [{"role": "system", "content": "S"}, {"role": "user", "content": "x"}, {"role": "assistant", "content": '{"tool":"createBox","w":1}'}], "kind": "task", "sample": "plate-1", "src": "factory_new"}
        with open(p, "w") as f:
            for r in [other] + [skill("skill:call", i) for i in range(30)]: f.write(json.dumps(r) + "\n")
        team = os.path.join(d, "t.jsonl"); open(team, "w").write("".join(json.dumps(row("team_worker", sample=f"w{i}")) + "\n" for i in range(30)))
        self.assertEqual(0, roles.main([f"{team},{p}:skill", os.path.join(d, "o"), "gemma4-e2b"]))
        n = sum(1 for _ in open(os.path.join(d, "o", "worker_train.jsonl"))) + sum(1 for _ in open(os.path.join(d, "o", "worker_eval.jsonl")))
        self.assertEqual(60, n)   # 30 team + 30 skill, not the stage 4 task row


if __name__ == "__main__":
    unittest.main()
