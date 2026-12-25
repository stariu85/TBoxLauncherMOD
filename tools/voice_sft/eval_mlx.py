#!/usr/bin/env python3
"""Evaluate a base or LoRA/fused Qwen3-0.6B model on eval_live.jsonl via mlx-lm."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import time

from mlx_lm import generate, load
from mlx_lm.sample_utils import make_sampler


def extract_json(raw: str) -> dict | None:
    start = raw.find("{")
    end = raw.rfind("}")
    if start < 0 or end <= start:
        return None
    try:
        obj = json.loads(raw[start : end + 1])
        return obj if isinstance(obj, dict) else None
    except json.JSONDecodeError:
        return None


def main() -> None:
    parser = argparse.ArgumentParser(description="Evaluate Qwen3-0.6B voice command accuracy with mlx-lm")
    parser.add_argument("--model", required=True, help="HF model id or fused local path")
    parser.add_argument("--adapter-path", default=None, help="Optional LoRA adapter directory")
    parser.add_argument("--eval-file", type=Path, required=True)
    parser.add_argument("--system-prompt-file", type=Path, required=True)
    parser.add_argument("--max-tokens", type=int, default=64)
    args = parser.parse_args()

    system_prompt = args.system_prompt_file.read_text(encoding="utf-8").strip()
    examples = [
        json.loads(line)
        for line in args.eval_file.read_text(encoding="utf-8").splitlines()
        if line.strip()
    ]

    model, tokenizer = load(args.model, adapter_path=args.adapter_path)
    sampler = make_sampler(temp=0.0)

    valid_json = 0
    tool_ok = 0
    exact_ok = 0
    total_ms = 0.0

    for idx, ex in enumerate(examples, start=1):
        prompt = (
            f"<|im_start|>system\n{system_prompt}<|im_end|>\n"
            f"<|im_start|>user\n{ex['text']}<|im_end|>\n"
            f"<|im_start|>assistant\n<think>\n\n</think>\n\n"
        )
        t0 = time.perf_counter()
        raw = generate(
            model,
            tokenizer,
            prompt=prompt,
            max_tokens=args.max_tokens,
            sampler=sampler,
            verbose=False,
        )
        dt_ms = (time.perf_counter() - t0) * 1000.0
        total_ms += dt_ms

        for stop in ("<|im_end|>", "<|endoftext|>"):
            if stop in raw:
                raw = raw.split(stop, 1)[0]
        raw = raw.strip()

        parsed = extract_json(raw)
        if parsed is not None:
            valid_json += 1
        pred_tool = parsed.get("tool") if parsed else None
        pred_args = parsed.get("args") if parsed else None

        exp_tool = ex["tool"]
        exp_args = ex["args"]
        is_tool = pred_tool == exp_tool
        is_exact = is_tool and (pred_args == exp_args)
        if is_tool:
            tool_ok += 1
        if is_exact:
            exact_ok += 1

        status = "OK" if is_exact else ("TOOL" if is_tool else "MISS")
        print(f"[{idx:02d}/{len(examples):02d}] {status:4s} {dt_ms:6.0f}ms | {ex['text']}")
        if not is_exact:
            print(f"       expected: tool={exp_tool} args={json.dumps(exp_args, ensure_ascii=False)}")
            print(f"       got:      {raw}")

    n = len(examples)
    print("-" * 72)
    print(f"Valid JSON:  {valid_json}/{n} ({100.0 * valid_json / n:.1f}%)")
    print(f"Tool match:  {tool_ok}/{n} ({100.0 * tool_ok / n:.1f}%)")
    print(f"Exact match: {exact_ok}/{n} ({100.0 * exact_ok / n:.1f}%)")
    print(f"Avg latency: {total_ms / n:.0f} ms/command")


if __name__ == "__main__":
    main()
