#!/usr/bin/env bash
# plan=qairt-aihub-qdq-ar128: AI Hub ranges -> simulator compare + AR-128 DLC; saves the AI Hub model to a private Kaggle dataset
AQ_SEQ=128 AQ_SAVE=1 exec bash "$(dirname "$0")/aihub-qdq.sh" "$@"
