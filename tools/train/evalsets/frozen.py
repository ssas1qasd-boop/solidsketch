"""Review 2026-12-06 (stage 4 prep): the frozen eval sets. dev = what decisions may look at (the 150 held-out factory
turns + about 150 Zero-to-CAD turns), test = about 200 turns looked at only for the final report. Their sample ids and
row hashes are in tools/train/evalsets/manifest.json (committed; the rows themselves stay in the private Kaggle dataset
solidsketch-evalsets, the repo is public). Every training-data builder and the calibration gate refuse them through
Frozen.why(). No manifest yet = nothing frozen (the gates say so)."""
import hashlib, json, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import full_prompt, answer_text, to_app

MANIFEST = os.path.join(os.path.dirname(os.path.abspath(__file__)), "manifest.json")
NEW_KINDS = ("fix:same feature twice", "fix:subtractKeep reversed", "fix:revolve missing points", "fix:revolve negative r",
             "fix:target world")


def sid(label):
    """One id form for a sample: 'plate/230' (turns), 'plate-230' (chat.txt) and 'z2c/<uuid>' -> 'plate-230', 'z2c-<uuid>'."""
    return str(label or "").strip().replace("/", "-")


def user_of(r):
    """The prompt as one text (system + "\n\n" + user, the old row format) in either row format: hashes and gates
    give the same answer for a row before and after the app-format change (owner 2026-12-06 06:21)."""
    if "messages" in r: return full_prompt(r)
    return r.get("prompt", "")


def answer_of(r):
    if "messages" in r: return answer_text(r)
    return r.get("answer", "")


def h(text): return hashlib.sha256(text.encode("utf-8")).hexdigest()


def prompt_hash(r): return h(user_of(r))


def row_hash(r): return h(user_of(r) + "\x00" + answer_of(r))


def domain(r):
    """factory / z2c / new kind (each of the five), for the per-kind tables."""
    k = r.get("kind") or ""
    if k in NEW_KINDS: return k
    return "z2c" if sid(r.get("sample")).startswith("z2c-") else "factory"


EMULATOR_OK_FROM = 2000   # factory 2000+: NEW look-alike chat samples for emulator_ok (owner 2026-12-07 ~03:20), never eval
LESSONS_FROM = 1000   # factory samples from here on: stage 2 lessons only (lessons_rows.py), never eval
TEST_FROM = 230   # factory samples from here on: eval sets only (built by scripts/ai_factory.sh 260)
CHAT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "tests", "ai", "spot", "chat.txt")


def sample_number(s):
    tail = sid(s).rsplit("-", 1)[-1]
    return int(tail) if tail.isdigit() else None


def z2c_slot(s):
    """0-3 from the sample id's sha256: slot 0 = reserved for the eval sets (dev or test), 1-3 = may be trained."""
    return int(h(sid(s))[:8], 16) % 4


def z2c_bucket(s):
    """dev or test, for a reserved Zero-to-CAD sample (another bit of the same hash)."""
    return "dev" if (int(h(sid(s))[:8], 16) // 4) % 2 == 0 else "test"


def deepcad_from(chat=CHAT):
    try: n = [sample_number(l) for l in open(chat, encoding="utf-8") if l.strip().startswith("deepcad-")]
    except OSError: n = []
    return max(n) + 1 if n else TEST_FROM


def reserved(s, dc_from=None):
    """Samples kept for the eval sets whether or not the sets are built yet (stage 4 may train before plan=train-evalsets
    runs): factory 230+, DeepCAD after the chat test's last one, a quarter of Zero-to-CAD (z2c_slot 0). Never trained."""
    x = sid(s); k = sample_number(x)
    if x.startswith("z2c-"): return z2c_slot(x) == 0
    if k is None: return False
    if x.startswith("deepcad-"): return k >= (deepcad_from() if dc_from is None else dc_from)
    # owner 2026-12-07: factory 1000+ = stage 2 lessons' NEW look-alike samples (fresh seeds, lessons_rows.py); never in an eval set
    return TEST_FROM <= k < LESSONS_FROM


def file_sha(path):
    d = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""): d.update(b)
    return d.hexdigest()


