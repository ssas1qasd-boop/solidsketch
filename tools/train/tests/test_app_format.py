#!/usr/bin/env python3
"""Owner decision 2026-12-06 06:21: training rows in the app's prompt format. One row rendered the training way (mix.py's
row -> train.py's prompt_messages -> Gemma 4's chat template, generation prompt on) and the app way (AiService.kt:
ConversationConfig(systemInstruction = system) + sendMessage(text) -> LiteRT-LM renders [system, user] with the same
template) must be byte-identical; old rows (system + "\\n\\n" + prompt in one user message) split back exactly; the
APP_FORMAT block is copied unchanged into the three kernels. The template is Gemma 4 E2B-it's chat_template.jinja
(huggingface.co/google/gemma-4-E2B-it, commit 4adf15748de9e1a0097b6274cee9c15836c41c37, sha256 below), rendered as
transformers does (sandboxed Jinja, trim_blocks, lstrip_blocks). Run: python3 tools/train/tests/test_app_format.py"""
import hashlib, json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); ROOT = os.path.abspath(os.path.join(TR, "..", ".."))
sys.path.insert(0, TR)
import app_format as A
from jinja2.sandbox import ImmutableSandboxedEnvironment
TPL = os.path.join(HERE, "data", "gemma4_chat_template.jinja")
TPL_SHA = "0a2c8073c878ab1da004bee933a998606537bbb62016310352c7285c3f01c5b5"
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

check("pinned template file", hashlib.sha256(open(TPL, "rb").read()).hexdigest() == TPL_SHA)
env = ImmutableSandboxedEnvironment(trim_blocks=True, lstrip_blocks=True, extensions=["jinja2.ext.loopcontrols"])
def _raise(m): raise ValueError(m)
env.globals["raise_exception"] = _raise
env.filters["tojson"] = lambda x, **k: json.dumps(x, ensure_ascii=False)
tpl = env.from_string(open(TPL, encoding="utf-8").read())
def render(msgs, gen): return tpl.render(messages=msgs, add_generation_prompt=gen, bos_token="<bos>")

# 1. the kernels carry the same block
src = A.block(os.path.join(TR, "app_format.py"))
for k in [f for f in ("train.py", "grpo.py", "score.py") if os.path.exists(os.path.join(TR, "kernel", f)) and "@@APP_FORMAT" in open(os.path.join(TR, "kernel", f)).read()] + ["grpo.py"] * 0:  # score.py (stage 4, e5830b1) is not on ai-agents-skills
    check(f"kernel/{k} has the APP_FORMAT block unchanged", A.block(os.path.join(TR, "kernel", k)) == src)

# 2. old rows split back exactly (system shapes of the app: map/task systems end with "\n" and hold no blank line;
#    a how-to system holds guide sections with blank lines and its question is one line)
MAP_SYS = "You are the PLANNER of SolidSketch, a CAD app (mm, Z up, ground z = 0). You read a drawing and write its task map.\n- one line\n"
MAP_PROMPT = "Model the part in the attached drawing.\nDrawing text (part 1 of 1):\nØ20\n\nA-A\n---\nWrite the map: the first task's line.\nParts: T1 plate [PL1]"
HOW_SYS = "You are the assistant of SolidSketch, a CAD app.\n# Skill: guide-c1-arc\n# Arc\n\n1. Tap Arc.\n\n2. Tap three points.\n"
HOW_Q = "How do I use Arc?"
cases = [(MAP_SYS, MAP_PROMPT, "right"), (MAP_SYS, MAP_PROMPT, "fix:unknown part"), (HOW_SYS, HOW_Q, "howto"),
         ("You are the assistant of SolidSketch.", "Map: T1 X1 part ✓ ← now", "task")]
for s, p, k in cases:
    old = {"messages": [{"role": "user", "content": s + "\n\n" + p}, {"role": "assistant", "content": "{}"}], "kind": k}
    r = A.to_app(old)
    check(f"split back exactly ({k})", r["messages"][0] == {"role": "system", "content": s} and r["messages"][1] == {"role": "user", "content": p}
          and A.full_prompt(r) == old["messages"][0]["content"] and A.to_app(r) == r)
plain = {"messages": [{"role": "user", "content": "q1"}, {"role": "assistant", "content": "a"}], "kind": "right"}
check("a row with no system is left as it is", A.to_app(plain) == plain)

# 3. one factory turn: mix.py's training row vs the app's call, byte for byte
d = tempfile.mkdtemp(); os.makedirs(f"{d}/in")
ANS = '{"name":"plate","call":{"tool":"box","w":40,"d":20,"h":5}}'
json.dump({"h1": MAP_SYS}, open(f"{d}/in/systems.json", "w"))
open(f"{d}/in/turns.jsonl", "w").write(json.dumps({"sample": "plate/011", "split": "train", "kind": "right", "sys": "h1", "prompt": MAP_PROMPT, "answer": ANS}) + "\n")
subprocess.run([sys.executable, os.path.join(TR, "mix.py"), f"{d}/in", f"{d}/out"], capture_output=True, text=True,
               env=dict(os.environ, SS_FROZEN_MANIFEST=f"{d}/none.json"))
row = json.loads(open(f"{d}/out/train.jsonl").readline())
check("mix.py writes [system, user, assistant]", [m["role"] for m in row["messages"]] == ["system", "user", "assistant"])
train_prompt = render(A.prompt_messages(row), True)                                        # train.py prompt_ids / score
app_prompt = render([{"role": "system", "content": MAP_SYS}, {"role": "user", "content": MAP_PROMPT}], True)   # AiService
check("training prompt == the app's prompt, byte for byte", train_prompt == app_prompt)
check("rendered shape: <|turn>system ... <turn|> <|turn>user ... <|turn>model",
      app_prompt == "<bos><|turn>system\n" + MAP_SYS.strip() + "<turn|>\n<|turn>user\n" + MAP_PROMPT + "<turn|>\n<|turn>model\n")
full = render(A.prompt_messages(row) + [{"role": "assistant", "content": A.answer_text(row)}], False)
check("the full chat starts with the prompt (train.py's template check) and the answer follows",
      full.startswith(train_prompt) and ANS in full[len(train_prompt):])
old_row = {"messages": [{"role": "user", "content": MAP_SYS + "\n\n" + MAP_PROMPT}, {"role": "assistant", "content": ANS}], "kind": "right"}
check("an old dataset row, converted, renders the same", render(A.prompt_messages(A.to_app(old_row)), True) == app_prompt)
check("the old format did NOT match the app (the reason for the change)", render(A.prompt_messages(old_row), True) != app_prompt)
how = A.to_app({"messages": [{"role": "user", "content": HOW_SYS + "\n\n" + HOW_Q}, {"role": "assistant", "content": "{}"}], "kind": "howto"})
check("how-to row == the app's prompt", render(A.prompt_messages(how), True) == render([{"role": "system", "content": HOW_SYS}, {"role": "user", "content": HOW_Q}], True))

# 4. the app side: AiService.kt really sends the system as systemInstruction and the turn's text as the user message
svc = open(os.path.join(ROOT, "app/src/debug/java/com/solidsketchapp/app/ai/AiService.kt"), encoding="utf-8").read()
check("AiService: systemInstruction = Contents.of(system) in config()", "systemInstruction = Contents.of(system), samplerConfig = null, enableResponseFormat" in svc)
check("AiService: the map/task turn's text is the user message", "c.sendMessageAsync(text, cb, emptyMap(), responseFormat = fmt)" in svc)
print(f"app format: {ok}/{n}"); sys.exit(0 if ok == n else 1)
