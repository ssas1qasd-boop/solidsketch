"""Owner 2026-12-05 21:39 "I want it with pictures": the NPU calibration needs a multi-token embedder, which litert-torch
only exports without the vision encoder, so the NPU build is exported text-only and the picture parts are added after.
They come from Google's own NPU bundle of the same base model (litert-community/gemma-4-E2B-it-litert-lm,
gemma-4-E2B-it_NPU_Uncompiled.litertlm: vision_encoder, vision_adapter, end_of_vision, made for prefill_embedder_<n>
embedders): our LoRA never touches the vision tower or its adapter (train.py's target_modules leave out "vision"), so
Google's are the same weights. The text model's LlmMetadata gets Google's vision fields only if it has none.
Usage: python3 add_vision.py <npu.litertlm> <google_npu_uncompiled.litertlm> <out.litertlm> <work dir>"""
import os, re, shutil, subprocess, sys

PARTS = ("vision_encoder", "vision_adapter", "end_of_vision")
CLI = [sys.executable, "-m", "litert_lm_builder.litertlm_builder_cli"]


def unpack(src, dst):
    shutil.rmtree(dst, ignore_errors=True)
    subprocess.run(CLI + ["unpack", "--input", src, "--output", dst], check=True, capture_output=True)
    return open(f"{dst}/model.toml", encoding="utf-8").read()


def block(text, name):
    """The top-level 'name { ... }' block of a protobuf text file, braces matched."""
    i = text.find(f"\n{name} {{"); i = i + 1 if i >= 0 else (0 if text.startswith(f"{name} {{") else -1)
    if i < 0: return ""
    depth = 0
    for j in range(text.index("{", i), len(text)):
        depth += {"{": 1, "}": -1}.get(text[j], 0)
        if depth == 0: return text[i:j + 1]
    return ""


def sections(toml):
    return re.findall(r"\[\[section\]\]\n(?:[^\[]+)", toml)


def main(npu, google, out, work):
    a = unpack(npu, f"{work}/npu"); g = unpack(google, f"{work}/google")
    have = {m for m in re.findall(r'model_type = "([a-z_]+)"', a)}
    if all(p in have for p in PARTS): print("the NPU bundle already has the vision parts"); shutil.copy(npu, out); return 0
    add = []
    for sec in sections(g):
        m = re.search(r'model_type = "([a-z_]+)"', sec)
        if m and m.group(1) in PARTS:
            path = re.search(r'data_path = "([^"]+)"', sec).group(1)
            new = f"vision_{path}"; shutil.move(f"{work}/google/{path}", f"{work}/npu/{new}")
            add.append(sec.replace(path, new))
    if len(add) != len(PARTS): sys.exit(f"PROBLEM: Google's bundle has {len(add)} of the {len(PARTS)} vision parts")
    # new sections go before the first non-TFLite section (metadata, tokenizer), as in Google's bundle
    first_meta = a.find("[[section]]\nsection_type")
    a2 = (a[:first_meta] + "".join(add) + a[first_meta:]) if first_meta >= 0 else a + "".join(add)
    meta = f"{work}/npu/LlmMetadataProto.pbtext"
    if os.path.exists(meta):   # a text-only export may name no image tokens: take Google's llm_model_type block
        m = open(meta, encoding="utf-8").read()
        if "start_of_image_token" not in m:
            gm = open(f"{work}/google/LlmMetadataProto.pbtext", encoding="utf-8").read()
            gb, ob = block(gm, "llm_model_type"), block(m, "llm_model_type")
            if not gb: sys.exit("PROBLEM: Google's metadata has no llm_model_type block")
            m = m.replace(ob, gb) if ob else gb + m
            open(meta, "w", encoding="utf-8").write(m); print("LlmMetadata: image tokens taken from Google's llm_model_type")
    open(f"{work}/npu/model.toml", "w", encoding="utf-8").write(a2)
    r = subprocess.run(CLI + ["toml", "--path", "model.toml", "output", "--path", os.path.abspath(out)], cwd=f"{work}/npu",
                       capture_output=True, text=True)
    if r.returncode != 0: sys.exit("PROBLEM: repack failed: " + (r.stderr or r.stdout)[-800:])
    peek = subprocess.run(CLI[:2] + ["litert_lm_builder.litertlm_peek_main", "--litertlm_file", out], capture_output=True, text=True).stdout
    print("vision parts in the new bundle:", [p for p in PARTS if f"tf_lite_{p}" in peek or p in peek])
    print("bundle:", out, f"{os.path.getsize(out) / 2 ** 30:.2f} GB")
    return 0


if __name__ == "__main__":
    x = sys.argv[1:]
    if len(x) != 4: print(__doc__); sys.exit(2)
    sys.exit(main(*x))
