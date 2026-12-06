#!/usr/bin/env bash
# Checks that the Qualcomm compiler plugin's shared libraries load BEFORE the long export (run 47592064373 failed after
# 1 h: "libc++.so.1: cannot open shared object file"). Installs libc++1/libc++abi1 if something is missing, checks again.
# Env for tests: SS_PLUGIN_SO (files), SS_LIBDIR, SS_LDD, SS_APT.
# The plugin links libstdc++; the QAIRT libs it loads (ai-edge-litert-sdk-qualcomm, x86_64-linux-clang) need libc++.so.1,
# libc++abi.so.1, libunwind.so.1. ldd runs with the SDK lib dir on LD_LIBRARY_PATH (else libQnn*.so show "not found").
if [ -z "${SS_PLUGIN_SO:-}" ]; then
  P=$(python3 -c 'import ai_edge_litert,os;print(os.path.dirname(ai_edge_litert.__file__))' 2>/dev/null)
  L=$(python3 -c 'import ai_edge_litert_sdk_qualcomm as m,os;print(os.path.join(os.path.dirname(m.__file__),"data/lib/x86_64-linux-clang"))' 2>/dev/null)
  SS_PLUGIN_SO="$P/vendors/qualcomm/compiler/libLiteRtCompilerPlugin_Qualcomm.so"
  for f in libQnnHtp libQnnSystem libQnnIr libQnnSaver; do SS_PLUGIN_SO="$SS_PLUGIN_SO $L/$f.so"; done; SS_LIBDIR=$L
fi
LDD=${SS_LDD:-ldd}; APT=${SS_APT:-"sudo apt-get install -y -q"}
for f in $SS_PLUGIN_SO; do [ -f "$f" ] || { echo "PROBLEM: Qualcomm plugin/SDK file not found ($f)"; exit 1; }; done
SO=$SS_PLUGIN_SO
miss() { for f in $SO; do LD_LIBRARY_PATH="${SS_LIBDIR:-}${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" $LDD "$f" 2>&1 | grep "not found"; done | sort -u; }
if [ -n "$(miss)" ]; then
  echo "plugin_deps: missing: $(miss | awk '{print $1}' | tr '\n' ' ')- installing libc++1 libc++abi1 libunwind-18"
  [ -n "${SS_APT:-}" ] || sudo apt-get update -q > /dev/null 2>&1
  $APT libc++1 libc++abi1 libunwind-18 > "${TMPDIR:-/tmp}/plugin_deps_apt.log" 2>&1   # run 47598998636: libunwind.so.1 not pulled in
fi
M=$(miss); [ -z "$M" ] || { echo "PROBLEM: the Qualcomm plugin still misses: $M"; tail -5 "${TMPDIR:-/tmp}/plugin_deps_apt.log" 2>/dev/null; exit 1; }
echo "plugin_deps: OK ($SO)"
