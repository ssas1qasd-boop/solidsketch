#!/usr/bin/env bash
# plan=qairt-qdc-aihub-lora4-bNN (owner 2026-12-16 07:04 "اختياري رقم ١" + 07:24 "استنى الاختيار ١"): batch NN of the
# 1000 LoRA questions (lora-1000-questions.csv, 25 per role per batch) on a real Snapdragon 8 Elite (QDC, HTP v79), on the
# ONE bundle the APK ships: stage 4 base + 4 switchable role LoRAs (artifact qairt-lora4-ctx), the role picked per question
# with genie-t2t-run -l <role>,lora_alpha,1.0 (the app's GenieDialog_applyLora). Replies are graded off the device
# against the same expected answers as the Kaggle run (945/1000 unquantized).
# BOS: the Kaggle run needs <bos> before every prompt. Once per QDC session the script measures, with --profile, whether
# Genie's tokenizer adds it (prompt token count vs the HF tokenizer's count without special tokens) and prefixes the text
# "<bos>" only if Genie does not. The SSH key comes from env QDC_SSH_KEY, written to a 600 file and never printed.
set -uo pipefail
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); H=$(cd "$(dirname "$0")" && pwd)
N=${QDC_L4_BATCH:?}; T=${QDC_TARGET:-$(cat "$H/lora4_q/qdc_target.txt" 2>/dev/null)}; DR=/data/local/tmp/ssl4
W=/mnt/l4; sudo mkdir -p "$W" && sudo chown "$(id -u):$(id -g)" "$W" || { W=$RUNNER_TEMP/l4; mkdir -p "$W"; }
sec() { echo; echo "=================== QDC lora4 b$N: $* ==================="; }
[ -n "${QDC_SSH_KEY:-}" ] || { echo "PROBLEM: secret QDC_SSH_KEY is empty in this job"; exit 1; }
[ -n "$T" ] || { echo "PROBLEM: no QDC session (lora4_q/qdc_target.txt)"; exit 1; }
mkdir -p "$O/p"; python3 - "$H/lora4_q/q1000.jsonl.gz" "$N" "$O/p" > "$O/list.tsv" <<'PY'
import gzip, json, sys
for l in gzip.open(sys.argv[1], "rt", encoding="utf-8"):
    q = json.loads(l)
    if q["batch"] == sys.argv[2]:
        open(f"{sys.argv[3]}/{q['id']}.txt", "w", encoding="utf-8").write(q["prompt"]); print(q["id"] + "\t" + q["role"])
PY
echo "questions in batch $N: $(wc -l < "$O/list.tsv"), target $T"; [ -s "$O/list.tsv" ] || { echo "PROBLEM: no questions"; exit 1; }
python3 -m pip install -q tokenizers > /dev/null 2>&1 || echo "NOTE: tokenizers install failed"

sec "1 ssh tunnel"
curl -sSLo "$W/pt.zip" https://dl.google.com/android/repository/platform-tools-latest-linux.zip && unzip -qo "$W/pt.zip" -d "$W"
ADB=$W/platform-tools/adb; "$ADB" kill-server 2>/dev/null
K=/tmp/qdc_key; umask 077; printf '%s\n' "$QDC_SSH_KEY" > "$K"; umask 022
ssh -i "$K" -o StrictHostKeyChecking=accept-new -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 \
  -L "5037:$T" -N sshtunnel@ssh.qdc.qualcomm.com > "$O/ssh.txt" 2>&1 & SP=$!
for i in $(seq 1 30); do (exec 3<>/dev/tcp/127.0.0.1/5037) 2>/dev/null && break; sleep 1; done
kill -0 $SP 2>/dev/null || { echo "PROBLEM: tunnel did not start"; sed 's/[A-Za-z0-9+\/=]\{40,\}/<redacted>/g' "$O/ssh.txt" | tail -5; rm -f "$K"; exit 1; }
for try in 1 2 3 4 5 6; do
SV=$(python3 - <<'PY' 2>/dev/null
import socket
s = socket.create_connection(("127.0.0.1", 5037), 20); s.sendall(b"000chost:version")
r = s.recv(64); print(int(r[8:12], 16) if r[:4] == b"OKAY" else -1)
PY
)
[ -n "$SV" ] && break; echo "adb server not answering yet (try $try)"; sleep 45; done
CV=$("$ADB" version | sed -n 's/.*version 1\.0\.\([0-9]*\).*/\1/p' | head -1); echo "adb server $SV, client $CV"
[ -n "$SV" ] && [ "$SV" = "$CV" ] || { echo "PROBLEM: adb server not answering or version mismatch"; kill $SP; rm -f "$K"; exit 1; }
A() { timeout ${QDC_T:-2400} "$ADB" "$@"; }
A shell 'getprop ro.product.model; getprop ro.soc.model; df -h /data | tail -1'

