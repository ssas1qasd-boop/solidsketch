"""Stage 5 LoRA-per-role bench: the request bodies and the summary (the server itself runs only on the runner)."""
import os, sys, unittest
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "stage5"))
import lora_bench as lb


class LoraBench(unittest.TestCase):
    def test_one_adapter_on_per_request(self):
        b = lb.req(2)
        self.assertEqual([0.0, 0.0, 1.0, 0.0], [x["scale"] for x in b["lora"]])
        self.assertNotIn("lora", lb.req(None))

    def test_summary(self):
        self.assertEqual({"n": 3, "median_ms": 20, "mean_ms": 20}, lb.summarize([30, 10, 20]))


if __name__ == "__main__":
    unittest.main()
