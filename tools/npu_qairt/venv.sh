# sourced: swap + the qai-hub-models 0.68.0 gemma4 venv (/mnt/q/vh) + the E2B checkpoint in $MD (shared by npu-* plans)
rm -f /mnt/q/gemma/*.tar.gz /mnt/q/*.zip /mnt/q/sdk*.zip 2>/dev/null   # run 47949036422 ran out of disk
[ -f /mnt/swapq ] || { sudo fallocate -l ${SWAP_G:-28}G /mnt/swapq && sudo chmod 600 /mnt/swapq && sudo mkswap /mnt/swapq >/dev/null && sudo swapon /mnt/swapq; }
[ -x /mnt/q/vh/bin/python ] || { python3.12 -m venv /mnt/q/vh && /mnt/q/vh/bin/pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "qai-hub-models==0.68.0" 2>&1 | tail -1
/mnt/q/vh/bin/pip install -q --extra-index-url https://download.pytorch.org/whl/cpu "transformers>=5.10,<5.11" "aimet-onnx==2.28.0" accelerate==1.12.0 \
  sentencepiece==0.2.1 onnx==1.18.0 onnxscript==0.7.0 onnx-ir==0.2.1 torch==2.10.0 torchvision==0.25.0 onnxruntime==1.31.0 psutil datasets \
  safetensors opencv-python-headless peft pyyaml 2>&1 | grep -viE "notice|resolver|requires|incompatible" | tail -2; }
MD=/mnt/q/gemma; mkdir -p $MD; [ -n "$(find $MD -name config.json)" ] || { kaggle models instances versions download google/gemma-4/transformers/gemma-4-e2b-it/1 -p $MD --untar 2>&1 | tail -2; rm -f $MD/*.tar.gz; }
MD=$(dirname "$(find $MD -name config.json | head -1)")
KU=$(python3.12 -c 'from kaggle.api.kaggle_api_extended import KaggleApi as K; a=K(); a.authenticate(); print(a.config_values.get("username") or "")' 2>/dev/null)
