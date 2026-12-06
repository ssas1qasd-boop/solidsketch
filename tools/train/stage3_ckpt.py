#!/usr/bin/env python3
"""Prints the newest complete GRPO Trainer checkpoint dir (checkpoint-<step> holding trainer_state.json and an adapter)
under <dir>; exit 1 when there is none. Used by tools/train/stage3_resume.sh (test: tests/test_grpo_kernel.py)."""
import glob, os, sys


def newest(root):
    best = None
    for d in glob.glob(os.path.join(root, "**", "checkpoint-*"), recursive=True):
        tail = os.path.basename(d).split("-")[-1]
        full = os.path.isfile(os.path.join(d, "trainer_state.json")) and glob.glob(os.path.join(d, "adapter_model.*"))
        if tail.isdigit() and full and (best is None or int(tail) > best[0]): best = (int(tail), d)
    return best[1] if best else None


if __name__ == "__main__":
    c = newest(sys.argv[1]); print(c or ""); sys.exit(0 if c else 1)
