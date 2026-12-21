#!/usr/bin/env bash
# plan qairt-lora4s6-ar128: lora4.sh on the stage 6 model (L4_STAGE=6, s6_roles.txt)
L4_STAGE=6 L4_SEQ=128 exec bash "$(cd "$(dirname "$0")" && pwd)/lora4.sh" "$@"
