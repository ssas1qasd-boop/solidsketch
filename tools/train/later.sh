#!/usr/bin/env bash
# Owner 2026-12-11 09:47 UTC: a training plan that starts by itself at a set UTC time, after Kaggle's weekly GPU quota resets
# (plan=later-YYYYMMDDHHMM-<plan>, .github/workflows/train-later.yml). Only the plans listed here may start this way.
#   later.sh parse <later-plan>        prints "<YYYYMMDDHHMM> <plan>", exit 1 when malformed or not allowed
#   later.sh wait <YYYYMMDDHHMM> <max minutes> [last]   sleeps until the time, at most <max> minutes; prints reached / not yet;
#                                      with last, exit 1 if the time is still ahead after this chunk
set -euo pipefail
ALLOWED="train-stage4-resume train-stage4-resume-check"
case "${1:-}" in
  parse) P=${2:-}; AT=${P#later-}; AT=${AT%%-*}; PLAN=${P#later-"$AT"-}
    [[ "$P" == later-* && "$AT" =~ ^[0-9]{12}$ ]] || { echo "PROBLEM: not later-YYYYMMDDHHMM-<plan>: $P"; exit 1; }
    case " $ALLOWED " in *" $PLAN "*) ;; *) echo "PROBLEM: plan $PLAN may not start later (allowed: $ALLOWED)"; exit 1;; esac
    date -u -d "${AT:0:8} ${AT:8:2}:${AT:10:2}" +%s > /dev/null || { echo "PROBLEM: bad time $AT"; exit 1; }
    echo "$AT $PLAN";;
  wait) AT=$2; MAX=$3; LAST=${4:-}
    T=$(date -u -d "${AT:0:8} ${AT:8:2}:${AT:10:2}" +%s); NOW=${NOW_EPOCH:-$(date -u +%s)}; S=$((T - NOW))
    if [ $S -le 0 ]; then echo "reached: $(date -u -d @"$T" '+%F %H:%M UTC') has passed"; exit 0; fi
    C=$((MAX * 60)); [ $S -lt $C ] && C=$S
    echo "waiting $((C / 60)) min of $((S / 60)) min to $(date -u -d @"$T" '+%F %H:%M UTC')"; sleep $C
    if [ $C -ge $S ]; then echo "reached"; exit 0; fi
    echo "not yet: $(((S - C) / 60)) min left"; [ "$LAST" = last ] && { echo "PROBLEM: the time is still ahead after the last wait"; exit 1; }; exit 0;;
  *) echo "usage: later.sh parse <plan> | wait <YYYYMMDDHHMM> <max-min> [last]"; exit 2;;
esac
