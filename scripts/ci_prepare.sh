#!/usr/bin/env bash
# GitHub Actions only (called at the end of scripts/fetch_deps.sh when GITHUB_ACTIONS=true; the workflow file itself
# cannot be changed from the cloud sessions' GitHub connector). Prepares the "Build APK" job for an arm64 debug APK
# WITH OpenCASCADE (step 8.5):
#  1. applies patches/pending/*.patch (edits of files too big to push through the connector), commits them and tries to
#     push the commit back to the branch (a read-only token leaves them pending; the APK still has them);
#  2. installs NDK 30.0.16248370 + CMake 4.1.2 + platform 35 and writes local.properties (as on the owner's PC);
#  3. builds OCCT for arm64-v8a (scripts/build_occt.sh, about an hour on the runner; no cache: the workflow has none);
#  4. makes the Gradle build arm64 only (-Pabis default through ~/.gradle/gradle.properties on the runner only).
set -euo pipefail
cd "$(dirname "$0")/.."
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "ci_prepare.sh: not on GitHub Actions, nothing to do"; exit 0; }
echo "== ci_prepare $(date -u +%FT%TZ)"

shopt -s nullglob
P=(patches/pending/*.patch)
if [ ${#P[@]} -gt 0 ]; then
  for p in "${P[@]}"; do echo "applying $p"; git apply --whitespace=nowarn "$p"; git rm -q "$p"; done
  git add -A app sscore scripts tests docs
  git -c user.name="Claude" -c user.email=noreply@anthropic.com commit -qm "Apply pending patches (CI): ${P[*]}"
  git push origin "HEAD:${GITHUB_REF_NAME}" || echo "push refused (read-only token): the patches stay in patches/pending"
fi

SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
[ -n "$SDK" ] || { echo "PROBLEM: no ANDROID_SDK_ROOT"; exit 1; }
SM=$(command -v sdkmanager || ls "$SDK"/cmdline-tools/*/bin/sdkmanager | head -1)
yes | "$SM" --sdk_root="$SDK" --licenses > /dev/null || true
"$SM" --sdk_root="$SDK" "ndk;30.0.16248370" "cmake;4.1.2" "platforms;android-35" > /dev/null
echo "sdk.dir=$SDK" > local.properties

mkdir -p logs "$HOME/.gradle"
bash scripts/build_occt.sh arm64-v8a > logs/ci-occt.log 2>&1 || { tail -80 logs/ci-occt.log; exit 1; }
tail -2 logs/ci-occt.log
echo "abis=arm64-v8a" >> "$HOME/.gradle/gradle.properties"
echo "OK: ci_prepare (OCCT arm64 ready, arm64-only APK)"
