"""Owner decision 2026-12-06 06:21: training rows in the app's prompt format. The system prompt is its own system
message, as AiService.kt sends it (ConversationConfig systemInstruction = the system, then the user message), rendered by
Gemma 4's chat template ('<|turn>system\\n' + system | trim + '<turn|>\\n' + '<|turn>user\\n' ...). The rows of stages 1-3
(datasets v1, v2, z2c) have the old format: one user message = system + "\\n\\n" + prompt; to_app() splits them exactly
(the app's systems hold no blank line and end with "\\n"; a how-to question is one line, so its split is the last blank line;
checked on a whole Zero-to-CAD turn shard: 36,939 of 36,939 rows split back to their system and prompt).
The block between the markers is copied as it is into kernel/train.py, kernel/grpo.py and kernel/score.py (single-file
Kaggle kernels); tests/test_app_format.py checks the copies are identical."""
# @@APP_FORMAT begin
def split_old(content, kind=""):
    """An old row's user text (system + "\\n\\n" + prompt) -> (system, prompt); ("", content) when it has no system."""
    if not content.startswith("You are"): return "", content
    if kind == "howto":
        i = content.rfind("\n\n")
        return (content[:i], content[i + 2:]) if i > 0 else ("", content)
    i = content.find("\n\n")
    if i < 0: return "", content
    if content[i:i + 3] == "\n\n\n": return content[:i + 1], content[i + 3:]   # the system's own last newline
    return content[:i], content[i + 2:]


def to_app(r):
    """A row with messages [system, user, assistant...]: old rows are split, rows already in this format are kept."""
    ms = r.get("messages") or []
    if not ms or ms[0].get("role") != "user": return r
    s, p = split_old(ms[0].get("content", ""), r.get("kind") or "")
    if not s: return r
    return dict(r, messages=[{"role": "system", "content": s}, {"role": "user", "content": p}] + list(ms[1:]))


def prompt_messages(r):
    """The messages the model gets for its answer: everything before the first assistant message."""
    out = []
    for m in r["messages"]:
        if m.get("role") == "assistant": break
        out.append(m)
    return out


def answer_text(r):
    return next((m.get("content", "") for m in r["messages"] if m.get("role") == "assistant"), "")


def full_prompt(r):
    """The old one-message text (system + "\\n\\n" + prompt) of a row in either format: the same text for hashes and gates."""
    ms = prompt_messages(r)
    sy = [m.get("content", "") for m in ms if m.get("role") == "system"]
    us = [m.get("content", "") for m in ms if m.get("role") == "user"]
    return (sy[0] + "\n\n" if sy else "") + "\n\n".join(us)
# @@APP_FORMAT end


def block(path):
    """The APP_FORMAT block of a file (for the copy check)."""
    t = open(path, encoding="utf-8").read()
    return t.split("# @@APP_FORMAT begin", 1)[1].split("# @@APP_FORMAT end", 1)[0]
