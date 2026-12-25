# Локальное дообучение `Qwen3-0.6B` на MacBook Air M2 (8 ГБ)

Пайплайн дообучает компактную модель `Qwen/Qwen3-0.6B` через **`mlx-lm` LoRA**
по словарю [`docs/voice_commands/dataset.ru.jsonl`](../../docs/voice_commands/dataset.ru.jsonl)
и конвертирует результат в `GGUF` (`Q8_0` и `Q4_K_M`) для `llama.cpp` на ГУ.

## Почему так

- Рабочие файлы, `.venv`, адаптеры и GGUF создаются **вне репозитория** —
  в `~/tbox_voice_sft/`, чтобы не засорять git и индекс Android Studio.
- Используется точный формат `prompt`/`completion` с `<think>\n\n</think>\n\n`,
  побитово совпадающий с `Qwen3NoThinkChatTemplate` в `AssistantLlmEngine.kt`.
- По умолчанию `reply` для всех инструментов (кроме `reply_only`) очищается до
  `""` — это экономит ~40–50% времени генерации на CPU ГУ.
- Контрольные фразы из `eval_live.jsonl` (включая реальные фразы из логов ГУ)
  автоматически исключаются из `train.jsonl` / `valid.jsonl`.

## Требования и память

- **Перед `train` закройте Android Studio и тяжёлые вкладки браузера** (на 8 ГБ RAM
  под LoRA `0.6B` с `batch_size=2`, `grad_checkpoint=true` нужно ~3.5–5 ГБ).
- **Свободное место на диске:** минимум ~6–7 ГБ (HF-кэш ~1.2 ГБ, `.venv` ~1 ГБ,
  fused ~1.2 ГБ, GGUF `Q8_0` + `Q4_K_M` ~1.1 ГБ, сборка `llama.cpp` ~0.7 ГБ;
  промежуточный `F16.gguf` удаляется автоматически).

## Запуск по шагам

Из корня репозитория:

```bash
# 1. Создать venv в ~/tbox_voice_sft/.venv и поставить mlx-lm
bash tools/voice_sft/train_and_export.sh setup

# 2. Собрать сбалансированные train.jsonl / valid.jsonl / eval_live.jsonl
bash tools/voice_sft/train_and_export.sh data

# 3. Обучить LoRA (~20-40 мин на M2 8 ГБ; закройте Android Studio!)
bash tools/voice_sft/train_and_export.sh train

# 4. Проверить точность на 24 живых фразах (eval_live.jsonl)
bash tools/voice_sft/train_and_export.sh eval

# 5. Слить LoRA в полноценную HF-модель
bash tools/voice_sft/train_and_export.sh fuse

# 6. Конвертировать в GGUF (Q8_0 и Q4_K_M)
bash tools/voice_sft/train_and_export.sh gguf
```

Либо одной командой `bash tools/voice_sft/train_and_export.sh all`.

> Чтобы оставить русские `reply` для сравнения, запустите подготовку вручную:
> `python3 tools/voice_sft/prepare_sft_data.py --keep-reply`.

## Что дальше после получения GGUF

1. Сравните точность на `eval_live.jsonl` (ориентир: `>= 85–90%` точного
   совпадения `tool + args`).
2. Проверьте оба файла на ГУ:
   - `Qwen3-0.6B-Dashing-Q4_K_M.gguf` (~400 МБ — максимальная скорость),
   - `Qwen3-0.6B-Dashing-Q8_0.gguf` (~640 МБ — точнее на редких словоформах и числах).
3. Подставьте `~/tbox_voice_sft/data/system_prompt.txt` в
   `AssistantLlmEngine.SYSTEM_PROMPT` и уберите `[vehicleStateSnapshot]` из промпта
   (или переобучите со снимком), а текст ответа для выполненных команд берите из
   `AssistantTools`.
