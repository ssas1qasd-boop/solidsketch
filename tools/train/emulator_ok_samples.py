#!/usr/bin/env python3
"""Owner 2026-12-07 ~03:20 (emulator_ok, option c): the NEW look-alike chat samples for stage 4's emulator_ok source:
factory samples from frozen.EMULATOR_OK_FROM (2000, fresh seeds) per family, never one of the 240 chat-test ids, never
reserved for the eval sets. After stage 3: build them (AI_FACTORY_FROM=2000), run spot-chat on them with the stage 3 model
(SPOT_LIST / SPOT_FILES), then emulator_ok_rows.py.
Usage: emulator_ok_samples.py <out list.txt> [--from 2000] [--n 30] [--families plate,flange,...] [--chat chat.txt]"""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets"))
from frozen import EMULATOR_OK_FROM, CHAT, reserved, sid

FAMILIES = ["plate", "flange", "stepped_shaft", "bushing", "bolt_nut", "l_bracket", "crank_shaft"]


def pick(families, start, n, chat=CHAT):
    taken = {l.strip() for l in open(chat, encoding="utf-8") if l.strip()} if chat and os.path.exists(chat) else set()
    out = []
    for f in families:
        for k in range(max(start, EMULATOR_OK_FROM), max(start, EMULATOR_OK_FROM) + n):
            s = sid(f"{f}-{k}")
            if s not in taken and not reserved(s): out.append(s)
    return out


if __name__ == "__main__":
    a = sys.argv[1:]
    def opt(k, d): return a[a.index(k) + 1] if k in a else d
    ids = pick(opt("--families", ",".join(FAMILIES)).split(","), int(opt("--from", EMULATOR_OK_FROM)), int(opt("--n", "30")), opt("--chat", CHAT))
    open(a[0], "w").write("\n".join(ids) + "\n"); print(len(ids), "new look-alike chat samples")
