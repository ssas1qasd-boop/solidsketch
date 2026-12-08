"""Stage 5 LoRA per role (owner decision 2026-12-07): role split of the stage 5 rows, model formats per base, kernel role
mode settings, and no row in two roles."""
import json, os, sys, tempfile, unittest
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "stage5")); sys.path.insert(0, os.path.join(HERE, ".."))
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


# ---- owner 2026-12-09 ~02:00 / 02:10 UTC: ALL 4 adapters (and the base) call load_skill on demand, in every mode ----
import skill_rows as SR
SK_DIR = os.path.join(HERE, "..", "..", "..", "app", "src", "debug", "assets", "ai", "skills")
SKILLS = SR.load_skills(SK_DIR); IDX = SR.index_line(SKILLS)
LIAISON = "You are the liaison of an AI team in SolidSketch (CAD). Split the user's request into steps."
JUDGE = 'You check one CAD step of SolidSketch. Answer with ONE line: {"ok":true} or {"ok":false,"why":"<short reason>"}.'
WORKER = "You are the assistant of SolidSketch, a CAD app. BASE.\nYou are Agent 1 of 1. Do only this task: X\nWrite your final {\"answer\"} in English."


def trow(source, system, user, answers, sample, weights=None, extra=()):
    ms = [{"role": "system", "content": system}, {"role": "user", "content": user}, {"role": "assistant", "content": answers[0]}]
    for u, a in zip(extra, answers[1:]): ms += [{"role": "user", "content": u}, {"role": "assistant", "content": a}]
    return {"messages": ms, "weights": weights or [1 if m["role"] == "assistant" else 0 for m in ms], "source": source, "kind": "", "sample": sample}


PLAN = json.dumps({"steps": [{"title": "disc", "do": "make the disc"}, {"title": "hub", "do": "make the hub"}]})
OK = '{"ok":true}'


