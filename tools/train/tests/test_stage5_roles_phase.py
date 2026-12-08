"""Stage 5 role adapters inside the stage 3 kernel: the multiturn copy, the time guard, a real (tiny, CPU) training of
one role that saves an adapter and leaves the base model without it, and the grpo.py / stage3.sh hooks."""
import json, os, sys, tempfile, time, unittest
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, "..", "..", "..")
sys.path.insert(0, os.path.join(HERE, "..", "stage5"))
import roles_phase as rp
try:
    import torch, transformers, peft  # noqa
    HAVE = True
except Exception:
    HAVE = False


def block(p, a="# @@MULTITURN begin", b="# @@MULTITURN end"):
    t = open(p, encoding="utf-8").read(); return t.split(a, 1)[1].split(b, 1)[0]


class Tok:
    """A chat template of characters (one id per character, ids < 128) for the tiny model."""
    def apply_chat_template(self, msgs, add_generation_prompt=False, tokenize=True, **k):
        t = "".join(f"<{m['role'][0]}>{m['content']}|" for m in msgs) + ("<a>" if add_generation_prompt else "")
        return [ord(c) % 128 for c in t]
    def decode(self, ids, skip_special_tokens=True): return "".join(chr(int(i)) for i in ids)


ROW = {"messages": [{"role": "system", "content": "S"}, {"role": "user", "content": "q"}, {"role": "assistant", "content": "ok"}], "weights": [0, 0, 1]}


class RolesPhase(unittest.TestCase):
    def test_multiturn_copy_is_identical(self):
        self.assertEqual(block(os.path.join(HERE, "..", "stage5", "multiturn.py")), block(os.path.join(HERE, "..", "stage5", "roles_phase.py")))

    def test_smallest_roles_first(self):
        self.assertEqual(("plan", "judge", "retry", "worker"), rp.S5_ROLES)

    @unittest.skipUnless(HAVE, "torch / transformers / peft not installed")
    def test_time_guard_skips_a_role_that_does_not_fit(self):
        m = self.tiny()
        m2, res = rp.s5_train_role(m, Tok(), "worker", [ROW] * 4, [], tempfile.mkdtemp(), t0=time.time() - 11.4 * 3600)
        self.assertEqual("not enough session time", res["skipped"]); self.assertIs(m, m2)

    @unittest.skipUnless(HAVE, "torch / transformers / peft not installed")
    def test_one_role_trains_saves_and_unloads(self):
        m = self.tiny(); out = tempfile.mkdtemp()
        n0 = sum(p.numel() for p in m.parameters())
        m2, res = rp.s5_train_role(m, Tok(), "judge", [ROW] * 8, [ROW], out, t0=time.time(), acc=2, epochs=1, device="cpu")
        self.assertTrue(os.path.exists(os.path.join(out, "adapter_model.safetensors")))
        self.assertEqual(8, res["seen"]); self.assertEqual(1, res["eval_of"])
        self.assertEqual(n0, sum(p.numel() for p in m2.parameters()))   # the adapter is gone from the base
        self.assertTrue(json.load(open(os.path.join(out, "eval.json")))["rows_eval"])

    def test_role_loss_never_copies_all_logits_to_fp32(self):
        # lora-g v4 OOM (2026-12-08): logits.float() on a 4.5k-token row x 262k vocab = 4.4 GiB on GPU 0. Only supervised rows go to fp32.
        s = open(os.path.join(HERE, "..", "stage5", "roles_phase.py"), encoding="utf-8").read()
        self.assertNotIn("logits.float()", s)
        self.assertIn("lab_t != -100", s)

    def test_grpo_and_stage3_hooks(self):
        g = open(os.path.join(ROOT, "tools/train/kernel/grpo.py"), encoding="utf-8").read()
        self.assertEqual(1, g.count("# @@S5ROLES@@"))
        self.assertIn('MODE == "full"', g.split("# @@S5ROLES@@", 1)[1][:2000])
        sh = open(os.path.join(ROOT, "tools/train/stage3.sh"), encoding="utf-8").read()
        self.assertIn("roles_phase.py", sh); self.assertIn("solidsketch-ai-train-s5w", sh)

    def tiny(self):
        from transformers import Gemma3TextConfig, AutoModelForCausalLM
        torch.manual_seed(0)
        return AutoModelForCausalLM.from_config(Gemma3TextConfig(vocab_size=128, hidden_size=32, intermediate_size=64, num_hidden_layers=1,
                                                                 num_attention_heads=2, num_key_value_heads=1, head_dim=16))


if __name__ == "__main__":
    unittest.main()
