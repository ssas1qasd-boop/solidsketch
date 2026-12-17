#!/usr/bin/env bash
# Owner 2026-12-17: real Gemma token counts of the built-in skills for the APK (assets/ai/skills-tokens.json).
# Usage: skill_tokens_ci.sh <tokenizer.json>            (the Genie bundle is on disk)
#        skill_tokens_ci.sh --artifact <run id> <name>  (reads ONLY tokenizer.json out of that artifact's zip, no 4.7 GB download)
# A failure leaves no json: the app then shows its estimate (~) for every skill, the build goes on.
set -u
OUT=app/src/debug/assets/ai/skills-tokens.json; W=$(mktemp -d)
# Run 49973205810: pip reported no error, yet python3 -I could not import tokenizers (-I ignores the user site, where pip installs when the system one is read-only).
# A venv's own site-packages is seen by -I.
python3 -m venv "$W/v" && "$W/v/bin/python" -m pip install -q "tokenizers==0.22.1" remotezip 2>&1 | tail -3
PY="$W/v/bin/python"; "$PY" -I -c "import tokenizers, remotezip" || { echo "skill tokens: pip failed, estimate only"; rm -rf "$W"; exit 0; }
if [ "${1:-}" = "--artifact" ]; then
  ID=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$2/artifacts" -q ".artifacts[]|select(.name==\"$3\")|.id" | head -1)
  [ -n "$ID" ] || { echo "skill tokens: no artifact $3 in run $2, estimate only"; exit 0; }
  U=$(gh api -i "repos/$GITHUB_REPOSITORY/actions/artifacts/$ID/zip" 2>/dev/null | sed -n 's/^[Ll]ocation: //p' | tr -d '\r' | head -1)
  [ -n "$U" ] || { echo "skill tokens: no download address for artifact $ID, estimate only"; exit 0; }
  U="$U" W="$W" "$PY" -I -c '
import os, remotezip
with remotezip.RemoteZip(os.environ["U"]) as z:
    t = [i.filename for i in z.infolist() if i.filename.endswith("tokenizer.json")]
    if not t: raise SystemExit("no tokenizer.json in the artifact")
    z.extract(t[0], os.environ["W"]); print("tokenizer.json:", t[0])
' || { echo "skill tokens: could not read tokenizer.json, estimate only"; exit 0; }
  T=$(find "$W" -name tokenizer.json | head -1)
else
  T=$1
fi
"$PY" -I tools/ai_skill_tokens.py "$T" app/src/debug/assets/ai/skills "$OUT" || { rm -f "$OUT"; echo "skill tokens: count failed, estimate only"; }
rm -rf "$W"; ls -l "$OUT" 2>/dev/null || true
