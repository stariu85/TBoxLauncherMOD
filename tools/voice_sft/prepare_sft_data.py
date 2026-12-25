#!/usr/bin/env python3
"""Prepare balanced Qwen3 no-think SFT data for TBox Launcher voice commands.

Uses the exact prompt format expected by `Qwen3NoThinkChatTemplate` in
`AssistantLlmEngine.kt`, outputting `prompt`/`completion` JSONL files compatible
with `mlx_lm.lora` (`mask_prompt: true`).
"""

from __future__ import annotations

import argparse
from collections import defaultdict
import json
from pathlib import Path
import random
import re
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_DATASET = REPO_ROOT / "docs" / "voice_commands" / "dataset.ru.jsonl"
DEFAULT_OUT_DIR = Path.home() / "tbox_voice_sft" / "data"

# Ultra-compact system prompt designed for an SFT-tuned Qwen3-0.6B model.
# Keep this 1:1 with AssistantLlmEngine.SYSTEM_PROMPT after swapping in the trained GGUF.
COMPACT_SYSTEM_PROMPT = (
    "Команды Jetour Dashing. Отвечай ТОЛЬКО JSON {\"tool\":\"...\",\"args\":{...},\"reply\":\"...\"}. "
    "Инструменты: set_climate,set_heating,set_drive_mode,set_adas,set_body,set_audio,"
    "set_display,open_camera,open_app,navigate_to,call_contact,delegate_to_cloud,reply_only."
)

# Priority styles are kept first when capping frequent intents.
STYLE_PRIORITY = {
    "indirect": 0,
    "colloquial": 1,
    "complex": 2,
    "cloud": 2,
    "smalltalk": 2,
    "elliptical": 3,
    "request": 4,
    "explicit": 5,
    "imperative": 6,
    "polite": 7,
}