sec "2 libs and the lora4 bundle (pushed only if the device lacks that ctx run)"
A shell "mkdir -p $DR/lib $DR/m"
if [ "$(A shell "ls $DR/lib/genie-t2t-run 2>/dev/null" | tr -d '\r')" != "$DR/lib/genie-t2t-run" ]; then
  for f in "$S/bin/aarch64-android/genie-t2t-run" "$S"/lib/aarch64-android/libGenie*.so "$S"/lib/aarch64-android/libQnnHtp.so \
           "$S"/lib/aarch64-android/libQnnHtpV79*.so "$S"/lib/aarch64-android/libQnnSystem.so "$S"/lib/aarch64-android/libQnnHtpNetRunExtensions.so \
           "$S"/lib/hexagon-v79/unsigned/libQnnHtpV79*.so; do [ -f "$f" ] && A push "$f" "$DR/lib/" | tail -1; done
  A shell "chmod 755 $DR/lib/genie-t2t-run"
fi
R=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-lora4-ctx&per_page=1" -q '.artifacts[0].workflow_run.id')
[ -n "$R" ] || { echo "PROBLEM: no qairt-lora4-ctx artifact"; kill $SP; rm -f "$K"; exit 1; }
# the 4.7GB download only when the device lacks this ctx run (later batches reuse the bundle and its genie_config_qdc.json)
if [ "$(A shell "cat $DR/m/ctx_run 2>/dev/null" | tr -d '\r')" = "$R" ] && A shell "ls $DR/m/genie_config_qdc.json" > /dev/null 2>&1; then
  echo "bundle of ctx run $R already on the device, no download"
  G=$W/b; rm -rf "$G"; mkdir -p "$G"; A pull "$DR/m/tokenizer.json" "$G/" > /dev/null; TJ=$G/tokenizer.json
else
  B=$W/b; rm -rf "$B"; gh run download "$R" -R "$GITHUB_REPOSITORY" -n qairt-lora4-ctx -D "$B" 2>&1 | tail -2
  C=$(find "$B" -name genie_config.json | head -1); G=$(dirname "$C"); TJ=$(find "$B" -name tokenizer.json | head -1)
  python3 - "$C" "$G/genie_config_qdc.json" <<'PY'