class OnDemand(unittest.TestCase):
    def test_recipe_in_the_prompt_becomes_a_call_and_the_result(self):
        r = trow("team_worker", WORKER + "\n# Skill: solidsketch-commands\nOLD\n# Skill: recipe-flange\nOLD RECIPE\n", "Bodies: none\nTask: make a flange", ['{"tool":"createCylinder","d":120}', '{"answer":"done"}'], "w1", extra=["Result: created Cylinder 1"])
        o = roles.on_demand(r, SKILLS)
        m = o["messages"]
        self.assertNotIn("# Skill:", m[0]["content"]); self.assertTrue(m[0]["content"].endswith(IDX)); self.assertTrue(m[0]["content"].startswith(WORKER))
        self.assertEqual('{"load_skill":"recipe-flange"}', m[2]["content"]); self.assertEqual("Result: " + SR.load_text(SKILLS, "recipe-flange"), m[3]["content"])
        self.assertEqual([x["content"] for x in r["messages"][2:]], [x["content"] for x in m[4:]])     # the old turns follow unchanged
        self.assertEqual([0, 0, 1, 0, 1, 0, 1], o["weights"]); self.assertEqual(len(m), len(o["weights"]))

    def test_no_recipe_means_no_call_and_the_answer_is_kept(self):
        r = trow("team_worker", WORKER + "\n# Skill: solidsketch-commands\nOLD\n", "Bodies: none\nTask: copy Box 1", ['{"tool":"linearPattern","body":"Box 1","n":2}'], "w2")
        o = roles.on_demand(r, SKILLS)
        self.assertEqual(3, len(o["messages"])); self.assertEqual(r["messages"][2], o["messages"][2]); self.assertEqual([0, 0, 1], o["weights"])
        self.assertTrue(o["messages"][0]["content"].endswith(IDX))
        self.assertEqual(o, roles.on_demand(o, SKILLS))     # already on demand: unchanged

    def test_plan_and_judge_keep_their_json_and_get_the_index(self):
        n_call = 0
        for i in range(40):
            for src, sysm, user, ans in (("team_plan", LIAISON, f"Make a flange {i}", PLAN), ("team_judge", JUDGE, f"Step: make a flange {i}\nBodies before: none\nBodies after: Cylinder 1", OK)):
                o = roles.on_demand(trow(src, sysm, user, [ans], f"{src}{i}"), SKILLS)
                self.assertTrue(o["messages"][0]["content"].startswith(sysm) and o["messages"][0]["content"].endswith(IDX))
                self.assertEqual(ans, o["messages"][-1]["content"]); json.loads(o["messages"][-1]["content"])      # the role's own format
                if len(o["messages"]) == 5:
                    n_call += 1; self.assertEqual('{"load_skill":"recipe-flange"}', o["messages"][2]["content"]); self.assertTrue(o["messages"][3]["content"].startswith("Result: # Skill: recipe-flange"))
                else: self.assertEqual(3, len(o["messages"]))
        self.assertTrue(10 <= n_call <= 40, n_call)         # about a quarter of the matching rows load the recipe, the rest never call
        o = roles.on_demand(trow("team_plan", LIAISON, "Make a plate", [PLAN], "x"), SKILLS)   # same input, same output
        self.assertEqual(o, roles.on_demand(trow("team_plan", LIAISON, "Make a plate", [PLAN], "x"), SKILLS))

    def test_every_mode_has_calls_continues_and_nocalls_in_the_role_files(self):
        rs = []
        for i in range(60):
            rs += [trow("team_worker", WORKER + "\n# Skill: recipe-plate\nOLD\n", f"Task: make a plate {i}", ['{"tool":"createBox","w":1}'], f"wp{i}"),
                   trow("team_worker", WORKER + "\n# Skill: solidsketch-commands\nOLD\n", f"Task: copy Box {i}", ['{"tool":"copy"}'], f"wc{i}"),
                   trow("team_retry", WORKER + "\n# Skill: recipe-bushing\nOLD\n", f"Task: make a bushing {i}\nthe part is 1 mm", ['{"tool":"createCylinder","d":40}'], f"rr{i}"),
                   trow("team_nudge", WORKER + "\n# Skill: solidsketch-commands\nOLD\n", f"Task: x {i}", ['{"answer":"made"}', '{"tool":"createBox","w":2}'], f"rn{i}", extra=["Tool error: nothing is built yet (no tool was called)."]),
                   trow("team_plan", LIAISON, f"Make a bushing {i}", [PLAN], f"pl{i}"), trow("team_judge", JUDGE, f"Step: make a plate {i}\nBodies before: none\nBodies after: Box 1", [OK], f"ju{i}")]
        d = tempfile.mkdtemp(); roles.split(rs, d, "gemma4-e2b", skills=SK_DIR)
        for role in ("worker", "retry", "judge", "plan"):
            ms = [json.loads(l)["messages"] for l in open(os.path.join(d, role + "_train.jsonl"))]
            self.assertTrue(all(IDX in m[0]["content"] and "# Skill:" not in m[0]["content"] for m in ms), role)
            self.assertTrue(any(len(m) >= 5 and "load_skill" in m[2]["content"] for m in ms), role + ": a call row")
            self.assertTrue(any(all("load_skill" not in x["content"] for x in m if x["role"] == "assistant") for m in ms), role + ": a no-call row")
        j = [json.loads(l)["messages"] for l in open(os.path.join(d, "judge_train.jsonl"))]
        self.assertTrue(all(m[-1]["content"] == OK for m in j))        # the judge's last word is always its JSON
        p = [json.loads(l)["messages"] for l in open(os.path.join(d, "plan_train.jsonl"))]
        self.assertTrue(all(json.loads(m[-1]["content"]).get("steps") for m in p))

    def test_gemma3_keeps_weights_and_the_index(self):
        r = roles.on_demand(trow("team_worker", WORKER + "\n# Skill: recipe-plate\nOLD\n", "Task: plate", ['{"tool":"createBox","w":1}'], "g1"), SKILLS)
        g = roles.fmt(r, "gemma3-1b")
        self.assertEqual("user", g["messages"][0]["role"]); self.assertIn("load_skill", g["messages"][0]["content"]); self.assertEqual(len(g["messages"]), len(g["weights"]))

    def test_call_format_is_mode_agnostic(self):
        """Owner 2026-12-09 02:30: two modes now (commands, team format); a later mode needs no retraining of the calling itself:
        the call line, the Result text and the index line are the same string in every system, and a system of an unknown mode is handled the same."""
        NEWMODE = "You are the DESIGNER of a mode that does not exist yet. Answer with one JSON line."
        rows = [trow("team_worker", WORKER + "\n# Skill: recipe-flange\nOLD\n", "Task: make a flange", ['{"tool":"createCylinder","d":9}'], "a1"),          # commands / team worker
                trow("team_retry", WORKER + "\n# Skill: recipe-flange\nOLD\n", "Task: make a flange\nthe part is 1 mm", ['{"tool":"createCylinder","d":9}'], "a2"),
                trow("team_plan", LIAISON + "\n# Skill: recipe-flange\nOLD\n", "Make a flange", [PLAN], "a3"),
                trow("team_judge", JUDGE + "\n# Skill: recipe-flange\nOLD\n", "Step: make a flange", [OK], "a4"),
                dict(trow("team_worker", NEWMODE + "\n# Skill: recipe-flange\nOLD\n", "Make a flange", ['{"x":1}'], "a5"))]
        outs = [roles.on_demand(r, SKILLS) for r in rows]
        self.assertEqual(1, len({o["messages"][2]["content"] for o in outs}))      # one call line
        self.assertEqual(1, len({o["messages"][3]["content"] for o in outs}))      # one Result text
        self.assertTrue(all(o["messages"][0]["content"].endswith(IDX) for o in outs))   # one index line, appended to whatever the mode's system is
        self.assertTrue(outs[-1]["messages"][0]["content"].startswith(NEWMODE) and outs[-1]["messages"][-1]["content"] == '{"x":1}')


if __name__ == "__main__":
    unittest.main()
