"""Stage 5 worker push script, dry run: kernel settings and metadata per base and role, and the refusals."""
import json, os, subprocess, unittest
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")


def run(*a):
    return subprocess.run(["bash", "tools/train/stage5_push_worker.sh", "u", *a], cwd=ROOT, capture_output=True, text=True, env=dict(os.environ, DRY="1"))


class PushWorker(unittest.TestCase):
    def test_role_kernel(self):
        r = run("gemma3-1b", "judge"); self.assertEqual(0, r.returncode, r.stdout + r.stderr)
        k = os.path.join(ROOT, "build/kaggle/kernel-solidsketch-s5w-gemma3-1b-judge")
        m = json.load(open(os.path.join(k, "kernel-metadata.json")))
        self.assertEqual(["google/gemma-3/transformers/gemma-3-1b-it/1"], m["model_sources"]); self.assertEqual(["u/solidsketch-ai-train-s5w"], m["dataset_sources"])
        src = open(os.path.join(k, "kernel_worker.py")).read()
        self.assertIn('"S5_ROLE", "judge"', src); self.assertIn("/kaggle/input/solidsketch-ai-train-s5w/roles-gemma3-1b", src)
        self.assertIn('"/kaggle/input/gemma-3/transformers/gemma-3-1b-it/1"', src)

    def test_single_and_e2b(self):
        self.assertEqual(0, run("gemma3-1b", "single").returncode)
        src = open(os.path.join(ROOT, "build/kaggle/kernel-solidsketch-s5w-gemma3-1b-single/kernel_worker.py")).read()
        self.assertIn('"S5_ROLE", ""', src)
        r = run("gemma4-e2b", "plan"); self.assertEqual(0, r.returncode, r.stdout)
        self.assertIn('"S5_SPLIT_GPUS", "1"', open(os.path.join(ROOT, "build/kaggle/kernel-solidsketch-s5w-gemma4-e2b-plan/kernel_worker.py")).read())
        self.assertNotEqual(0, run("gemma4-e2b", "single").returncode)
        r = run("stage2-e2b", "worker"); self.assertEqual(0, r.returncode, r.stdout + r.stderr)
        k = os.path.join(ROOT, "build/kaggle/kernel-solidsketch-s5w-stage2-e2b-worker")
        self.assertEqual(["u/solidsketch-lora-z"], json.load(open(os.path.join(k, "kernel-metadata.json")))["kernel_sources"])
        src = open(os.path.join(k, "kernel_worker.py")).read()
        self.assertIn('"S5_INIT", "/kaggle/input/solidsketch-lora-z"', src); self.assertIn("roles-gemma4-e2b", src)
        self.assertNotEqual(0, run("gemma3-1b", "chef").returncode)


if __name__ == "__main__":
    unittest.main()
