#!/usr/bin/env bash
# Zip64 probe on the emulator: installs each APK variant, starts the probe, reads its Z64PROBE log line, uninstalls.
# Usage: bash tools/apk_probe/emu_probe.sh <work dir> <out dir>
set -uo pipefail
W=$1; O=$2; P=com.solidsketchapp.z64probe; mkdir -p "$O"
log() { echo "$*" | tee -a "$O/emu.txt"; }
adb wait-for-device; log "device: API $(adb shell getprop ro.build.version.sdk | tr -d '\r') $(adb shell getprop ro.build.version.release | tr -d '\r')"
adb shell df -h /data | tail -1 | tee -a "$O/emu.txt"
# split APKs (owner decision PIPELINE 40b9be1a): base + model splits with adb install-multiple
log "== split APKs: base.apk + $(ls "$W"/splits/*.apk | xargs -n1 basename | tr '\n' ' ')"
adb uninstall $P > /dev/null 2>&1; adb logcat -c
t=$(date +%s); out=$(timeout 1500 adb install-multiple --no-incremental "$W/base.apk" "$W"/splits/*.apk 2>&1 | tail -3); log "install-multiple ($(( $(date +%s) - t )) s): $out"
adb shell pm path $P | tr -d '\r' | tee -a "$O/emu.txt"
if adb shell pm path $P | grep -q split_model; then   # installed with its splits (adb's progress output hides "Success")
  adb shell am start -W -n $P/.Main > /dev/null 2>&1
  for i in $(seq 1 120); do l=$(adb logcat -d -s Z64PROBE:I | grep -E "OK |ERROR" | tail -1); [ -n "$l" ] && break; sleep 5; done
  log "probe: ${l:-no Z64PROBE line in 600 s}"; exp=$(cat "$O/last.sha256")
  echo "$l" | grep -q "sha256=$exp" && log "SPLITS: last part sha256 MATCHES" || log "SPLITS: last part sha256 does not match ($exp expected)"
else adb logcat -d | grep -iE "PackageManager|split|signature" | tail -8 >> "$O/emu.txt"; fi
adb uninstall $P > /dev/null 2>&1
for v in "$O/small-ours.apk" "$W/big-ours.apk" "$W/big29-v1.apk"; do
  [ -f "$v" ] || { log "$(basename "$v"): missing"; continue; }
  log "== $(basename "$v") ($(stat -c %s "$v") bytes)"
  adb uninstall $P > /dev/null 2>&1; adb logcat -c
  t=$(date +%s); out=$(timeout 1500 adb install -r "$v" 2>&1 | tail -3); log "install ($(( $(date +%s) - t )) s): $out"
  if echo "$out" | grep -q Success; then
    adb shell am start -W -n $P/.Main > /dev/null 2>&1
    for i in $(seq 1 120); do l=$(adb logcat -d -s Z64PROBE:I | grep -E "OK |ERROR" | tail -1); [ -n "$l" ] && break; sleep 5; done
    log "probe: ${l:-no Z64PROBE line in 600 s}"; adb logcat -d -s Z64PROBE:I | grep openFd | tail -1 | tee -a "$O/emu.txt"
    exp=$(cat "$O/last.sha256"); case "$v" in *small*) exp=$(cat "$O/first.sha256");; esac; echo "$l" | grep -q "sha256=$exp" && log "last part sha256 MATCHES" || log "last part sha256 does not match ($exp expected)"
  else adb logcat -d | grep -iE "PackageManager|apk|signature|zip" | tail -8 >> "$O/emu.txt"; fi
  adb uninstall $P > /dev/null 2>&1
done
