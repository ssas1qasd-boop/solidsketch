#!/usr/bin/env bash
# Review 2026-12-06 (stage 4): push.sh with EVALSETS_DS attaches the frozen sets dataset and sets train.py's EVALSETS_DS;
# without it nothing changes. Fake Kaggle CLI. Run: bash tools/train/tests/test_push_evalsets.sh
set -uo pipefail
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}" build/kaggle/kernel-k' EXIT
mkdir -p "$T/bin"; printf '#!/usr/bin/env bash\nexit 0\n' > "$T/bin/kaggle"; chmod +x "$T/bin/kaggle"; export PATH="$T/bin:$PATH"
ok=0; n=0; check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); echo "ok   $1"; else echo "FAIL $1"; fi; }
K=build/kaggle/kernel-k
EVALSETS_DS=solidsketch-evalsets bash tools/train/push.sh u solidsketch-ai-train-v2 k > "$T/o1" 2>&1
check "EVALSETS_DS set in the kernel" 'grep -q "^EVALSETS_DS = \"solidsketch-evalsets\"$" $K/train.py'
check "dataset attached" 'grep -q "\"u/solidsketch-evalsets\"" $K/kernel-metadata.json'
check "kernel compiles" 'python3 -m py_compile $K/train.py'
bash tools/train/push.sh u solidsketch-ai-train-v2 k > "$T/o2" 2>&1
check "without it: empty, not attached" 'grep -q "^EVALSETS_DS = \"\"$" $K/train.py && ! grep -q evalsets $K/kernel-metadata.json'
echo "push evalsets: $ok/$n"; [ $ok = $n ]
