"""Stage 5 untrained adapters from a config only (meta device): shapes and PEFT keys for a tiny Gemma 3 text model."""
import json, os, sys, tempfile, unittest
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "stage5"))
try:
    import torch, transformers, peft, accelerate  # noqa
    HAVE = True
except Exception:
    HAVE = False


@unittest.skipUnless(HAVE, "torch / transformers / peft / accelerate not installed")
class LoraMeta(unittest.TestCase):
    def test_the_towers_are_left_out(self):
        import re, make_lora_meta as mlm
        t = re.compile(mlm.TARGET)
        self.assertTrue(t.fullmatch("model.language_model.layers.3.self_attn.q_proj"))
        self.assertTrue(t.fullmatch("model.layers.0.self_attn.o_proj"))
        self.assertFalse(t.fullmatch("model.vision_tower.encoder.layers.3.self_attn.q_proj"))
        self.assertFalse(t.fullmatch("model.audio_tower.layers.1.self_attn.k_proj"))

    def test_tiny_gemma3(self):
        import make_lora_meta as mlm
        from transformers import Gemma3TextConfig
        from safetensors.torch import load_file
        d = tempfile.mkdtemp()
        Gemma3TextConfig(vocab_size=128, hidden_size=64, intermediate_size=128, num_hidden_layers=2, num_attention_heads=4,
                         num_key_value_heads=1, head_dim=16).save_pretrained(d)
        out = tempfile.mkdtemp()
        self.assertEqual(0, mlm.main([d, out, "worker", "judge"]))
        sd = load_file(os.path.join(out, "lora-worker", "adapter_model.safetensors"))
        self.assertEqual(2 * 4 * 2, len(sd))   # 2 layers x q k v o x (A, B)
        k = [x for x in sd if "layers.0.self_attn.k_proj.lora_B" in x][0]
        self.assertEqual((16, 16), tuple(sd[k].shape))   # k_proj out = 1 kv head x 16
        self.assertTrue(k.startswith("base_model.model."))
        self.assertEqual(16, json.load(open(os.path.join(out, "lora-judge", "adapter_config.json")))["r"])


if __name__ == "__main__":
    unittest.main()