import json, sys
c = json.load(open(sys.argv[1])); c["dialog"]["max-num-tokens"] = 200   # the app's maxTokens
lo = c["dialog"]["engine"]["model"]["binary"].get("lora"); print("lora block:", json.dumps(lo))
json.dump(c, open(sys.argv[2], "w"), indent=1)
PY
  A shell "rm -rf $DR/m; mkdir -p $DR/m"; t0=$(date +%s)
  for f in "$G"/*; do A push "$f" "$DR/m/" | tail -1 || echo "PROBLEM: push failed for $(basename "$f")"; done
  printf '%s' "$R" > /tmp/ctx_run; A push /tmp/ctx_run "$DR/m/ctx_run" > /dev/null
  echo "pushed ctx run $R ($(du -sh "$G" | cut -f1)) in $(( $(date +%s) - t0 )) s"
  A push "$G/genie_config_qdc.json" "$DR/m/" > /dev/null
fi
GR() { A shell "cd $DR/m && export LD_LIBRARY_PATH=$DR/lib ADSP_LIBRARY_PATH=$DR/lib && $DR/lib/genie-t2t-run -c genie_config_qdc.json $* 2>&1" < /dev/null; }

echo "device free space:"; A shell "df -h /data" | tail -1
sec "3 BOS check (once per session)"
BOS=$(A shell "cat $DR/m/bos_mode 2>/dev/null" | tr -d '\r')
if [ -z "$BOS" ]; then
  id1=$(head -1 "$O/list.tsv" | cut -f1); r1=$(head -1 "$O/list.tsv" | cut -f2)
  cp "$O/p/$id1.txt" /tmp/qa.txt; { printf '<bos>'; cat "$O/p/$id1.txt"; } > /tmp/qb.txt
  for v in a b; do A push /tmp/q$v.txt "$DR/m/q$v.txt" > /dev/null
    GR "--prompt_file q$v.txt -l $r1,lora_alpha,1.0 --profile prof_$v.json" > "$O/bos_$v.txt"; A pull "$DR/m/prof_$v.json" "$O/prof_$v.json" > /dev/null 2>&1; done
  BOS=$(python3 - "$TJ" /tmp/qa.txt "$O/prof_a.json" "$O/prof_b.json" <<'PY'
import json, sys
from tokenizers import Tokenizer
n = len(Tokenizer.from_file(sys.argv[1]).encode(open(sys.argv[2], encoding="utf-8").read(), add_special_tokens=False).ids)
def cnt(f):
    try: d = json.load(open(f))
    except Exception as e: return None
    out = []
    def walk(x):
        if isinstance(x, dict):
            for k, v in x.items():
                if "prompt" in k.lower() and "token" in k.lower() and isinstance(v, (int, float)): out.append(int(v))
                elif isinstance(v, dict) and "prompt" in k.lower() and "token" in k.lower() and isinstance(v.get("value"), (int, float)): out.append(int(v["value"]))
                else: walk(v)
        elif isinstance(x, list): [walk(i) for i in x]
    walk(d); return out[0] if out else None
a, b = cnt(sys.argv[3]), cnt(sys.argv[4])
print(f"HF tokens without specials {n}, Genie plain {a}, Genie with <bos> text {b}", file=sys.stderr)
print("prefix" if (a == n and b == n + 1) else "none" if a == n + 1 else "unknown")
PY
)
  echo "bos mode: $BOS"; for v in a b; do echo "--- reply $v:"; sed -n '/\[BEGIN\]/,/\[END\]/p' "$O/bos_$v.txt" | head -5; done
  [ "$BOS" = unknown ] && { echo "PROBLEM: could not tell whether Genie adds BOS"; head -c 1500 "$O/prof_a.json"; kill $SP; rm -f "$K"; exit 1; }
  printf '%s' "$BOS" > /tmp/bm; A push /tmp/bm "$DR/m/bos_mode" > /dev/null
fi
echo "bos mode for this session: $BOS"

sec "4 questions"
: > "$O/lora4_b$N.jsonl"
while IFS=$'\t' read -r id r; do
  if [ "$BOS" = prefix ]; then { printf '<bos>'; cat "$O/p/$id.txt"; } > /tmp/q.txt; else cp "$O/p/$id.txt" /tmp/q.txt; fi
  A push /tmp/q.txt "$DR/m/q.txt" > /dev/null; t0=$(date +%s.%N)
  GR "--prompt_file q.txt -l $r,lora_alpha,1.0" > "$O/t.txt"
  python3 - "$id" "$r" "$t0" "$O/t.txt" >> "$O/lora4_b$N.jsonl" <<'PY'
import json, re, sys, time
i, r, t0, f = sys.argv[1:5]; t = open(f, encoding="utf-8", errors="replace").read()
m = re.search(r"\[BEGIN\]:\s?(.*?)\[END\]", t, re.S)
err = "" if m else "\n".join(l for l in t.splitlines() if "QnnDsp <V>" not in l and "FWL_MTSB" not in l)[-600:]
print(json.dumps({"id": i, "role": r, "reply": m.group(1).strip() if m else "", "seconds": round(time.time() - float(t0), 1), "error": err}, ensure_ascii=False))
PY
  echo "L4Q $(tail -1 "$O/lora4_b$N.jsonl")"
done < "$O/list.tsv"
echo "answered: $(grep -c '"reply": "[^"]' "$O/lora4_b$N.jsonl") of $(wc -l < "$O/lora4_b$N.jsonl")"
kill $SP 2>/dev/null; rm -f "$K"; rm -rf "$O/p" "$O/t.txt" "$B"
sec "END"
