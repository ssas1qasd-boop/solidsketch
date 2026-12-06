"""Review 2026-12-06 (stage 4 prep): the frozen eval sets. dev = what decisions may look at (the 150 held-out factory
turns + about 150 Zero-to-CAD turns), test = about 200 turns looked at only for the final report. Their sample ids and
row hashes are in tools/train/evalsets/manifest.json (committed; the rows themselves stay in the private Kaggle dataset
solidsketch-evalsets, the repo is public). Every training-data builder and the calibration gate refuse them through
Frozen.why(). No manifest yet = nothing frozen (the gates say so)."""
import hashlib, json, os

MANIFEST = os.path.join(os.path.dirname(os.path.abspath(__file__)), "manifest.json")
NEW_KINDS = ("fix:same feature twice", "fix:subtractKeep reversed", "fix:revolve missing points", "fix:revolve negative r",
             "fix:target world")


def sid(label):
    """One id form for a sample: 'plate/230' (turns), 'plate-230' (chat.txt) and 'z2c/<uuid>' -> 'plate-230', 'z2c-<uuid>'."""
    return str(label or "").strip().replace("/", "-")


def user_of(r):
    if "messages" in r: return next((m.get("content", "") for m in r["messages"] if m.get("role") == "user"), "")
    return r.get("prompt", "")


def answer_of(r):
    if "messages" in r: return next((m.get("content", "") for m in r["messages"] if m.get("role") == "assistant"), "")
    return r.get("answer", "")


def h(text): return hashlib.sha256(text.encode("utf-8")).hexdigest()


def prompt_hash(r): return h(user_of(r))


def row_hash(r): return h(user_of(r) + "\x00" + answer_of(r))


def domain(r):
    """factory / z2c / new kind (each of the five), for the per-kind tables."""
    k = r.get("kind") or ""
    if k in NEW_KINDS: return k
    return "z2c" if sid(r.get("sample")).startswith("z2c-") else "factory"


def file_sha(path):
    d = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""): d.update(b)
    return d.hexdigest()


class Frozen:
    def __init__(self, manifest=MANIFEST):
        self.path = manifest; self.built = os.path.isfile(manifest)
        m = json.load(open(manifest, encoding="utf-8")) if self.built else {"sets": {}}
        self.samples = {}; self.prompts = {}
        for name, s in m.get("sets", {}).items():
            for x in s.get("samples", []): self.samples.setdefault(x, name)
            for x in s.get("prompt_hashes", []): self.prompts.setdefault(x, name)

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
