#!/usr/bin/env bash
# Sky deliveries: one arm64 debug APK per K with its own versionCode / versionName (docs/sky/RANGES.md), no AI model inside.
# Usage: bash scripts/sky_apks.sh <date> <K>:<code>:<name> ...   e.g. k3:2605:26-sky-k3-ai1
# build.gradle is restored after the run; APKs go to dist/solidsketch-m10-<K>-<name>-<date>.apk; log logs/sky_apks.log.
set -e
cd "$(dirname "$0")/.."
d=$1; shift
[ ! -d app/src/debug/assets/model ] || { echo "PROBLEM: a model in app/src/debug/assets/model"; exit 1; }
cp app/build.gradle /tmp/build.gradle.sky
trap 'cp /tmp/build.gradle.sky app/build.gradle' EXIT
mkdir -p dist logs
for s in "$@"; do
  IFS=: read -r k code name <<< "$s"
  sed -i -E "s/versionCode [0-9]+/versionCode $code/; s/versionName '[^']*'/versionName '$name'/" app/build.gradle
  bash scripts/gradlew.sh --max-workers=3 -Pabis=arm64-v8a assembleDebug >> logs/sky_apks.log 2>&1
  cp app/build/outputs/apk/debug/solidsketch_v27-debug.apk "dist/solidsketch-m10-$k-$name-$d.apk"
  echo "OK $k $code $name dist/solidsketch-m10-$k-$name-$d.apk"
done
