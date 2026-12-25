#!/usr/bin/env bash
set -euo pipefail

# Local LoRA SFT pipeline for Jetour Dashing voice commands on MacBook Air M2 (8 GB).
# Usage:
#   bash tools/voice_sft/train_and_export.sh setup
#   bash tools/voice_sft/train_and_export.sh data
#   bash tools/voice_sft/train_and_export.sh train
#   bash tools/voice_sft/train_and_export.sh eval
#   bash tools/voice_sft/train_and_export.sh fuse
#   bash tools/voice_sft/train_and_export.sh gguf

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK_DIR="${TBOX_SFT_WORK:-$HOME/tbox_voice_sft}"
VENV_DIR="$WORK_DIR/.venv"
DATA_DIR="$WORK_DIR/data"
ADAPTER_DIR="$WORK_DIR/adapters/qwen3-0.6b-dashing"
FUSED_DIR="$WORK_DIR/fused/qwen3-0.6b-dashing"
GGUF_DIR="$WORK_DIR/gguf"
LLAMA_CPP_DIR="$WORK_DIR/llama.cpp"
BASE_MODEL="Qwen/Qwen3-0.6B"

STAGE="${1:-all}"

ensure_arm64() {
  local arch
  arch="$(uname -m)"
  if [[ "$arch" != "arm64" ]]; then
    echo "ERROR: expected arm64 Apple Silicon shell, got $arch" >&2
    exit 1
  fi
}

check_disk() {
  echo "Free disk space on /:"
  df -h / | tail -n 1
}

do_setup() {
  ensure_arm64
  check_disk
  mkdir -p "$WORK_DIR"
  if [[ ! -d "$VENV_DIR" ]]; then
    python3 -m venv "$VENV_DIR"
  fi
  "$VENV_DIR/bin/pip" install --upgrade pip
  "$VENV_DIR/bin/pip" install "mlx-lm>=0.25.2" "pyyaml"
  echo "Setup complete in $VENV_DIR"
}

do_data() {
  mkdir -p "$DATA_DIR"
  python3 "$SCRIPT_DIR/prepare_sft_data.py" --out-dir "$DATA_DIR"
}

do_train() {
  ensure_arm64
  check_disk
  mkdir -p "$ADAPTER_DIR"
  local cfg="$WORK_DIR/lora_config_resolved.yaml"
  SFT_DATA_DIR="$DATA_DIR" SFT_ADAPTER_DIR="$ADAPTER_DIR" \
    "$VENV_DIR/bin/python" -c "
import os, pathlib
tpl = pathlib.Path('$SCRIPT_DIR/lora_config_m2_8gb.yaml').read_text(encoding='utf-8')
tpl = tpl.replace('\${SFT_DATA_DIR}', os.environ['SFT_DATA_DIR'])
tpl = tpl.replace('\${SFT_ADAPTER_DIR}', os.environ['SFT_ADAPTER_DIR'])
pathlib.Path('$cfg').write_text(tpl, encoding='utf-8')
"
  echo "Starting LoRA training (close Android Studio to avoid swap on 8 GB RAM)..."
  "$VENV_DIR/bin/python" -m mlx_lm lora --config "$cfg"
}

do_eval() {
  ensure_arm64
  "$VENV_DIR/bin/python" "$SCRIPT_DIR/eval_mlx.py" \
    --model "$BASE_MODEL" \
    --adapter-path "$ADAPTER_DIR" \
    --eval-file "$DATA_DIR/eval_live.jsonl" \
    --system-prompt-file "$DATA_DIR/system_prompt.txt"
}

