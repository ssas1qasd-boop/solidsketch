#!/usr/bin/env python3
"""Check (and swap the role adapters of) a Genie bundle made by agent 3's qairt npu-stage2 build (genie_bundle.py).
usage: genie_bundle_check.py <bundle_dir>                   -> prints notes and 'PROBLEM: ...' lines, exit 0 (the APK build must not hide them)
       genie_bundle_check.py <bundle_dir> --swap <bins_dir> -> copies lora-<role>.bin for worker/retry/judge/plan from <bins_dir> into the bundle
                                                              (old file kept as .bak), then checks again
Owner 2026-12-08: the 8192 APK must not ship silently without its 4 role adapters (run 47963374981 had none)."""
import json, os, shutil, sys

ROLES = ("worker", "retry", "judge", "plan")


def check(d):
    notes, problems = [], []
    cfg_path = os.path.join(d, "genie_config.json")
    if not os.path.isfile(cfg_path):
        return notes, ["no genie_config.json"]
    try:
        cfg = json.load(open(cfg_path))
        dlg = cfg["dialog"]
    except Exception as e:
        return notes, [f"genie_config.json unreadable: {e}"]
    notes.append(f"context {dlg.get('context', {}).get('size', 0)} tokens")
    model = dlg.get("engine", {}).get("model", {}).get("binary", {})
    for b in model.get("ctx-bins", []):
        p = os.path.join(d, os.path.basename(b))
        (notes if os.path.isfile(p) else problems).append(f"ctx bin {b}: " + (f"{os.path.getsize(p)} bytes" if os.path.isfile(p) else "MISSING"))
    for k in ("embedding", "perlayer-embedding"):
        lp = dlg.get(k, {}).get("lut-path")
        if lp and not os.path.isfile(os.path.join(d, os.path.basename(lp))): problems.append(f"{k} LUT {lp} MISSING")
    tok = dlg.get("tokenizer", {}).get("path")
    if tok and not os.path.isfile(os.path.join(d, os.path.basename(tok))): problems.append(f"tokenizer {tok} MISSING")
    have = [r for r in ROLES if os.path.isfile(os.path.join(d, f"lora-{r}.bin")) and os.path.getsize(os.path.join(d, f"lora-{r}.bin")) > 0]
    notes.append("adapters present: " + (", ".join(have) or "none"))
    for r in ROLES:
        if r not in have: problems.append(f"no lora-{r}.bin (the {r} seat would run on the base model)")
    listed = [a.get("name") for a in model.get("lora", {}).get("adapters", [])]
    if set(listed) != set(have): problems.append(f"config lists adapters {listed} but the files are {have}")
    if not any(f.endswith("_default_adapter.bin") for f in os.listdir(d)): notes.append("no *_default_adapter.bin (only needed if Genie asks for it)")
    return notes, problems


def swap(d, src):
    done = []
    for r in ROLES:
        s = os.path.join(src, f"lora-{r}.bin"); t = os.path.join(d, f"lora-{r}.bin")
        if not os.path.isfile(s) or os.path.getsize(s) == 0: raise SystemExit(f"PROBLEM: {s} missing or empty; nothing swapped")
    for r in ROLES:
        s = os.path.join(src, f"lora-{r}.bin"); t = os.path.join(d, f"lora-{r}.bin")
        if os.path.isfile(t): shutil.copy2(t, t + ".bak")
        shutil.copy2(s, t); done.append(r)
    return done


if __name__ == "__main__":
    a = sys.argv[1:]
    if not a: raise SystemExit(__doc__)
    d = a[0]
    if len(a) >= 3 and a[1] == "--swap": print("swapped:", ", ".join(swap(d, a[2])))
    n, p = check(d)
    for x in n: print("note:", x)
    for x in p: print("PROBLEM:", x)
