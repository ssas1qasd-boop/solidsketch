#!/usr/bin/env bash
# plan=qairt-qdc-aihub-roles-bNN (owner 2026-12-15 15:57 "أسئلة ال Laura هيبقوا ١٠٠٠ سؤال برده علي كوالكم"):
# batch NN (100 questions, 25 per role) of the stage 5 role-LoRA test on a real Snapdragon 8 Elite (QDC, HTP v79).
# Each role runs on its own bundle: stage 4 base + stage 4 adapter + that role's LoRA, merged (artifact qairt-aihub-x-<role>-ctx).
# Questions: role_q/bNN.jsonl {id, role, prompt}; prompt is the app's own gemma4 text (AiLlama), so genie-t2t-run gets exactly
# what the phone would send. Bundles stay on the device (pushed once per QDC session), the next batch reuses them.
# The SSH key comes from secret QDC_SSH_KEY (env); it is written to a 600 file and never printed.
set -uo pipefail
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); H=$(cd "$(dirname "$0")" && pwd)
N=${QDC_ROLE_BATCH:?}; Q=/mnt/rq/b$N.jsonl; T=${QDC_TARGET:-$(cat "$H/role_q/qdc_target.txt" 2>/dev/null)}
DR=/data/local/tmp/ssr; sec() { echo; echo "=================== QDC roles b$N: $* ==================="; }
[ -n "${QDC_SSH_KEY:-}" ] || { echo "PROBLEM: secret QDC_SSH_KEY is empty in this job"; exit 1; }
[ -n "$T" ] || { echo "PROBLEM: no QDC session (role_q/qdc_target.txt)"; exit 1; }
# the 1000 questions come from the latest role-rows artifact (plan role-rows on branch s5-role-test), the same every batch
RR=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=role-rows&per_page=1" -q '.artifacts[0].workflow_run.id')
gh run download "$RR" -R "$GITHUB_REPOSITORY" -n role-rows -D /mnt/rr > /dev/null 2>&1
python3 "$H/role_test_questions.py" /mnt/rr/role-rows/rows.jsonl /mnt/rq || echo "NOTE: fewer than 1000 questions"
[ -s "$Q" ] || { echo "PROBLEM: $Q missing (role-rows run $RR)"; exit 1; }; echo "role-rows run $RR, questions: $(wc -l < "$Q"), target $T"

sec "1 ssh tunnel"
curl -sSLo /mnt/pt.zip https://dl.google.com/android/repository/platform-tools-latest-linux.zip && unzip -qo /mnt/pt.zip -d /mnt
ADB=/mnt/platform-tools/adb; "$ADB" kill-server 2>/dev/null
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
# a client whose version differs would kill the device's adb server
[ -n "$SV" ] && [ "$SV" = "$CV" ] || { echo "PROBLEM: adb server not answering or version mismatch"; kill $SP; rm -f "$K"; exit 1; }
A() { timeout ${QDC_T:-2400} "$ADB" "$@"; }
A shell 'getprop ro.product.model; getprop ro.soc.model; df -h /data | tail -1'

sec "2 libs and the 4 role bundles (pushed only if the device lacks that ctx run)"
A shell "mkdir -p $DR/lib"
if [ "$(A shell "ls $DR/lib/genie-t2t-run 2>/dev/null" | tr -d '\r')" != "$DR/lib/genie-t2t-run" ]; then
  for f in "$S/bin/aarch64-android/genie-t2t-run" "$S"/lib/aarch64-android/libGenie*.so "$S"/lib/aarch64-android/libQnnHtp.so \
           "$S"/lib/aarch64-android/libQnnHtpV79*.so "$S"/lib/aarch64-android/libQnnSystem.so "$S"/lib/aarch64-android/libQnnHtpNetRunExtensions.so \
           "$S"/lib/hexagon-v79/unsigned/libQnnHtpV79*.so; do [ -f "$f" ] && A push "$f" "$DR/lib/" | tail -1; done
  A shell "chmod 755 $DR/lib/genie-t2t-run"