HELD_N = 150   # the held-out turns train.py scores every stage on (dev's first 150 rows)


def held_out_clean(manifest=MANIFEST):
    """Indices (0-149, in train.py's order) of the held-out turns never found in a training file: the clean subset
    (train-evalsets try 1: 18 of the 150 were in a training file). From held_out_clean if build.py wrote it, else from
    held_out_leak. None when there is no manifest (unknown, so no clean score is claimed)."""
    if not os.path.isfile(manifest): return None
    m = json.load(open(manifest, encoding="utf-8"))
    if "held_out_clean" in m: return sorted(m["held_out_clean"]["indices"])
    leaked = {x["i"] for x in m.get("held_out_leak", [])}
    return [i for i in range(HELD_N) if i not in leaked]


def clean_score(rows, clean):
    """(exact, n) of train.py eval rows ({kind, got, want}, the 150 in order) on the clean indices."""
    from tables import same
    return sum(1 for i in clean if same(rows[i]["got"], rows[i]["want"])), len(clean)


def z2c_entry(man, n=100):
    """Review item #5: the manifest entry of the Zero-to-CAD 100 = dev rows right after the held-out ones (build.py writes
    dev = held-out + Zero-to-CAD), from the dev row hashes only."""
    from z2c_eval import z2c_sig
    d = man["sets"]["dev"]; nz = d["by_domain"].get("z2c", 0); start = d["n"] - nz
    if nz < n: raise ValueError(f"dev has only {nz} Zero-to-CAD rows, {n} needed")
    hs = d["row_hashes"][start:start + n]
    return {"note": "Zero-to-CAD scored on its own (review item #5): the first 100 Zero-to-CAD rows of dev, never trained",
            "set": "dev", "n": n, "indices": list(range(start, start + n)), "row_hashes": hs, "sig": z2c_sig(hs)}


def z2c_eval(manifest=MANIFEST):
    if not os.path.isfile(manifest): return None
    return json.load(open(manifest, encoding="utf-8")).get("z2c_eval")


class Frozen:
    def __init__(self, manifest=MANIFEST):
        self.path = manifest; self.built = os.path.isfile(manifest)
        m = json.load(open(manifest, encoding="utf-8")) if self.built else {"sets": {}}
        self.samples = {}; self.prompts = {}
        for name, s in m.get("sets", {}).items():
            for x in s.get("samples", []): self.samples.setdefault(x, name)
            for x in s.get("prompt_hashes", []): self.prompts.setdefault(x, name)
        # the held-out turns build.py found in a training file (held_out_leak): known, documented; leak_gate.py
        # --known-leaks lets them pass when it scans the OLD training files (evalsets.sh), never a new one
        self.leak_samples = {x["sample"] for x in m.get("held_out_leak", []) if x.get("sample")}
        self.leak_prompts = {x["prompt_hash"] for x in m.get("held_out_leak", []) if x.get("prompt_hash")}

    def known_leak(self, r):
        return sid(r.get("sample")) in self.leak_samples or prompt_hash(r) in self.leak_prompts

    def why(self, r):
        """Why a training / calibration row must not be used (None = clean)."""
        s = sid(r.get("sample"))
        if s and s in self.samples: return f"frozen {self.samples[s]} set sample {s}"
        p = prompt_hash(r)
        if p in self.prompts: return f"frozen {self.prompts[p]} set prompt"
        return None

    def split(self, rows):
        """(clean rows, refused rows)."""
        ok, bad = [], []
        for r in rows: (bad if self.why(r) else ok).append(r)
        return ok, bad

    def note(self):
        return (f"frozen eval sets: {len(self.samples)} samples, {len(self.prompts)} prompts refused" if self.built
                else "frozen eval sets: no manifest yet (tools/train/evalsets/build.py, plan=train-evalsets): nothing refused")
