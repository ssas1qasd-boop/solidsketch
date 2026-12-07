"""Stage 5 worker bench: scoring (same tool and keys, numbers within 1 %), per command counts, the two parallel modes."""
import json, os, sys, time, unittest
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "stage5"))
import worker_bench as wb, specs


class Fake:
    """Answers the gold for half the commands; 'serial' engines hold one lock (no real parallelism inside one engine)."""
    lock = None
    def __init__(self, gold, serial):
        import threading
        self.gold = gold; self.l = threading.Lock() if serial else None
    def create_conversation(self, system):
        eng = self
        class C:
            def send(_, text, regex):
                task = text.split("\nTask: ", 1)[1]; g = eng.gold[task]
                if eng.l:
                    with eng.l: time.sleep(0.02)
                else: time.sleep(0.02)
                return g["gold"] if g["command"] in ("hole", "fillet", "combine", "loft", "sweep") else '{"answer":"done"}'
            def close(_): pass
        return C()


class WorkerBench(unittest.TestCase):
    def test_scoring(self):
        g = '{"tool":"hole","body":"Body 1","d":8,"axis":"z","x":20,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}'
        self.assertTrue(wb.passed(g, g))
        self.assertTrue(wb.passed(g.replace('"d":8', '"d":8.04'), g))
        self.assertFalse(wb.passed(g.replace('"d":8', '"d":9'), g))
        self.assertFalse(wb.passed('{"answer":"I drilled it"}', g))
        self.assertFalse(wb.passed(g.replace(',"cdepth":0', ''), g))
        wrapped = '```json\n{"tool":"hole","arguments":{"body":"Body 1","d":8,"axis":"z","x":20,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}}\n```'
        self.assertFalse(wb.passed(wrapped, g)); self.assertTrue(wb.lenient(wrapped, g))

    def test_run_counts_and_parallel_modes(self):
        tasks = specs.worker_test_set()[::10]
        gold = {t["task"]: t for t in tasks}
        res = wb.run(lambda: Fake(gold, serial=True), tasks, {c: "S " + c for c in specs.WORKER_CMDS}, None, 4)
        self.assertEqual(20, res["of"])
        self.assertEqual(10, res["pass"])      # 5 of 10 commands, 2 tasks each
        p = res["parallel"]
        self.assertLess(p["a_speedup"], 1.5)   # one serial engine: no real parallelism
        self.assertGreater(p["b_speedup"], 2.0)  # 4 engines: in parallel
        json.dumps(res)


if __name__ == "__main__":
    unittest.main()
