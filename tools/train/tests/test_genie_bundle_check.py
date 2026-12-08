import json, os, subprocess, sys, tempfile, unittest
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "..", "export"))
import genie_bundle_check as g


def bundle(d, roles=(), listed=None, ctx=8192):
    cfg = {"dialog": {"context": {"size": ctx}, "tokenizer": {"path": "tokenizer.json"},
           "engine": {"model": {"binary": {"ctx-bins": ["m.bin"], "lora": {"adapters": [{"name": r} for r in (roles if listed is None else listed)]}}}},
           "embedding": {"lut-path": "./e.bin"}, "perlayer-embedding": {"lut-path": "./p.bin"}}}
    json.dump(cfg, open(os.path.join(d, "genie_config.json"), "w"))
    for f in ("m.bin", "tokenizer.json", "e.bin", "p.bin"): open(os.path.join(d, f), "wb").write(b"x")
    for r in roles: open(os.path.join(d, f"lora-{r}.bin"), "wb").write(b"old")


class T(unittest.TestCase):
    def test_bundle_without_adapters_is_reported(self):   # run 47963374981: base only
        with tempfile.TemporaryDirectory() as d:
            bundle(d); n, p = g.check(d)
            self.assertIn("context 8192 tokens", n)
            for r in g.ROLES: self.assertTrue(any(f"lora-{r}.bin" in x for x in p), r)

    def test_complete_bundle_has_no_problem(self):
        with tempfile.TemporaryDirectory() as d:
            bundle(d, g.ROLES); self.assertEqual([], g.check(d)[1])

    def test_missing_ctx_bin_and_config_mismatch(self):
        with tempfile.TemporaryDirectory() as d:
            bundle(d, g.ROLES, listed=["worker"]); os.remove(os.path.join(d, "m.bin"))
            p = g.check(d)[1]; self.assertTrue(any("ctx bin" in x for x in p)); self.assertTrue(any("config lists" in x for x in p))

    def test_swap_replaces_the_four_bins_and_keeps_a_backup(self):
        with tempfile.TemporaryDirectory() as d, tempfile.TemporaryDirectory() as s:
            bundle(d, g.ROLES)
            for r in g.ROLES: open(os.path.join(s, f"lora-{r}.bin"), "wb").write(b"new-" + r.encode())
            g.swap(d, s)
            for r in g.ROLES:
                self.assertEqual(b"new-" + r.encode(), open(os.path.join(d, f"lora-{r}.bin"), "rb").read())
                self.assertEqual(b"old", open(os.path.join(d, f"lora-{r}.bin.bak"), "rb").read())
            self.assertEqual([], g.check(d)[1])

    def test_swap_with_a_missing_bin_changes_nothing(self):
        with tempfile.TemporaryDirectory() as d, tempfile.TemporaryDirectory() as s:
            bundle(d, g.ROLES); open(os.path.join(s, "lora-worker.bin"), "wb").write(b"new")
            with self.assertRaises(SystemExit): g.swap(d, s)
            self.assertEqual(b"old", open(os.path.join(d, "lora-worker.bin"), "rb").read())

if __name__ == "__main__": unittest.main()
