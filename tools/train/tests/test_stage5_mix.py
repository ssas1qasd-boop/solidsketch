"""Stage 5 mix (docs/ai/STAGE5.md): quotas + spill, weights kept, the leak gate (near-duplicates of ANY eval set are
dropped, the final overlap check must be 0 or the build fails), the stage 1-4 frozen manifest, report."""
import json, os, subprocess, sys, tempfile, unittest
HERE = os.path.dirname(os.path.abspath(__file__))
MIX = os.path.join(HERE, "..", "stage5", "stage5_mix.py")
sys.path.insert(0, os.path.join(HERE, "..", "stage5"))
import stage5_mix


def row(source, task, sample, answer='{"tool":"createBox","w":10,"d":10,"h":10}'):
    return {"messages": [{"role": "system", "content": "You are the assistant of SolidSketch"}, {"role": "user", "content": "Bodies: none\nTask: " + task},
                         {"role": "assistant", "content": answer}, {"role": "user", "content": "Result: created \"Box 1\""},
                         {"role": "assistant", "content": '{"answer":"done"}'}], "weights": [0, 0, 1, 0, 1], "source": source, "sample": sample, "lang": "en"}


def write(path, rows):
    with open(path, "w", encoding="utf-8") as w:
        for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")


class Stage5Mix(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        team = [row("team_worker", f"make a block {100 + i} x {30 + i} x {12 + i} mm", f"team-train-part-en-{i:03d}") for i in range(40)]
        team += [row("team_retry", f"a disc {200 + i} mm diameter {20 + i} mm thick", f"team-train-retry-en-{i:03d}") for i in range(10)]
        # one row that is a near-duplicate of an eval item (same numbers, other words) and one with a frozen team test id
        team.append(row("team_worker", "please make a block 777 x 333 x 111 mm now", "team-train-part-en-900"))
        team.append(row("team_worker", "anything 1", "team-test-part-en-000-abcdef"))
        write(os.path.join(self.d, "team.jsonl"), team)
        write(os.path.join(self.d, "replay.jsonl"), [{"messages": [{"role": "system", "content": "s"}, {"role": "user", "content": f"q {i}"},
                                                                    {"role": "assistant", "content": "a"}], "kind": "right", "sample": f"plate/{i}"} for i in range(30)])
        write(os.path.join(self.d, "eval.jsonl"), [{"prompt": "make a block 777 x 333 x 111 mm", "sample": "chat-1"}])
        json.dump({"total": 60, "seed": 1, "sources": [{"name": "team_worker", "quota": 30}, {"name": "team_retry", "quota": 20},
                                                        {"name": "team_dispatch", "quota": 5}, {"name": "replay", "quota": 10}]},
                  open(os.path.join(self.d, "cfg.json"), "w"))
        self.frozen_ids = os.path.join(self.d, "ids.json")
        json.dump({"team": [{"id": "team-test-part-en-000-abcdef"}], "worker": []}, open(self.frozen_ids, "w"))

    def run_mix(self, *extra):
        out = os.path.join(self.d, "out")
        r = subprocess.run([sys.executable, "-I", MIX, "--config", os.path.join(self.d, "cfg.json"), "--team", os.path.join(self.d, "team.jsonl"),
                            "--replay", os.path.join(self.d, "replay.jsonl"), "--eval", os.path.join(self.d, "eval.jsonl"),
                            "--stage5-frozen", self.frozen_ids, "--out", out, *extra], capture_output=True, text=True)
        return r, out

    def test_quotas_spill_weights_and_leaks(self):
        r, out = self.run_mix()
        self.assertEqual(0, r.returncode, r.stdout + r.stderr)
        rows = [json.loads(l) for l in open(os.path.join(out, "train.jsonl"), encoding="utf-8")]
        c = {}
        for x in rows: c[x["source"]] = c.get(x["source"], 0) + 1
        # retry has only 10: its rest and the dispatch placeholder spill to team_worker (40 clean rows there)
        self.assertEqual({"team_worker": 40, "team_retry": 10, "replay": 10}, c)
        self.assertTrue(all("weights" in x for x in rows if x["source"].startswith("team_")))
        texts = json.dumps(rows, ensure_ascii=False)
        self.assertNotIn("777 x 333 x 111", texts); self.assertNotIn("team-test-part-en-000", texts)
        rep = open(os.path.join(out, "leak_report.md"), encoding="utf-8").read()
        self.assertIn("final overlap: 0", rep); self.assertIn("near-duplicate of eval", rep); self.assertIn("stage 5 frozen id", rep)

    def test_the_final_check_fails_the_build(self):
        r, out = self.run_mix("--skip-filter-for-test")
        self.assertEqual(1, r.returncode)
        self.assertIn("PROBLEM", r.stdout)

    def test_team_test_items_are_indexed_without_the_opt_in_word(self):
        self.assertEqual("make a disc 85 mm", stage5_mix.eval_text({"request": "team: make a disc 85 mm"}))
        self.assertEqual("اعمل قرص", stage5_mix.eval_text({"request": "فريق: اعمل قرص"}))
        self.assertEqual("Extrude a 45 x 55 rectangle", stage5_mix.eval_text({"task": "Extrude a 45 x 55 rectangle"}))

    def test_the_real_frozen_sets_keep_the_training_specs_out(self):
        sys.path.insert(0, os.path.join(HERE, "..", "stage5")); import specs
        d = self.d
        write(os.path.join(d, "tt.jsonl"), specs.team_test_set())
        tr = specs.train_specs(400)
        team = [row("team_worker", s["steps"][0]["text"], s["id"]) for s in tr]
        # and one training row that is the frozen item itself
        t0 = specs.team_test_set()[0]; team.append(row("team_worker", t0["steps"][0]["text"], "team-train-x"))
        write(os.path.join(d, "team.jsonl"), team)
        out = os.path.join(d, "o2")
        r = subprocess.run([sys.executable, "-I", MIX, "--config", os.path.join(d, "cfg.json"), "--team", os.path.join(d, "team.jsonl"),
                            "--eval", os.path.join(d, "tt.jsonl"), "--out", out], capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stdout)
        rep = open(os.path.join(out, "leak_report.md"), encoding="utf-8").read()
        self.assertIn("near-duplicate of eval tt.jsonl: 1", rep)

    def test_first_user_turn_is_what_is_compared(self):
        self.assertEqual("x", stage5_mix.probe_text(row("team_worker", "x", "s")))


if __name__ == "__main__":
    unittest.main()
