#!/usr/bin/env bash
# plugin_deps.sh (run 47592064373: the Qualcomm compiler plugin did not load, "libc++.so.1: cannot open shared object
# file", found only after 1 h of export). Fake ldd/apt. Run: bash tools/train/tests/test_plugin_deps.sh
S=$(dirname "$0")/../export/plugin_deps.sh; T=$(mktemp -d); ok=0; n=0
check() { n=$((n+1)); if eval "$2"; then ok=$((ok+1)); echo "ok   $1"; else echo "FAIL $1"; fi; }
touch "$T/lib.so"
cat > "$T/ldd_missing" <<'X'
#!/bin/sh
[ -f "$(dirname "$0")/installed" ] && echo "	libc++.so.1 => /usr/lib/libc++.so.1" || echo "	libc++.so.1 => not found"
X
cat > "$T/apt" <<'X'
#!/bin/sh
echo "$@" >> "$(dirname "$0")/apt.log"; touch "$(dirname "$0")/installed"
X
cat > "$T/apt_noop" <<'X'
#!/bin/sh
echo "$@" >> "$(dirname "$0")/apt.log"
X
chmod +x "$T"/ldd_missing "$T"/apt "$T"/apt_noop
SS_PLUGIN_SO="$T/lib.so" SS_LDD="$T/ldd_missing" SS_APT="$T/apt" bash "$S" > "$T/o1" 2>&1; r=$?
check "missing then installed: exit 0" "[ $r = 0 ]"
check "apt asked for libc++1" "grep -q 'libc++1' '$T/apt.log'"
check "apt asked for libunwind-18 (run 47598998636: libunwind.so.1 still missing)" "grep -q 'libunwind-18' '$T/apt.log'"
rm -f "$T/installed" "$T/apt.log"
SS_PLUGIN_SO="$T/lib.so" SS_LDD="$T/ldd_missing" SS_APT="$T/apt_noop" bash "$S" > "$T/o2" 2>&1; r=$?
check "still missing after apt: exit 1" "[ $r = 1 ]"
check "names the missing library" "grep -q 'libc++.so.1' '$T/o2'"
touch "$T/installed"; rm -f "$T/apt.log"
SS_PLUGIN_SO="$T/lib.so" SS_LDD="$T/ldd_missing" SS_APT="$T/apt" bash "$S" > /dev/null 2>&1; r=$?
check "nothing missing: exit 0, no apt" "[ $r = 0 ] && [ ! -f '$T/apt.log' ]"
SS_PLUGIN_SO="$T/none.so" SS_LDD="$T/ldd_missing" SS_APT="$T/apt" bash "$S" > /dev/null 2>&1; r=$?
check "plugin file absent: exit 1" "[ $r = 1 ]"
cat > "$T/ldd_path" <<'X'
#!/bin/sh
case ":$LD_LIBRARY_PATH:" in *:/sdk/lib:*) echo "	libQnnHtp.so => /sdk/lib/libQnnHtp.so";; *) echo "	libQnnHtp.so => not found";; esac
X
chmod +x "$T/ldd_path"; touch "$T/lib2.so"; rm -f "$T/apt.log"
SS_PLUGIN_SO="$T/lib.so $T/lib2.so" SS_LIBDIR=/sdk/lib SS_LDD="$T/ldd_path" SS_APT="$T/apt" bash "$S" > /dev/null 2>&1; r=$?
check "SDK dir on LD_LIBRARY_PATH: QNN libs found, no apt" "[ $r = 0 ] && [ ! -f '$T/apt.log' ]"
SS_PLUGIN_SO="$T/lib.so $T/none.so" SS_LDD="$T/ldd_path" SS_APT="$T/apt" bash "$S" > /dev/null 2>&1; r=$?
check "one of several files absent: exit 1" "[ $r = 1 ]"
rm -rf "$T"; echo "plugin_deps: $ok/$n"; [ $ok = $n ]
