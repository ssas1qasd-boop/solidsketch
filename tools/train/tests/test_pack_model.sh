#!/usr/bin/env bash
# pack_model.sh --any (owner 2026-12-06 13:10 Cairo: a stage's .litertlm inside the debug APK): name, size and sha256 come
# from the file itself; parts of the asked size; manifest lines match; the joined parts give the same sha256.
set -u; D=$(mktemp -d); ok=0; bad=0; t() { if eval "$2"; then ok=$((ok+1)); else bad=$((bad+1)); echo "FAIL $1"; fi; }
P=$(cd "$(dirname "$0")/../../.." && pwd)/scripts/pack_model.sh
{ printf 'LITERTLM'; head -c 50000 /dev/urandom; } > $D/my-stage-npu.litertlm
SHA=$(sha256sum $D/my-stage-npu.litertlm | cut -d' ' -f1)
out=$(PACK_OUT=$D/model bash $P --any $D/my-stage-npu.litertlm 16384 2>&1); t exit "[ $? = 0 ]"
t model "[ \"\$(head -1 $D/model/manifest.tsv)\" = \"\$(printf 'model\tmy-stage-npu.litertlm\t50008\t%s' $SHA)\" ]"
t parts "[ \$(grep -c '^part' $D/model/manifest.tsv) = 4 ]"
t join "[ \"\$(cat $D/model/part*.litertlm | sha256sum | cut -d' ' -f1)\" = $SHA ]"
t done "grep -q $SHA $D/model/.done"
t src "[ -s $D/my-stage-npu.litertlm ]"   # the source is kept
out=$(PACK_OUT=$D/m2 bash $P --any $D/none.litertlm 2>&1); t missing "[ $? != 0 ] && echo \"\$out\" | grep -q PROBLEM"
head -c 100 /dev/urandom > $D/bad.litertlm
out=$(PACK_OUT=$D/m3 bash $P --any $D/bad.litertlm 2>&1); t magic "[ $? != 0 ] && echo \"\$out\" | grep -q LITERTLM"
rm -rf $D; echo "test_pack_model: $ok ok, $bad failed"; [ $bad = 0 ]