# Extra colloquial / indirect Russian phrases that are underrepresented in synthetic data.
# Exact holdout phrases for `eval_live.jsonl` are kept separate below.
EXTRA_TRAIN_EXAMPLES: list[dict[str, Any]] = [
    # Airflow / blowing in face -> set_climate (NOT windows!)
    {"intent": "climate.fan_speed", "text": "сильно дует", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "слишком сильно дует", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "дует как из пылесоса", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "убавь обдув", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "тише вентилятор", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "потише вентилятор", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "уменьши скорость вентилятора", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "сделай обдув поменьше", "tool": "set_climate", "args": {"fan_speed": 2}},
    {"intent": "climate.fan_speed", "text": "сдувает с сиденья", "tool": "set_climate", "args": {"fan_speed": 1}},
    {"intent": "climate.fan_direction", "text": "не дуй в лицо", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"intent": "climate.fan_direction", "text": "убери поток с лица", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"intent": "climate.fan_direction", "text": "переключи обдув с лица в ноги", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"intent": "climate.fan_direction", "text": "дует прямо в глаза", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"intent": "climate.fan_direction", "text": "перенаправь поток воздуха вниз", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"intent": "climate.fan_direction", "text": "ноги мерзнут", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"intent": "climate.fan_direction", "text": "лобовое запотело", "tool": "set_climate", "args": {"fan_dir": "defrost"}},
    {"intent": "climate.front_defrost", "text": "запотело лобовое стекло", "tool": "set_climate", "args": {"front_defrost": "on"}},
    {"intent": "climate.front_defrost", "text": "стекла потеют", "tool": "set_climate", "args": {"front_defrost": "on"}},
    # Cold / cool / warm / stuffy -> set_climate temp_delta (or heating WITH explicit seat!)
    {"intent": "climate.temperature_delta", "text": "прохладно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "мне прохладно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "что-то прохладно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "стало прохладно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "в салоне прохладно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "свежо стало", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "зябко в машине", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "я замерз", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "мне холодно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "как-то холодно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"intent": "climate.temperature_delta", "text": "душно в салоне", "tool": "set_climate", "args": {"temp_delta": -2}},
    {"intent": "climate.temperature_delta", "text": "стало жарко", "tool": "set_climate", "args": {"temp_delta": -2}},
    {"intent": "climate.temperature_delta", "text": "что-то душно", "tool": "set_climate", "args": {"temp_delta": -2}},
    {"intent": "climate.temperature_delta", "text": "жарковато тут", "tool": "set_climate", "args": {"temp_delta": -2}},
    {"intent": "climate.temperature_delta", "text": "пекло в машине", "tool": "set_climate", "args": {"temp_delta": -2}},
    # Heating with explicit seat
    {"intent": "heating.seat_heat", "text": "включи подогрев водительского", "tool": "set_heating", "args": {"seat": "fl", "heat": 2}},
    {"intent": "heating.seat_heat", "text": "подогрей мое сиденье", "tool": "set_heating", "args": {"seat": "fl", "heat": 2}},
    {"intent": "heating.seat_heat", "text": "подогрей кресло водителя", "tool": "set_heating", "args": {"seat": "fl", "heat": 2}},
    {"intent": "heating.seat_heat", "text": "сиденье холодное", "tool": "set_heating", "args": {"seat": "fl", "heat": 2}},
    {"intent": "heating.seat_heat", "text": "пассажиру холодно включи подогрев", "tool": "set_heating", "args": {"seat": "fr", "heat": 2}},
    {"intent": "heating.steering_wheel", "text": "руки мерзнут", "tool": "set_heating", "args": {"steering_wheel": "on"}},
    {"intent": "heating.steering_wheel", "text": "руль ледяной", "tool": "set_heating", "args": {"steering_wheel": "on"}},
    # Navigation (NOT drive_mode!)
    {"intent": "navigate_to", "text": "домой", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"intent": "navigate_to", "text": "на работу", "tool": "navigate_to", "args": {"query": "Работа"}},
    {"intent": "navigate_to", "text": "поехали на работу", "tool": "navigate_to", "args": {"query": "Работа"}},
    {"intent": "navigate_to", "text": "вези на работу", "tool": "navigate_to", "args": {"query": "Работа"}},
    {"intent": "navigate_to", "text": "проложи маршрут домой", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"intent": "navigate_to", "text": "хочу домой", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"intent": "navigate_to", "text": "пора домой", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"intent": "navigate_to", "text": "едем домой", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"intent": "navigate_to", "text": "добраться до дома", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"intent": "navigate_to", "text": "маршрут в офис", "tool": "navigate_to", "args": {"query": "Офис"}},
    {"intent": "navigate_to", "text": "поехали в аэропорт", "tool": "navigate_to", "args": {"query": "Аэропорт"}},
    # Windows (NOT open_app / NOT open_camera!)
    {"intent": "body.windows", "text": "открой окно водителя", "tool": "set_body", "args": {"target": "window_fl", "state": "open"}},
    {"intent": "body.windows", "text": "открой водительское стекло", "tool": "set_body", "args": {"target": "window_fl", "state": "open"}},
    {"intent": "body.windows", "text": "опусти окно со стороны водителя", "tool": "set_body", "args": {"target": "window_fl", "state": "open"}},
    {"intent": "body.windows", "text": "приоткрой окно водителя", "tool": "set_body", "args": {"target": "window_fl", "state": "vent"}},
    {"intent": "body.windows", "text": "закрой мое окно", "tool": "set_body", "args": {"target": "window_fl", "state": "close"}},
    {"intent": "body.windows", "text": "подними стекло водителя", "tool": "set_body", "args": {"target": "window_fl", "state": "close"}},
    {"intent": "body.windows", "text": "закрой окно пассажира", "tool": "set_body", "args": {"target": "window_fr", "state": "close"}},
    {"intent": "body.windows", "text": "открой окно пассажира", "tool": "set_body", "args": {"target": "window_fr", "state": "open"}},
    {"intent": "body.windows", "text": "опусти все стекла", "tool": "set_body", "args": {"target": "windows", "state": "open"}},
    {"intent": "body.windows", "text": "открой все стекла в машине", "tool": "set_body", "args": {"target": "windows", "state": "open"}},
    {"intent": "body.windows", "text": "подними все окна", "tool": "set_body", "args": {"target": "windows", "state": "close"}},
    {"intent": "body.windows", "text": "закрой все окна", "tool": "set_body", "args": {"target": "windows", "state": "close"}},
    {"intent": "body.windows", "text": "открой передние окна", "tool": "set_body", "args": {"target": "windows_front", "state": "open"}},
    {"intent": "body.windows", "text": "открой задние окна", "tool": "set_body", "args": {"target": "windows_rear", "state": "open"}},
    {"intent": "body.windows", "text": "проветри салон окнами", "tool": "set_body", "args": {"target": "windows", "state": "vent"}},
    {"intent": "body.windows", "text": "приоткрой все окна", "tool": "set_body", "args": {"target": "windows", "state": "vent"}},
    # Sunroof tilt vs open
    {"intent": "body.sunroof", "text": "люк на проветривание", "tool": "set_body", "args": {"target": "sunroof", "state": "tilt"}},
    {"intent": "body.sunroof", "text": "поставь люк на проветривание", "tool": "set_body", "args": {"target": "sunroof", "state": "tilt"}},
    {"intent": "body.sunroof", "text": "слегка приоткрой люк", "tool": "set_body", "args": {"target": "sunroof", "state": "tilt"}},
    {"intent": "body.sunroof", "text": "приподними люк", "tool": "set_body", "args": {"target": "sunroof", "state": "tilt"}},
    {"intent": "body.sunroof", "text": "открой люк в режим щели", "tool": "set_body", "args": {"target": "sunroof", "state": "tilt"}},
    {"intent": "body.sunroof", "text": "открой люк полностью", "tool": "set_body", "args": {"target": "sunroof", "state": "open"}},
    # Camera 360 (distinct from windscreen defrost!)
    {"intent": "camera.avm360", "text": "покажи круговую камеру", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"intent": "camera.avm360", "text": "включи обзор 360", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"intent": "camera.avm360", "text": "покажи вид сверху", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"intent": "camera.avm360", "text": "включи парковочную камеру", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"intent": "camera.avm360", "text": "покажи камеры вокруг машины", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"intent": "camera.avm360", "text": "запусти обзор вокруг", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"intent": "camera.avm360", "text": "открой панораму 360", "tool": "open_camera", "args": {"mode": "avm_360"}},
    # Audio mute / unmute / volume_delta (prevent mute<->unmute and music<->play confusion)
    {"intent": "audio.mute", "text": "выруби звук", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.mute", "text": "выключи всю музыку и звук", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.mute", "text": "заглуши звук", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.mute", "text": "сделай без звука", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.mute", "text": "полная тишина", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.mute", "text": "убери звук совсем", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.mute", "text": "поставь звук на ноль", "tool": "set_audio", "args": {"action": "mute"}},
    {"intent": "audio.unmute", "text": "верни обратно звук", "tool": "set_audio", "args": {"action": "unmute"}},
    {"intent": "audio.unmute", "text": "сними без звука", "tool": "set_audio", "args": {"action": "unmute"}},
    {"intent": "audio.unmute", "text": "размуть звук", "tool": "set_audio", "args": {"action": "unmute"}},
    {"intent": "audio.volume_delta", "text": "убавь музыку", "tool": "set_audio", "args": {"channel": "media", "delta": -3}},
    {"intent": "audio.volume_delta", "text": "сделай тише музыку", "tool": "set_audio", "args": {"channel": "media", "delta": -3}},
    {"intent": "audio.volume_delta", "text": "музыку потише", "tool": "set_audio", "args": {"channel": "media", "delta": -3}},
    {"intent": "audio.volume_delta", "text": "прикрути звук", "tool": "set_audio", "args": {"channel": "media", "delta": -3}},
    {"intent": "audio.volume_delta", "text": "чуть тише сделай", "tool": "set_audio", "args": {"channel": "media", "delta": -3}},
    {"intent": "audio.volume_delta", "text": "прибавь музыку", "tool": "set_audio", "args": {"channel": "media", "delta": 3}},
    {"intent": "audio.volume_delta", "text": "сделай громче музыку", "tool": "set_audio", "args": {"channel": "media", "delta": 3}},
    {"intent": "audio.volume_delta", "text": "музыку погромче", "tool": "set_audio", "args": {"channel": "media", "delta": 3}},
    # Display theme (distinct from screen_off!)
    {"intent": "display.theme", "text": "переведи экран в темный режим", "tool": "set_display", "args": {"theme": "dark"}},
    {"intent": "display.theme", "text": "включи ночную тему", "tool": "set_display", "args": {"theme": "dark"}},
    {"intent": "display.theme", "text": "включи темный режим", "tool": "set_display", "args": {"theme": "dark"}},
    {"intent": "display.theme", "text": "поставь ночной режим экрана", "tool": "set_display", "args": {"theme": "dark"}},
    {"intent": "display.theme", "text": "темную тему включи", "tool": "set_display", "args": {"theme": "dark"}},
    {"intent": "display.theme", "text": "включи дневную тему", "tool": "set_display", "args": {"theme": "light"}},
    {"intent": "display.theme", "text": "включи светлый режим", "tool": "set_display", "args": {"theme": "light"}},
    {"intent": "display.theme", "text": "сделай экран светлым", "tool": "set_display", "args": {"theme": "light"}},
    # App aliases / ASR variants (distinct from ADAS!)
    {"intent": "open_app", "text": "открой два гис", "tool": "open_app", "args": {"query": "2ГИС"}},
    {"intent": "open_app", "text": "включи дубльгис", "tool": "open_app", "args": {"query": "2ГИС"}},
    {"intent": "open_app", "text": "запусти 2gis", "tool": "open_app", "args": {"query": "2ГИС"}},
    {"intent": "open_app", "text": "открой яндекс карты", "tool": "open_app", "args": {"query": "Яндекс Карты"}},
    {"intent": "open_app", "text": "запусти яндекс музыку", "tool": "open_app", "args": {"query": "Яндекс Музыка"}},
    {"intent": "open_app", "text": "открой ютуб", "tool": "open_app", "args": {"query": "YouTube"}},
    {"intent": "open_app", "text": "запусти телеграм", "tool": "open_app", "args": {"query": "Telegram"}},
    {"intent": "open_app", "text": "открой настройки", "tool": "open_app", "args": {"query": "Настройки"}},
    # Out-of-domain / smalltalk / cloud guards so model never fires dangerous car commands
    {"intent": "delegate_to_cloud", "text": "какая завтра погода", "tool": "delegate_to_cloud", "args": {"query": "какая завтра погода"}},
    {"intent": "delegate_to_cloud", "text": "что нового в мире", "tool": "delegate_to_cloud", "args": {"query": "что нового в мире"}},
    {"intent": "delegate_to_cloud", "text": "сколько ехать по пробкам", "tool": "delegate_to_cloud", "args": {"query": "сколько ехать по пробкам"}},
    {"intent": "delegate_to_cloud", "text": "какой курс доллара", "tool": "delegate_to_cloud", "args": {"query": "какой курс доллара"}},
    {"intent": "delegate_to_cloud", "text": "найди ближайшую заправку", "tool": "delegate_to_cloud", "args": {"query": "найди ближайшую заправку"}},
    {"intent": "delegate_to_cloud", "text": "расскажи анекдот", "tool": "delegate_to_cloud", "args": {"query": "расскажи анекдот"}},
    {"intent": "reply_only", "text": "спасибо", "tool": "reply_only", "args": {}, "reply": "Пожалуйста!"},
    {"intent": "reply_only", "text": "молодец", "tool": "reply_only", "args": {}, "reply": "Рад помочь!"},
    {"intent": "reply_only", "text": "ты здесь", "tool": "reply_only", "args": {}, "reply": "Да, слушаю."},
    {"intent": "reply_only", "text": "как дела", "tool": "reply_only", "args": {}, "reply": "Всё отлично, готов к командам."},
    {"intent": "reply_only", "text": "кто ты", "tool": "reply_only", "args": {}, "reply": "Я голосовой ассистент Jetour Dashing."},
    {"intent": "reply_only", "text": "что ты умеешь", "tool": "reply_only", "args": {}, "reply": "Управляю климатом, окнами, звуком, камерами и приложениями."},
    {"intent": "reply_only", "text": "отмена", "tool": "reply_only", "args": {}, "reply": "Отменено."},
    {"intent": "reply_only", "text": "ничего не надо", "tool": "reply_only", "args": {}, "reply": "Хорошо."},
]

# Holdout evaluation set: real GU logs + fresh colloquial phrasings.
# These exact texts are excluded from train/valid to give an honest signal.
LIVE_EVAL_EXAMPLES: list[dict[str, Any]] = [
    {"text": "громкость 5", "tool": "set_audio", "args": {"channel": "media", "volume": 5}},
    {"text": "запусти Яндекс навигатор", "tool": "open_app", "args": {"query": "Яндекс Навигатор"}},
    {"text": "открой окно водитель", "tool": "set_body", "args": {"target": "window_fl", "state": "open"}},
    {"text": "сильно дует в лицо", "tool": "set_climate", "args": {"fan_dir": "foot"}},
    {"text": "чтото стало прохладно", "tool": "set_climate", "args": {"temp_delta": 2}},
    {"text": "поехали домой", "tool": "navigate_to", "args": {"query": "Дом"}},
    {"text": "сделай потише музыку", "tool": "set_audio", "args": {"channel": "media", "delta": -3}},
    {"text": "выруби звук полностью", "tool": "set_audio", "args": {"action": "mute"}},
    {"text": "включи круговой обзор", "tool": "open_camera", "args": {"mode": "avm_360"}},
    {"text": "приоткрой люк", "tool": "set_body", "args": {"target": "sunroof", "state": "tilt"}},
    {"text": "закрой шторку люка", "tool": "set_body", "args": {"target": "sunshade", "state": "close"}},
    {"text": "открой все окна", "tool": "set_body", "args": {"target": "windows", "state": "open"}},
    {"text": "поставь двадцать два градуса водителю", "tool": "set_climate", "args": {"driver_temp": 22}},
    {"text": "мне жарко убавь температуру", "tool": "set_climate", "args": {"temp_delta": -2}},
    {"text": "включи подогрев руля", "tool": "set_heating", "args": {"steering_wheel": "on"}},
    {"text": "обогрев водительского кресла на двоечку", "tool": "set_heating", "args": {"seat": "fl", "heat": 2}},
    {"text": "переключи в режим спорт", "tool": "set_drive_mode", "args": {"mode": "sport"}},
    {"text": "сделай экран темным", "tool": "set_display", "args": {"theme": "dark"}},
    {"text": "запусти два гис", "tool": "open_app", "args": {"query": "2ГИС"}},
    {"text": "маршрут на работу", "tool": "navigate_to", "args": {"query": "Работа"}},
    {"text": "позвони жене", "tool": "call_contact", "args": {"query": "Жена"}},
    {"text": "какая погода в Москве", "tool": "delegate_to_cloud", "args": {"query": "какая погода в Москве"}},
    {"text": "привет помощник", "tool": "reply_only", "args": {}},
    {"text": "сложи зеркала", "tool": "set_body", "args": {"target": "mirrors", "state": "fold"}},
]


def normalize_key(text: str) -> str:
    return re.sub(r"\s+", " ", text.lower().replace("ё", "е").replace("-", " ")).strip()


def make_asr_variant(text: str, rng: random.Random) -> str | None:
    variant = text.lower()
    changed = False
    if "что-то" in variant and rng.random() < 0.7:
        variant = variant.replace("что-то", "чтото")
        changed = True
    if "как-то" in variant and rng.random() < 0.6:
        variant = variant.replace("как-то", "както")
        changed = True
    if "ё" in variant and rng.random() < 0.7:
        variant = variant.replace("ё", "е")
        changed = True
    if "," in variant and rng.random() < 0.8:
        variant = variant.replace(",", "")
        changed = True
    variant = re.sub(r"\s+", " ", variant).strip()
    return variant if changed and variant != text else None


def format_qwen3_sample(system_prompt: str, user_text: str, assistant_json: str) -> dict[str, str]:
    prompt = (
        f"<|im_start|>system\n{system_prompt}<|im_end|>\n"
        f"<|im_start|>user\n{user_text}<|im_end|>\n"
        f"<|im_start|>assistant\n<think>\n\n</think>\n\n"
    )
    completion = f"{assistant_json}<|im_end|>\n"
    return {"prompt": prompt, "completion": completion}


def build_output_json(tool: str, args: dict[str, Any], reply: str, keep_reply: bool) -> str:
    final_reply = reply if (keep_reply or tool == "reply_only") else ""
    payload = {"tool": tool, "args": args, "reply": final_reply}
    return json.dumps(payload, ensure_ascii=False, separators=(",", ":"))


def main() -> None:
    parser = argparse.ArgumentParser(description="Prepare balanced SFT JSONL files for mlx_lm.lora")
    parser.add_argument("--dataset", type=Path, default=DEFAULT_DATASET)
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--max-per-intent", type=int, default=180)
    parser.add_argument("--min-per-intent", type=int, default=45)
    parser.add_argument("--val-ratio", type=float, default=0.08)
    parser.add_argument("--keep-reply", action="store_true", help="Keep Russian reply strings for tool calls")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    rng = random.Random(args.seed)
    holdout_keys = {normalize_key(x["text"]) for x in LIVE_EVAL_EXAMPLES}

    by_intent: dict[str, list[dict[str, Any]]] = defaultdict(list)
    skipped_holdout = 0

    with args.dataset.open("r", encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            row = json.loads(line)
            if normalize_key(row["text"]) in holdout_keys:
                skipped_holdout += 1
                continue
            by_intent[row["intent"]].append(row)

    for extra in EXTRA_TRAIN_EXAMPLES:
        if normalize_key(extra["text"]) in holdout_keys:
            continue
        by_intent[extra["intent"]].append(
            {
                "intent": extra["intent"],
                "style": "extra",
                "text": extra["text"],
                "output": {
                    "tool": extra["tool"],
                    "args": extra["args"],
                    "reply": extra.get("reply", ""),
                },
            }
        )

    balanced_rows: list[dict[str, Any]] = []
    intent_counts: dict[str, int] = {}

    for intent, rows in sorted(by_intent.items()):
        # Keep all curated extra examples, then round-robin across styles so direct
        # imperative commands and colloquial/indirect phrasings are all represented.
        extras = [r for r in rows if r.get("style") == "extra"]
        rng.shuffle(extras)

        buckets: dict[str, list[dict[str, Any]]] = defaultdict(list)
        for r in rows:
            if r.get("style") != "extra":
                buckets[r.get("style", "other")].append(r)
        for bucket in buckets.values():
            rng.shuffle(bucket)

        selected: list[dict[str, Any]] = list(extras)
        cap = max(args.max_per_intent, len(extras))
        ordered_styles = sorted(buckets.keys(), key=lambda s: STYLE_PRIORITY.get(s, 9))
        idx = 0
        while len(selected) < cap:
            added = False
            for style_name in ordered_styles:
                bucket = buckets[style_name]
                if idx < len(bucket):
                    selected.append(bucket[idx])
                    added = True
                    if len(selected) >= cap:
                        break
            if not added:
                break
            idx += 1

        # Inject light ASR variants (no commas / hyphens / yo->e) for robustness.
        asr_extras: list[dict[str, Any]] = []
        for r in selected:
            if len(asr_extras) >= max(4, len(selected) // 6):
                break
            variant = make_asr_variant(r["text"], rng)
            if variant and normalize_key(variant) not in holdout_keys:
                cloned = dict(r)
                cloned["text"] = variant
                asr_extras.append(cloned)
        selected.extend(asr_extras)

        # Upsample very small intents so they aren't drowned out by climate/heating/audio.
        while len(selected) < args.min_per_intent and rows:
            selected.append(rng.choice(rows))

        balanced_rows.extend(selected)
        intent_counts[intent] = len(selected)

    rng.shuffle(balanced_rows)
    val_count = max(120, int(len(balanced_rows) * args.val_ratio))
    valid_rows = balanced_rows[:val_count]
    train_rows = balanced_rows[val_count:]

    args.out_dir.mkdir(parents=True, exist_ok=True)
    (args.out_dir / "system_prompt.txt").write_text(COMPACT_SYSTEM_PROMPT, encoding="utf-8")

    def write_mlx_jsonl(path: Path, rows: list[dict[str, Any]]) -> None:
        with path.open("w", encoding="utf-8") as fh:
            for r in rows:
                out = r["output"]
                assistant_json = build_output_json(
                    tool=out["tool"],
                    args=out["args"],
                    reply=out.get("reply", ""),
                    keep_reply=args.keep_reply,
                )
                sample = format_qwen3_sample(COMPACT_SYSTEM_PROMPT, r["text"], assistant_json)
                fh.write(json.dumps(sample, ensure_ascii=False) + "\n")

    write_mlx_jsonl(args.out_dir / "train.jsonl", train_rows)
    write_mlx_jsonl(args.out_dir / "valid.jsonl", valid_rows)

    with (args.out_dir / "eval_live.jsonl").open("w", encoding="utf-8") as fh:
        for ex in LIVE_EVAL_EXAMPLES:
            fh.write(json.dumps(ex, ensure_ascii=False) + "\n")

    stats = {
        "train_rows": len(train_rows),
        "valid_rows": len(valid_rows),
        "live_eval_rows": len(LIVE_EVAL_EXAMPLES),
        "skipped_holdout_matches": skipped_holdout,
        "keep_reply": args.keep_reply,
        "intents": len(intent_counts),
        "system_prompt_chars": len(COMPACT_SYSTEM_PROMPT),
        "by_intent": intent_counts,
    }
    (args.out_dir / "stats.json").write_text(
        json.dumps(stats, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )

    print(
        f"Prepared SFT data in {args.out_dir}: "
        f"train={len(train_rows)}, valid={len(valid_rows)}, eval_live={len(LIVE_EVAL_EXAMPLES)}, "
        f"intents={len(intent_counts)}, skipped_holdout={skipped_holdout}, keep_reply={args.keep_reply}"
    )


if __name__ == "__main__":
    main()