restore_base_tokenizer() {
  # mlx_lm fuse re-serializes tokenizer_config.json in transformers 5.x format
  # (extra_special_tokens as list, no vocab.json/merges.txt), which breaks
  # transformers 4.x used by llama.cpp's convert_hf_to_gguf.py.
  "$VENV_DIR/bin/python" -c "
import pathlib, shutil
from huggingface_hub import snapshot_download
snap = pathlib.Path(snapshot_download('$BASE_MODEL', local_files_only=True))
dst = pathlib.Path('$FUSED_DIR')
for name in ('tokenizer.json', 'tokenizer_config.json', 'vocab.json', 'merges.txt'):
    src = snap / name
    target = dst / name
    if src.exists():
        if target.exists():
            target.unlink()
        shutil.copy2(src, target)
        target.chmod(0o644)
        print(f'Restored {name} from base model cache')
"
}

do_fuse() {
  ensure_arm64
  rm -rf "$FUSED_DIR"
  mkdir -p "$(dirname "$FUSED_DIR")"
  "$VENV_DIR/bin/python" -m mlx_lm fuse \
    --model "$BASE_MODEL" \
    --adapter-path "$ADAPTER_DIR" \
    --save-path "$FUSED_DIR" \
    --dequantize
  restore_base_tokenizer
  echo "Fused HF model saved to $FUSED_DIR"
}

do_gguf() {
  ensure_arm64
  check_disk
  if [[ ! -f "$FUSED_DIR/config.json" ]]; then
    echo "ERROR: fused model not found at $FUSED_DIR. Run 'fuse' first." >&2
    exit 1
  fi
  restore_base_tokenizer
  local cmake_bin
  if command -v cmake >/dev/null 2>&1; then
    cmake_bin="$(command -v cmake)"
  elif [[ -x "$VENV_DIR/bin/cmake" ]]; then
    cmake_bin="$VENV_DIR/bin/cmake"
  else
    echo "Installing native cmake via pip into $VENV_DIR (avoiding Intel Homebrew)..."
    "$VENV_DIR/bin/pip" install "cmake>=3.25"
    cmake_bin="$VENV_DIR/bin/cmake"
  fi
  if [[ ! -d "$LLAMA_CPP_DIR" ]]; then
    git clone --depth 1 https://github.com/ggml-org/llama.cpp.git "$LLAMA_CPP_DIR"
  fi
  if [[ ! -x "$LLAMA_CPP_DIR/build/bin/llama-quantize" ]]; then
    "$cmake_bin" -B "$LLAMA_CPP_DIR/build" -S "$LLAMA_CPP_DIR" \
      -DCMAKE_OSX_ARCHITECTURES=arm64 \
      -DGGML_METAL=OFF \
      -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF
    "$cmake_bin" --build "$LLAMA_CPP_DIR/build" --config Release --target llama-quantize -j4
  fi
  "$VENV_DIR/bin/pip" install -r "$LLAMA_CPP_DIR/requirements/requirements-convert_hf_to_gguf.txt"
  mkdir -p "$GGUF_DIR"
  local f16="$GGUF_DIR/Qwen3-0.6B-Dashing-F16.gguf"
  local q8="$GGUF_DIR/Qwen3-0.6B-Dashing-Q8_0.gguf"
  local q4="$GGUF_DIR/Qwen3-0.6B-Dashing-Q4_K_M.gguf"
  "$VENV_DIR/bin/python" "$LLAMA_CPP_DIR/convert_hf_to_gguf.py" "$FUSED_DIR" --outfile "$f16" --outtype f16
  "$LLAMA_CPP_DIR/build/bin/llama-quantize" "$f16" "$q8" Q8_0
  "$LLAMA_CPP_DIR/build/bin/llama-quantize" "$f16" "$q4" Q4_K_M
  rm -f "$f16"
  ls -lh "$q8" "$q4"
  echo "Done! GGUF files are in $GGUF_DIR (F16 removed to save disk space)."
}

case "$STAGE" in
  setup) do_setup ;;
  data) do_data ;;
  train) do_train ;;
  eval) do_eval ;;
  fuse) do_fuse ;;
  gguf) do_gguf ;;
  all)
    do_setup
    do_data
    do_train
    do_eval
    do_fuse
    do_gguf
    ;;
  *)
    echo "Unknown stage: $STAGE (expected: setup|data|train|eval|fuse|gguf|all)" >&2
    exit 1
    ;;
esac
