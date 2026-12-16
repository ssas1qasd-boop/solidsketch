#!/usr/bin/env bash
# plan qairt-lora4-ar128: AR-128 graph of the base + 4 switchable role LoRAs (lora4.sh)
L4_SEQ=128 exec bash "$(cd "$(dirname "$0")" && pwd)/lora4.sh" "$@"
