"""Owner 2026-12-07 (top priority: no stage 4 training row may have been seen in any eval or test): the near-duplicate gate.
An eval text (the user turn of a held-out / dev / test / chat-test / z2c_eval / guide-preview / exam row) refuses a training
row when they share:
  - a sample id (frozen.sid form), or a drawing id ("F-PLATE-205");
  - the normalized user text (lowercase, numbers and Arabic kept, everything else stripped);
  - 70 % or more of the row's word 5-grams that hold a specific number (2+ digits or a decimal) (the same drawing reworded; template words alone never match).
Only the user turn is compared: the system prompt (skills, rules) is shared by every row on purpose."""
import collections, re, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from frozen import sid

DRAWING_ID = re.compile(r"\bF-[A-Z0-9_]+-\d+\b")
WORD = re.compile("[0-9a-z\u0621-\u064a\u0660-\u0669]+(?:\\.[0-9]+)?")
SPECIFIC = re.compile(r"\d\d|\d\.\d")   # a number with 2+ digits or a decimal: "part 1 of 1" is template, "130" is not
OVERLAP = 0.7


def norm(text):
    return re.sub("[^0-9a-z\u0621-\u064a\u0660-\u0669]+", "", (text or "").lower())


def user_text(r):
    if "messages" in r:
        u = [m["content"] for m in r["messages"] if m.get("role") == "user"]
        return u[-1] if u else ""
    return r.get("prompt", "")


def grams(text, k=5):
    w = WORD.findall((text or "").lower())
    return {" ".join(w[i:i + k]) for i in range(len(w) - k + 1) if SPECIFIC.search(" ".join(w[i:i + k]))}


class EvalIndex:
    def __init__(self):
        self.samples = {}; self.drawings = {}; self.norms = {}; self.gram_of = collections.defaultdict(set); self.label = []
        self._counts = collections.Counter()

    def add(self, label, r):
        i = len(self.label); self.label.append(label); self._counts[label] += 1
        s = sid(r.get("sample"))
        if s: self.samples.setdefault(s, label)
        t = user_text(r)
        for d in DRAWING_ID.findall(t): self.drawings.setdefault(d, label)
        if norm(t): self.norms.setdefault(norm(t), label)
        for g in grams(t): self.gram_of[g].add(i)

    def counts(self): return dict(self._counts)

    def why(self, r):
        """The eval set a row duplicates (None = clean). A multi-turn row (skill_calls continue: the last user turn is the shared
        skill text) is also compared by its FIRST user turn, the request (owner 2026-12-09)."""
        s = sid(r.get("sample"))
        if s and s in self.samples: return self.samples[s]
        texts = [user_text(r)]
        if "messages" in r:
            us = [m["content"] for m in r["messages"] if m.get("role") == "user" and not m["content"].startswith("Result: ")]
            texts += [u for u in us if u not in texts]   # every user turn (owner 2026-12-09: near-dup on all turns); "Result:" = shared tool text
        for t in texts:
            w = self._text_why(t)
            if w: return w
        return None

    def _text_why(self, t):
        for d in DRAWING_ID.findall(t):
            if d in self.drawings: return self.drawings[d]
        if norm(t) in self.norms: return self.norms[norm(t)]
        g = grams(t)
        if g:
            hits = collections.Counter(i for x in g for i in self.gram_of.get(x, ()))
            if hits:
                i, n = hits.most_common(1)[0]
                if n >= OVERLAP * len(g): return self.label[i]
        return None
