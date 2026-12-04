#!/usr/bin/env bash
# scripts/z2c_gate.sh: a sample that crashes the test JVM (CI 2026-12-04, shard 10: a9c4479f, after a stall restart) is
# written to z2c-failed.tsv as "crash" and the gate starts again, instead of stopping with ~300 samples not checked.
# A fake gate (Z2C_GATE_CMD) dies on sample "bad" the first time, then finishes. Run: bash tools/z2c/tests/test_gate_crash.sh
set -u
cd "$(dirname "$0")/../../.."
T=$(mktemp -d); trap 'rm -rf "${T:?}"' EXIT
cat > "$T/fake.sh" <<'F'
out=$AI_FACTORY_OUT
if ! grep -q '^bad' "$out/z2c-failed.tsv" 2>/dev/null; then echo bad > "$out/z2c-running.txt"; exit 1; fi
echo "factory z2c: 1 ok" ; : > "$out/z2c-running.txt"; touch "$out/done"; exit 0
F
Z2C_GATE_CMD="bash $T/fake.sh" Z2C_GATE_STALL=30 bash scripts/z2c_gate.sh "$T/conv" "$T/out" > "$T/log" 2>&1; rc=$?
fail=0
[ "$rc" = 0 ] || { echo "FAIL: gate exit $rc"; fail=1; }
grep -q $'^bad\tcrash' "$T/out/z2c-failed.tsv" 2>/dev/null || { echo "FAIL: bad not written as crash"; fail=1; }
[ -f "$T/out/done" ] || { echo "FAIL: gate not started again"; fail=1; }
[ $fail = 0 ] && echo "gate crash: 1/1"; exit $fail
