"""Review item #5 (owner-approved 2026-12-06): Zero-to-CAD scored on its own column. The 100 turns are the first 100
Zero-to-CAD rows of the frozen dev set (dev rows 150-249: reserved samples never in a training file, never z2c-exam, not
the 150 factory held-out turns), frozen in tools/train/evalsets/manifest.json as z2c_eval (indices, row hashes, sig).
The block below is copied byte for byte into kernel/train.py and kernel/grpo.py (tests/test_z2c_eval.py checks the
copies); it needs full_prompt / answer_text from the APP_FORMAT block."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from app_format import full_prompt, answer_text

# @@Z2C_EVAL begin
Z2C_DS = "solidsketch-evalsets"   # the frozen eval sets dataset (plan=train-evalsets); not attached = no Zero-to-CAD column


def z2c_sig(hashes):
    """One sha256 over the row hashes, in order: the same 100 turns <=> the same sig (manifest z2c_eval.sig)."""
    import hashlib
    return hashlib.sha256("\n".join(hashes).encode("utf-8")).hexdigest()


def z2c_load(root, slug, n):
    """The first n Zero-to-CAD rows of <root>/**/<slug>/dev.jsonl and {n, sig, note}; ([], note) when it is not there."""
    import glob, hashlib, json
    hits = sorted(f for f in glob.glob(f"{root}/**/dev.jsonl", recursive=True) if f"/{slug}/" in f)
    if not hits: return [], {"n": 0, "note": f"{slug} not attached: no Zero-to-CAD score"}
    dev = [json.loads(l) for l in open(hits[0], encoding="utf-8") if l.strip()]
    z = [r for r in dev if r.get("domain") == "z2c"][:n]
    hs = [hashlib.sha256((full_prompt(r) + "\x00" + answer_text(r)).encode("utf-8")).hexdigest() for r in z]
    return z, {"n": len(z), "sig": z2c_sig(hs), "note": f"first {len(z)} Zero-to-CAD rows of the frozen dev set"}
# @@Z2C_EVAL end

load, sig = z2c_load, z2c_sig
N = 100


def block(path):
    t = open(path, encoding="utf-8").read()
    return t.split("# @@Z2C_EVAL begin", 1)[1].split("# @@Z2C_EVAL end", 1)[0]
