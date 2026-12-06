#!/usr/bin/env bash
# Run 47581095734 (3b): "The hosted runner lost communication with the server" after 1 h 58 min, no log at all: the NPU
# export swapped the runner's 16 GB RAM away. This puts process PID (default: the caller's shell) and its children in a
# cgroup v2 with memory.max = GB, so the export swaps inside its own cap and the runner keeps RAM (an OOM kill then shows
# in the log). Usage: memcap.sh <GB> [pid]. CG_ROOT and SUDO are for the test (tools/train/tests/test_memcap.sh).
set -u
G=${1:?GB}; P=${2:-$PPID}; R=${CG_ROOT:-/sys/fs/cgroup}; S=${SUDO-sudo}
[ -f "$R/cgroup.controllers" ] || { echo "memcap: no cgroup v2 at $R, not capped"; exit 0; }
$S mkdir -p "$R/ssexport" || { echo "memcap: mkdir failed, not capped"; exit 0; }
echo "+memory" | $S tee "$R/cgroup.subtree_control" > /dev/null 2>&1 || true
echo $(( G * 1024 * 1024 * 1024 )) | $S tee "$R/ssexport/memory.max" > /dev/null || { echo "memcap: memory.max failed, not capped"; exit 0; }
echo "$P" | $S tee "$R/ssexport/cgroup.procs" > /dev/null || { echo "memcap: move failed, not capped"; exit 0; }
echo "memcap: pid $P capped at $G GB RAM (swap inside the cap)"
