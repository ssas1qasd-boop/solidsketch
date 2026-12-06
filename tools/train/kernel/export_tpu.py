# Owner 2026-12-06 04:38 / 04:43: the export and the NPU compression on a Kaggle TPU v5e-8 session, used ONLY for its host
# RAM and CPU (separate TPU quota; never training or evals). The same tools/train/export.sh (SS_LOCAL=1), npu.py and
# add_vision.py as the GitHub runner, on inputs mounted by Kaggle: the stage kernel's output (kernel_sources), the base
# model (model_sources) and the training datasets (dataset_sources). Nothing is uploaded from here: GitHub pulls
# /kaggle/working (plan=train-tpu-pull-*). Pushed by tools/train/push_export_tpu.sh, which fills the four lines below.
import base64, io, json, os, shutil, subprocess, sys, tarfile

WHICH = "final"          # trained | final | grpo | base
TARGET = ""              # "" = CPU .litertlm, "npu" = the phone's compressed build
STAGE_KERNEL = "solidsketch-lora-z"
BUNDLE = ""              # base64 tar.gz of tools/train/{export.sh,export,npu} at the pushed commit
MIN_RAM_GB = float(os.environ.get("SS_MIN_RAM_GB", 60))          # the GitHub runner had 16 GB + swap; the per-layer embedder killed a 30 GB Kaggle CPU session

IN = os.environ.get("SS_KAGGLE_INPUT", "/kaggle/input")
WORK = os.environ.get("SS_KAGGLE_WORK", "/kaggle/working")
TMP = os.environ.get("SS_KAGGLE_TMP", "/tmp/ss")
DATASETS = ("solidsketch-ai-train", "solidsketch-ai-train-v2", "solidsketch-ai-train-z2c")


def log(*a):
    print(*a, flush=True)


def result(ok, **kw):
    os.makedirs(WORK, exist_ok=True)
    kw.update(ok=ok, which=WHICH, target=TARGET)
    json.dump(kw, open(os.path.join(WORK, "export_tpu.json"), "w"), indent=1)
    log("export_tpu:", json.dumps(kw))
    return 0 if ok else 1


def ram_gb(path="/proc/meminfo"):
    for line in open(path):
        if line.startswith("MemTotal:"):
            return int(line.split()[1]) / 1024 / 1024
    return 0.0


def find_dir(root, marker, want=None):
    """The first directory under root holding `marker` (and, with want, whose path contains it)."""
    for d, _, files in sorted(os.walk(root)):
        if marker in files and (want is None or want in d):
            return d
    return None


def inputs(root):
    """Paths export.sh needs, from wherever Kaggle mounted them (the mount layout has changed before)."""
    out = None
    if WHICH != "base":
        # the whole mount of the stage kernel's output: export.sh finds progress.json, resume/ and eval.json inside it
        p = find_dir(root, "progress.json", STAGE_KERNEL)
        if p:
            parts = p.split(os.sep); k = max(i for i, s in enumerate(parts) if STAGE_KERNEL in s)
            out = os.sep.join(parts[:k + 1])
    base = None
    for d, _, files in sorted(os.walk(root)):
        if "config.json" in files and "gemma" in d.lower() and any(f.endswith(".safetensors") for f in files):
            base = d; break
    data = {}
    for ds in DATASETS:
        d = find_dir(root, "eval.jsonl", "/" + ds + "/") or find_dir(root, "train.jsonl", "/" + ds + "/")
        if d is None:
            for dd, _, files in sorted(os.walk(root)):
                if os.path.basename(dd) == ds and ("train.jsonl" in files or "eval.jsonl" in files):
                    d = dd; break
        if d:
            data[ds] = d
    return out, base, data


def main():
    ram = round(ram_gb(), 1); log("host RAM GB:", ram, "| cpus:", os.cpu_count())
    if ram < MIN_RAM_GB:
        return result(False, why="host RAM %s GB < %s GB" % (ram, MIN_RAM_GB), ram_gb=ram)
    out, base, data = inputs(IN)
    log("inputs:", out, base, data)
    if WHICH != "base" and not out:
        return result(False, why="no stage output (progress.json) under " + IN, ram_gb=ram)
    if not base:
        return result(False, why="no base model under " + IN, ram_gb=ram)
    if not BUNDLE:
        return result(False, why="no tools bundle (push with push_export_tpu.sh)", ram_gb=ram)
    repo = os.path.join(TMP, "repo"); shutil.rmtree(repo, ignore_errors=True); os.makedirs(repo)
    tarfile.open(fileobj=io.BytesIO(base64.b64decode(BUNDLE)), mode="r:gz").extractall(repo)
    dd = os.path.join(TMP, "data"); shutil.rmtree(dd, ignore_errors=True); os.makedirs(dd)
    for ds, d in data.items():
        os.symlink(d, os.path.join(dd, ds))
    env = dict(os.environ, SS_LOCAL="1", SS_IN_BASE=base, SS_IN_DATA=dd, SS_TARGET=TARGET,
               SS_APT=os.environ.get("SS_APT", "apt-get install -y -q"))
    if out:
        env["SS_IN_OUT"] = out
    cmds = os.environ.get("SS_KAGGLE_SETUP")   # tests: skip the installs
    if cmds is None:
        pins = ["torch==2.13.0", "torchvision"]
        sh = ["%s -m pip install -q --no-cache-dir %s --index-url https://download.pytorch.org/whl/cpu" % (sys.executable, " ".join(pins)),
              "%s -m pip install -q --no-cache-dir 'transformers==5.16.1' litert-torch litert-lm tensorflow-cpu safetensors 'jax==0.11.2' 'jaxlib==0.11.2'" % sys.executable,
              "%s -m pip install -q --no-cache-dir --no-deps 'litert-lm-builder==0.18.1'" % sys.executable]
        if TARGET == "npu":
            sh += ["%s -m pip install -q --no-cache-dir ai-edge-quantizer 'ai-edge-litert==2.3.0'" % sys.executable,
                   "%s -m pip install -q --no-cache-dir --no-deps 'ai-edge-litert-sdk-qualcomm==2.4.1'" % sys.executable,   # owner 2026-12-06: QAIRT 2.52 like the app
                   "apt-get update -q > /dev/null 2>&1; bash tools/train/export/plugin_deps.sh && %s tools/train/export/qairt.py" % sys.executable]
        cmds = " && ".join(sh)
    if cmds:
        r = subprocess.run(["bash", "-c", cmds], cwd=repo, env=env)
        if r.returncode:
            return result(False, why="setup failed (pip / plugin_deps)", ram_gb=ram)
    r = subprocess.run(["bash", "tools/train/export.sh", "u", WHICH], cwd=repo, env=env)
    D = os.path.join(repo, "build", "export", "model-" + WHICH)
    dst = os.path.join(WORK, "out"); os.makedirs(dst, exist_ok=True)
    files = []
    for f in sorted(os.listdir(D)) if os.path.isdir(D) else []:
        if f.endswith((".litertlm", ".json", ".log")):
            shutil.copy2(os.path.join(D, f), dst); files.append(f)
    ok = r.returncode == 0 and any(f.endswith(".litertlm") for f in files)
    return result(ok, why="" if ok else "export.sh rc %d" % r.returncode, ram_gb=ram, files=files)


if __name__ == "__main__":
    sys.exit(main())
