"""Review 2026-12-06 eval item f (stage 4 prep): answers the frozen dev set (and the test set when SCORE_TEST, final report
only) with every stage's model, so tools/train/evalsets/tables.py compares base, stage 1, 2, 3, 4 on the same turns.
A private Kaggle kernel (both T4s, torchrun; each rank answers its share of the rows). A stage = the base model with its
adapters merged in order (stage 3 = stage 2's then stage 3's). Greedy, EVAL_MAX_NEW tokens, the prompt as train.py builds
it. Out: /kaggle/working/answers/<stage>.json {"dev": [...], "test": [...], "sha256": {...}}. Pushed by score_sets.sh."""
import glob, hashlib, json, os, subprocess, sys, time
LAUNCHER = "LOCAL_RANK" not in os.environ
PINS = ["transformers==5.26.0", "peft==0.22.0", "accelerate==1.16.0"]
if LAUNCHER: subprocess.run([sys.executable, "-m", "pip", "install", "-q", *PINS], check=False)
import torch
EVALSETS_DS = "solidsketch-evalsets"
# score_sets.sh fills this: {stage: [adapter dataset, ...]} in order; [] = the base model
STAGES = {"base": []}
SCORE_TEST = False
EVAL_MAX_NEW = 256
OUT = "/kaggle/working"; T0 = time.time()


# owner 2026-12-06 06:21: the app's prompt format; tools/train/app_format.py is the source of this block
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


def _target(r):
    """Index of the assistant message a row trains: the first, or the last when the row says "target": "last" (skill_calls:
    the answer after a load_skill call and its Result; the earlier messages are the prompt)."""
    ix = [i for i, m in enumerate(r["messages"]) if m.get("role") == "assistant"]
    if not ix: return len(r["messages"])
    return ix[-1] if r.get("target") == "last" else ix[0]


def prompt_messages(r):
    """The messages the model gets for its answer: everything before the trained assistant message."""
    return r["messages"][:_target(r)]


def answer_text(r):
    i = _target(r)
    return r["messages"][i].get("content", "") if i < len(r["messages"]) else ""


def full_prompt(r):
    """The old one-message text (system + "\\n\\n" + prompt) of a row in either format: the same text for hashes and gates."""
    ms = prompt_messages(r)
    sy = [m.get("content", "") for m in ms if m.get("role") == "system"]
    us = [m.get("content", "") for m in ms if m.get("role") == "user"]
    return (sy[0] + "\n\n" if sy else "") + "\n\n".join(us)
# @@APP_FORMAT end


def shards(xs, k): return [xs[i::k] for i in range(k)]


def file_sha(p): return hashlib.sha256(open(p, "rb").read()).hexdigest()


def unshard(parts, results, n):
    """Answers of every rank back in row order."""
    out = [None] * n
    for idx, got in zip(parts, results):
        for i, g in zip(idx, got): out[i] = g
    return out


if __name__ == "__main__":
    RANK = int(os.environ.get("RANK", 0)); WORLD = int(os.environ.get("WORLD_SIZE", 1)); LOCAL = int(os.environ.get("LOCAL_RANK", 0))
    def say(*a):
        if RANK == 0: print(f"[{(time.time() - T0) / 60:6.1f} min]", *a, flush=True)
    NGPU = torch.cuda.device_count()
    if LAUNCHER and NGPU > 1:
        script = os.path.abspath(globals().get("__file__") or "/kaggle/src/script.py")
        r = subprocess.run([sys.executable, "-m", "torch.distributed.run", "--standalone", f"--nproc_per_node={NGPU}", script]); sys.exit(r.returncode)
    import torch.distributed as dist
    from peft import PeftModel
    from transformers import AutoModelForCausalLM, AutoModelForImageTextToText, AutoTokenizer
    torch.cuda.set_device(LOCAL)
    if WORLD > 1:
        import datetime; dist.init_process_group("nccl", timeout=datetime.timedelta(hours=2))
    mdir = os.path.dirname(sorted(glob.glob("/kaggle/input/**/gemma-4-e2b-it/**/config.json", recursive=True))[0])
    tok = AutoTokenizer.from_pretrained(mdir); dt = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
    def ds_dir(slug, name):
        hits = [f for f in glob.glob(f"/kaggle/input/**/{name}", recursive=True) if f"/{slug}/" in f]
        if not hits: raise SystemExit(f"STOP: {slug} has no {name}")
        return os.path.dirname(sorted(hits)[0])
    sets = {n: os.path.join(ds_dir(EVALSETS_DS, "manifest.json"), f"{n}.jsonl") for n in (["dev", "test"] if SCORE_TEST else ["dev"])}
    rows = {n: [to_app(json.loads(l)) for l in open(p, encoding="utf-8") if l.strip()] for n, p in sets.items()}
    os.makedirs(f"{OUT}/answers", exist_ok=True)
    for stage, adapters in STAGES.items():
        model = None
        for cls in (AutoModelForCausalLM, AutoModelForImageTextToText):
            try: model = cls.from_pretrained(mdir, torch_dtype=dt, device_map={"": f"cuda:{LOCAL}"}); break
            except Exception as e: say(cls.__name__, "failed:", repr(e)[:200]); torch.cuda.empty_cache()
        for a in adapters:   # merged in order, as export.py does
            model = PeftModel.from_pretrained(model, ds_dir(a, "adapter_model.safetensors")).merge_and_unload()
        model.eval(); res = {"stage": stage, "adapters": adapters, "sha256": {}}
        for n, rs in rows.items():
            parts = shards(list(range(len(rs))), WORLD); got = []
            with torch.no_grad():
                for i in parts[RANK]:
                    ids = tok.apply_chat_template(prompt_messages(rs[i]), add_generation_prompt=True, tokenize=True, return_dict=False)
                    if ids and isinstance(ids[0], list): ids = ids[0]
                    x = torch.tensor([list(ids)], device="cuda")
                    y = model.generate(input_ids=x, max_new_tokens=EVAL_MAX_NEW, do_sample=False, use_cache=True)
                    got.append(tok.decode(y[0, x.shape[1]:], skip_special_tokens=True).strip())
            res_all = [got]
            if WORLD > 1: res_all = [None] * WORLD; dist.all_gather_object(res_all, got)
            res[n] = unshard(parts, res_all, len(rs)); res["sha256"][n] = file_sha(sets[n])
            say(f"{stage} {n}: {len(rs)} answered")
        if RANK == 0: json.dump(res, open(f"{OUT}/answers/{stage}.json", "w"), indent=1)
        del model; torch.cuda.empty_cache()
    if WORLD > 1: dist.barrier(); dist.destroy_process_group()