fi
for r in $(python3 -c "import json,sys;print(' '.join(sorted({json.loads(l)['role'] for l in open(sys.argv[1]) if l.strip()})))" "$Q"); do
  R=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-aihub-x-$r-ctx&per_page=1" -q '.artifacts[0].workflow_run.id')
  [ -n "$R" ] || { echo "PROBLEM: no qairt-aihub-x-$r-ctx artifact"; continue; }
  if [ "$(A shell "cat $DR/$r/ctx_run 2>/dev/null" | tr -d '\r')" = "$R" ]; then echo "$r: bundle of ctx run $R already on the device"; continue; fi
  B=/mnt/b_$r; rm -rf "$B"; gh run download "$R" -R "$GITHUB_REPOSITORY" -n "qairt-aihub-x-$r-ctx" -D "$B" 2>&1 | tail -2
  C=$(find "$B" -name genie_config.json | head -1); G=$(dirname "$C")
  python3 - "$C" "$G/genie_config_qdc.json" <<'PY'
import json, sys
c = json.load(open(sys.argv[1])); c["dialog"]["max-num-tokens"] = 200   # the app's maxTokens (AiLlama)
json.dump(c, open(sys.argv[2], "w"), indent=1)
PY
  A shell "rm -rf $DR/$r; mkdir -p $DR/$r"; t0=$(date +%s)
  for f in "$G"/*; do A push "$f" "$DR/$r/" | tail -1 || echo "PROBLEM: push failed for $r/$(basename "$f")"; done
  printf '%s' "$R" > /tmp/ctx_run; A push /tmp/ctx_run "$DR/$r/ctx_run" > /dev/null
  echo "$r: pushed ctx run $R ($(du -sh "$G" | cut -f1)) in $(( $(date +%s) - t0 )) s"; rm -rf "$B"
done

sec "3 questions"
mkdir -p "$O/p"; : > "$O/role_b$N.jsonl"
python3 - "$Q" "$O/p" <<'PY'
import json, sys
for l in open(sys.argv[1], encoding="utf-8"):
    if l.strip():
        q = json.loads(l); open(f"{sys.argv[2]}/{q['id']}.txt", "w", encoding="utf-8").write(q["prompt"])
PY
while IFS=$'\t' read -r id r; do
  A push "$O/p/$id.txt" "$DR/$r/q.txt" > /dev/null; t0=$(date +%s.%N)
  A shell "cd $DR/$r && export LD_LIBRARY_PATH=$DR/lib ADSP_LIBRARY_PATH=$DR/lib && $DR/lib/genie-t2t-run -c genie_config_qdc.json --prompt_file q.txt 2>&1" < /dev/null > "$O/t.txt"
  python3 - "$id" "$r" "$t0" "$O/t.txt" /mnt/rq/expect.json >> "$O/role_b$N.jsonl" <<'PY'
import json, re, sys, time
i, r, t0, f = sys.argv[1:5]; t = open(f, encoding="utf-8", errors="replace").read(); e = json.load(open(sys.argv[5], encoding="utf-8"))[i]
m = re.search(r"\[BEGIN\]:\s?(.*?)\[END\]", t, re.S)
err = "" if m else "\n".join(l for l in t.splitlines() if "QnnDsp <V>" not in l and "FWL_MTSB" not in l)[-600:]
print(json.dumps({"id": i, "role": r, "reply": m.group(1).strip() if m else "", "seconds": round(time.time() - float(t0), 1),
                  "error": err, "lang": e["lang"], "source": e["source"], "ask": e["ask"][-400:], "gold": e["gold"]}, ensure_ascii=False))
PY
  echo "ROLEQ $(tail -1 "$O/role_b$N.jsonl")"
done < <(python3 -c "import json,sys
for l in open(sys.argv[1],encoding='utf-8'):
  if l.strip(): q=json.loads(l); print(q['id']+'\t'+q['role'])" "$Q")
echo "answered: $(grep -c '"reply": "[^"]' "$O/role_b$N.jsonl") of $(wc -l < "$O/role_b$N.jsonl")"
kill $SP 2>/dev/null; rm -f "$K"; rm -rf "$O/p" "$O/t.txt"
sec "END"
