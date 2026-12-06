"""Owner 2026-12-05, stage 3: learning by reward (GRPO) on top of stage 2. Verifiable rewards, no reward model: every
training turn has its right answer (the factory's own map line, task call or fix), so each sampled answer is scored by
fixed checks against it and against the parts the prompt lists. Several parts, not 0/1 (gemma.ai's GRPO guide: a group
that scores 0 everywhere teaches nothing early on). Up to 3.0 points:
  format  0.5   one non-empty JSON object, nothing else (0.25), with the right answer's top-level keys (0.25)
  refs    0.5   every part it names (body / target / with / on / repeat) is a part id the prompt lists, and target != with;
                0 when the right answer names parts and this one names none (review 2026-12-06: `{}` got a sure 1.0)
  match   2.0   share of the right answer's leaf values it gets right (numbers within 1e-6 relative), +bonus when exact
The kernel (tools/train/kernel/grpo.py) gets this file embedded by tools/train/stage3.sh."""
import json, re

REF_KEYS = ("body", "target", "with", "on", "repeat")
PART_ID = re.compile(r"\[([A-Z]{1,3}\d+)\]")


def text_of(completion):
    """TRL gives a conversational completion as [{"role": "assistant", "content": ...}], a plain one as a string."""
    if isinstance(completion, list) and completion: completion = completion[-1].get("content", "")
    return str(completion or "").strip()


def parse(t):
    """The answer as one JSON object, or None (a fenced block or a second object is a format error)."""
    try: o = json.loads(t)
    except Exception: return None
    return o if isinstance(o, dict) else None


def leaves(o, path=""):
    if isinstance(o, dict):
        out = {}
        for k, v in o.items(): out.update(leaves(v, f"{path}/{k}"))
        return out or {path: {}}
    if isinstance(o, list):
        out = {}
        for i, v in enumerate(o): out.update(leaves(v, f"{path}[{i}]"))
        return out or {path: []}
    return {path: o}


def same_value(a, b):
    if isinstance(a, bool) or isinstance(b, bool): return a == b
    if isinstance(a, (int, float)) and isinstance(b, (int, float)):
        return abs(a - b) <= 1e-6 * max(1.0, abs(a), abs(b))
    return a == b


def part_ids(prompt):
    """The part ids the prompt offers ("Parts: T1 plate [PL1]; ..."); the last "Parts:" line is the current one."""
    lines = [l for l in prompt.splitlines() if l.startswith("Parts:")]
    return set(PART_ID.findall(lines[-1])) if lines else set()


def refs_of(o):
    c = o.get("call") if isinstance(o.get("call"), dict) else {}
    return [str(d[k]) for d in (o, c) for k in REF_KEYS if k in d and isinstance(d[k], str)]


def format_reward(completion, gold=None):
    """An empty object or an empty answer gets nothing (review 2026-12-06: no sure score for `{}`)."""
    o = parse(text_of(completion))
    if not o: return 0.0
    g = parse(gold) if gold is not None else None
    return 0.25 + (0.25 if g is None or set(o) == set(g) else 0.0)


def refs_reward(completion, prompt, gold=None):
    o = parse(text_of(completion))
    if not o: return 0.0
    c = o.get("call") if isinstance(o.get("call"), dict) else {}
    if c.get("target") is not None and c.get("target") == c.get("with"): return 0.0
    rs = refs_of(o)
    g = parse(gold) if gold is not None else None
    if not rs: return 0.0 if g and refs_of(g) else 0.5
    ids = part_ids(prompt)
    return 0.5 * sum(r in ids for r in rs) / len(rs)


def match_reward(completion, gold):
    o, g = parse(text_of(completion)), parse(gold)
    if o is None or g is None: return 0.0
    if o == g: return 2.0
    lo, lg = leaves(o), leaves(g)
    keys = set(lo) | set(lg)
    right = sum(k in lo and k in lg and same_value(lo[k], lg[k]) for k in keys)
    return 1.5 * right / max(1, len(keys))   # 1.5 at most when not exact: the last 0.5 only for the whole answer


def prompt_text(prompt):
    if isinstance(prompt, list): return "\n".join(m.get("content", "") for m in prompt if isinstance(m, dict))
    return str(prompt)


# TRL GRPOTrainer reward functions: (prompts, completions, **dataset columns) -> list of floats
def _golds(kw, n): return kw.get("gold") or [None] * n
def r_format(prompts, completions, **kw): return [format_reward(c, g) for c, g in zip(completions, _golds(kw, len(completions)))]
def r_refs(prompts, completions, **kw):
    return [refs_reward(c, prompt_text(p), g) for p, c, g in zip(prompts, completions, _golds(kw, len(completions)))]
def r_match(prompts, completions, gold, **kw): return [match_reward(c, g) for c, g in zip(completions, gold)]
REWARDS = [r_format, r_refs, r_match]


def total(prompt, completion, gold):
    return format_reward(completion, gold) + refs_reward(completion, prompt_text(prompt), gold) + match_reward(completion, gold)
