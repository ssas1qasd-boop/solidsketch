"""Stage 5: multi-turn training rows (a team conversation: system, user, assistant, user "Result: ...", assistant, ...).
The loss is on the assistant turns whose weight is 1 (a wrong turn the app corrects keeps weight 0: it is context, never
learned). Rows without "weights" learn their first answer, as stages 1-4 did. The spans come from the model's own chat
template, one assistant turn at a time; a template whose chats do not grow by prefix is refused (SystemExit).
Copied as it is into the stage 5 worker kernel (kernel_worker.py; tests/test_stage5_gemma3.py checks the copy)."""
# @@MULTITURN begin


def _ids(x):
    if isinstance(x, dict) or (hasattr(x, "keys") and "input_ids" in x): x = x["input_ids"]
    if hasattr(x, "ids"): x = x.ids
    if hasattr(x, "tolist"): x = x.tolist()
    x = list(x)
    if x and not isinstance(x[0], int): x = _ids(x[0])
    return [int(i) for i in x]


def spans(tok, msgs, weights):
    """The full chat's ids and the [start, end) spans of the learned assistant turns."""
    if weights is None:
        k = next(i for i, m in enumerate(msgs) if m["role"] == "assistant")
        weights = [1 if i == k else 0 for i in range(len(msgs))]; msgs = msgs[:k + 1]
    full = _ids(tok.apply_chat_template(msgs, tokenize=True))
    out = []
    for k, m in enumerate(msgs):
        if m["role"] != "assistant" or not weights[k]: continue
        pre = _ids(tok.apply_chat_template(msgs[:k], add_generation_prompt=True, tokenize=True))
        upto = _ids(tok.apply_chat_template(msgs[:k + 1], tokenize=True))
        if upto[:len(pre)] != pre or full[:len(upto)] != upto:
            raise SystemExit("chat template: the chat does not grow by prefix at assistant turn %d" % k)
        out.append((len(pre), len(upto)))
    return full, out


def encode(tok, msgs, weights, maxlen):
    """(ids, labels) with labels 1 on the learned tokens; cut at maxlen, a span that does not fit whole is not learned."""
    full, sp = spans(tok, msgs, weights)
    ids = full[:maxlen]; lab = [0] * len(ids)
    for a, b in sp:
        if b <= len(ids):
            for i in range(a, b): lab[i] = 1
    return ids, lab
# @@MULTITURN end
