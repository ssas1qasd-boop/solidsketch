#!/usr/bin/env bash
# Snapshot the whole working tree (respecting .gitignore) to the "autosave" branch and push it.
# It never touches your current branch, index or files, so it is safe to run at any time.
# Usage: autosave.sh [--force]     (--force ignores the time gap)
set -u
cd "${CLAUDE_PROJECT_DIR:-.}" || exit 0
git rev-parse --git-dir >/dev/null 2>&1 || exit 0
GITDIR=$(git rev-parse --git-dir)
STAMP="$GITDIR/autosave.last"
USAGE_FILE="${USAGE_FILE:-$HOME/.claude/usage-live.json}"
GAP=${AUTOSAVE_MIN_GAP:-300}          # seconds between autosaves in normal times
HIGH_GAP=${AUTOSAVE_HIGH_GAP:-60}     # seconds between autosaves when usage is high
THRESHOLD=${AUTOSAVE_USAGE_PCT:-85}   # five-hour usage percent that counts as "high"

now=$(date +%s); last=$(cat "$STAMP" 2>/dev/null || echo 0); force=0
[ "${1:-}" = "--force" ] && force=1

pct=""
if [ -f "$USAGE_FILE" ]; then
  pct=$(sed -n 's/.*"five_hour_pct":\([0-9.]*\).*/\1/p' "$USAGE_FILE" | head -1); pct=${pct%%.*}
fi
gap=$GAP
if [ -n "$pct" ] && [ "$pct" -ge "$THRESHOLD" ] 2>/dev/null; then
  gap=$HIGH_GAP
  echo "autosave: five-hour usage is ${pct}%. Wind down: finish the step, commit, update docs/PROGRESS.md." >&2
fi
[ "$force" = 0 ] && [ $((now - last)) -lt "$gap" ] && exit 0

IDX="$GITDIR/autosave.index"; rm -f "$IDX"
export GIT_INDEX_FILE="$IDX"
git rev-parse -q --verify HEAD >/dev/null 2>&1 && git read-tree HEAD
git add -A >/dev/null 2>&1
tree=$(git write-tree) || { rm -f "$IDX"; exit 0; }
unset GIT_INDEX_FILE; rm -f "$IDX"

parent=$(git rev-parse -q --verify refs/heads/autosave || git rev-parse -q --verify HEAD || true)
if [ -n "$parent" ] && [ "$(git rev-parse "$parent^{tree}")" = "$tree" ]; then echo "$now" > "$STAMP"; exit 0; fi
msg="autosave $(date -u +%FT%TZ)"
if [ -n "$parent" ]; then commit=$(git commit-tree "$tree" -p "$parent" -m "$msg"); else commit=$(git commit-tree "$tree" -m "$msg"); fi
git update-ref refs/heads/autosave "$commit"
echo "$now" > "$STAMP"

if git remote get-url origin >/dev/null 2>&1; then
  timeout 90 git push -q origin autosave 2>/dev/null && echo "autosave: pushed ${commit:0:7}" >&2 || echo "autosave: saved locally, push failed (check network or login)" >&2
else
  echo "autosave: saved locally on branch autosave (no remote 'origin' yet)" >&2
fi
exit 0
