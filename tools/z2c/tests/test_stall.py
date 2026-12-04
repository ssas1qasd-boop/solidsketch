"""convert.py's stall watchdog (CI 47325645781, 2026-12-04: shards 4 and 5 hung for hours on one sample inside the
kernel while the other 8 shards took 30 min). A sample that gives no result for Z2C_STALL seconds is written as
"timeout" in done.jsonl, its worker is killed and the rest still converts. Run: python3 tools/z2c/tests/test_stall.py"""
import json, multiprocessing as mp, os, sys, tempfile, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import convert


def fake(s):
    if s["uuid"] == "hang": time.sleep(10 ** 6)
    return {"uuid": s["uuid"], "calls": [], "truth": {}}


if __name__ == "__main__":
    mp.set_start_method("fork")
    convert.convert = fake
    with tempfile.TemporaryDirectory() as d:
        src = os.path.join(d, "s.jsonl"); out = os.path.join(d, "out")
        with open(src, "w") as f:
            for u in ["a", "hang", "b", "c", "d", "e"]: f.write(json.dumps({"uuid": u, "split": "train", "ops": []}) + "\n")
        os.environ["Z2C_STALL"] = "3"; sys.argv = ["convert.py", src, out]
        t = time.time(); convert.main(); took = time.time() - t
        rows = {json.loads(l)["uuid"]: json.loads(l) for l in open(os.path.join(out, "done.jsonl"))}
        assert set(rows) == {"a", "hang", "b", "c", "d", "e"}, rows
        assert rows["hang"]["why"] == "timeout" and not rows["hang"]["ok"], rows["hang"]
        assert all(rows[u]["ok"] for u in "abcde"), rows
        assert took < 30, took
    print("stall watchdog: 1/1")
