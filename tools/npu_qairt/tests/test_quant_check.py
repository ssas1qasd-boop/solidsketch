import sys, os, numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from quant_check import compare, V

def test_identical_logits_agree_fully():
    rng = np.random.default_rng(0); f = rng.standard_normal((3, V)).astype(np.float32)
    r, _, _ = compare(f, f.copy(), ids=[int(f[0].argmax()), int(f[0].argmax()), int(f[1].argmax())])
    assert r["top1_agree"] == 1.0 and r["centered_cos_mean"] > 0.999 and r["float_next_acc"] == 1.0

def test_input_independent_quant_logits_show_up():
    rng = np.random.default_rng(1); f = rng.standard_normal((3, V)).astype(np.float32)
    q = np.tile(rng.standard_normal(V).astype(np.float32), (3, 1))   # the same row whatever the input
    r, _, _ = compare(f, q)
    assert r["top1_agree"] < 0.5 and abs(r["centered_cos_mean"]) < 0.05 and r["quant_rows_corr_last_vs_first"] > 0.999

if __name__ == "__main__":
    test_identical_logits_agree_fully(); test_input_independent_quant_logits_show_up(); print("ok 2/2")
