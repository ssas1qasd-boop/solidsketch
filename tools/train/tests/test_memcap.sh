#!/usr/bin/env bash
# memcap.sh on a fake cgroup tree: writes memory.max in bytes and the pid; no cgroup v2 = no cap, exit 0.
set -u; D=$(mktemp -d); ok=0; bad=0; t() { if eval "$2"; then ok=$((ok+1)); else bad=$((bad+1)); echo "FAIL $1"; fi; }
M=$(dirname "$0")/../export/memcap.sh
mkdir -p $D/cg; touch $D/cg/cgroup.controllers
out=$(CG_ROOT=$D/cg SUDO= bash $M 13 4242); t exit "[ $? = 0 ]"
t max "[ \"\$(cat $D/cg/ssexport/memory.max)\" = 13958643712 ]"
t pid "[ \"\$(cat $D/cg/ssexport/cgroup.procs)\" = 4242 ]"
t ctl "grep -q +memory $D/cg/cgroup.subtree_control"
out=$(CG_ROOT=$D/none SUDO= bash $M 13 1); t nov2 "[ $? = 0 ] && echo \"$out\" | grep -q 'not capped'"
rm -rf $D; echo "test_memcap: $ok ok, $bad failed"; [ $bad = 0 ]
