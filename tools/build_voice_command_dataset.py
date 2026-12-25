#!/usr/bin/env python3
"""Сборка и проверка русскоязычного датасета голосовых команд TBox Launcher.

Источник контракта — AssistantLlmEngine.SYSTEM_PROMPT, TOOL_CALL_GBNF и
AssistantTools.execute в launcher/src/main/java/vad/dashing/tbox/assistant.
Скрипт не обращается к Android и не меняет код ассистента: он только пишет
учебные материалы в docs/voice_commands.

Запуск:
    python3 tools/build_voice_command_dataset.py
    python3 tools/build_voice_command_dataset.py --check
"""

from __future__ import annotations

import argparse
import collections
import json
import re
import sys
from pathlib import Path
from typing import Any, Iterable


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_OUT = ROOT / "docs" / "voice_commands"
DATE = "2026-12-24"

CATEGORIES = [
    ("climate", "Климат"),
    ("seats", "Обогрев и вентиляция"),
    ("drive_mode", "Режимы движения"),
    ("adas", "Ассистенты водителя"),
    ("body", "Кузов, окна, люк и зеркала"),
    ("audio", "Медиа и громкость"),
    ("display", "Экран и тема"),
    ("camera", "Камеры 360"),
    ("apps", "Приложения"),
    ("navigation", "Навигация по сохранённым адресам"),
    ("phone", "Звонки по сохранённым контактам"),
    ("fallback", "Вне домена автомобиля"),
]
CATEGORY_TITLES = dict(CATEGORIES)

SAFETY_LEVELS = {
    "speed_max_2_kmh": "Выполнять только при скорости не выше 2 км/ч; иначе AssistantTools вернёт Blocked.",
    "gear_p": "Для багажника дополнительно требуется положение КПП P (если включена настройка trunkRequirePark).",
}


def _args(**kwargs: Any) -> dict[str, Any]:
    return kwargs


# Метакaталог. В args_schema — только те аргументы, которые реально читает
# AssistantTools.execute для соответствующего инструмента.
INTENT_DEFS: list[dict[str, Any]] = [
    # --- Климат ---
    {
        "id": "climate.power",
        "category": "climate",
        "title": "Питание климата",
        "tool": "set_climate",
        "args_schema": {"power": "on|off|toggle"},
        "effect": "Включает, выключает или переключает климатическую систему (HVAC_POWER).",
    },
    {
        "id": "climate.air_conditioning",
        "category": "climate",
        "title": "Кондиционер",
        "tool": "set_climate",
        "args_schema": {"ac": "on|off|toggle"},
        "effect": "Включает, выключает или переключает кондиционер. В текущей реализации ac пишет тот же HVAC_POWER, что и power.",
        "notes": "В AssistantTools.executeClimate ac и power используют один и тот же HVAC_POWER.",
    },
    {
        "id": "climate.auto",
        "category": "climate",
        "title": "Авторежим климата",
        "tool": "set_climate",
        "args_schema": {"auto": "on|off|toggle"},
        "effect": "Включает, выключает или переключает автоматический режим климата (HVAC_AUTO_STATE).",
    },
    {
        "id": "climate.sync",
        "category": "climate",
        "title": "Синхронизация климата",
        "tool": "set_climate",
        "args_schema": {"sync": "on|off|toggle"},
        "effect": "Включает, выключает или переключает синхронизацию температурных зон (HVAC_SYNC_SWITCH).",
    },
    {
        "id": "climate.recirculation",
        "category": "climate",
        "title": "Рециркуляция воздуха",
        "tool": "set_climate",
        "args_schema": {"recirc": "on|off|toggle"},
        "effect": "Включает, выключает или переключает рециркуляцию воздуха (HVAC_AIR_RECIRCULATION).",
    },
    {
        "id": "climate.front_defrost",
        "category": "climate",
        "title": "Обдув лобового стекла",
        "tool": "set_climate",
        "args_schema": {"front_defrost": "on|off|toggle"},
        "effect": "Включает, выключает или переключает обдув лобового стекла (HVAC_DEFROSTER_SWITCH).",
        "notes": "В текущем коде front_defrost и rear_defrost пишут один и тот же HVAC_DEFROSTER_SWITCH.",
    },
    {
        "id": "climate.rear_defrost",
        "category": "climate",
        "title": "Обогрев заднего стекла",
        "tool": "set_climate",
        "args_schema": {"rear_defrost": "on|off|toggle"},
        "effect": "Включает, выключает или переключает обогрев заднего стекла (HVAC_DEFROSTER_SWITCH).",
        "notes": "В текущем коде front_defrost и rear_defrost пишут один и тот же HVAC_DEFROSTER_SWITCH.",
    },
    {
        "id": "climate.windscreen_heat",
        "category": "climate",
        "title": "Обогрев лобового стекла",
        "tool": "set_climate",
        "args_schema": {"windscreen_heat": "on|off|toggle"},
        "effect": "Включает, выключает или переключает электрообогрев лобового стекла (FRONT_WINDSCREEN_HEAT_SWITCH).",
    },
    {
        "id": "climate.pm25",
        "category": "climate",
        "title": "Мониторинг PM2.5",
        "tool": "set_climate",
        "args_schema": {"pm25": "on|off|toggle"},
        "effect": "Включает, выключает или переключает мониторинг качества воздуха PM2.5 (HVAC_PM25_MONITORING).",
    },
    {
        "id": "climate.driver_temperature",
        "category": "climate",
        "title": "Температура водителя",
        "tool": "set_climate",
        "args_schema": {"driver_temp": "16..30, шаг 0.5"},
        "effect": "Задаёт температуру зоны водителя. Значение округляется до 0.5 и ограничивается диапазоном 16–30 °C.",
    },
    {
        "id": "climate.passenger_temperature",
        "category": "climate",
        "title": "Температура пассажира",
        "tool": "set_climate",
        "args_schema": {"pass_temp": "16..30, шаг 0.5"},
        "effect": "Задаёт температуру зоны переднего пассажира. Значение округляется до 0.5 и ограничивается диапазоном 16–30 °C.",
    },
    {
        "id": "climate.temperature_delta",
        "category": "climate",
        "title": "Изменение температуры на шаг",
        "tool": "set_climate",
        "args_schema": {"temp_delta": "−5..5, без нуля"},
        "notes": "Положительный temp_delta = теплее, отрицательный = холоднее. Без явного числа «теплее»/«холоднее» — +2/−2.",
        "effect": "Прибавляет temp_delta к текущей температуре водителя (HVAC_TEMPERATURE). Без явного числа «теплее»/«холоднее» трактуются как +2/−2.",
    },
    {
        "id": "climate.fan_speed",
        "category": "climate",
        "title": "Скорость обдува",
        "tool": "set_climate",
        "args_schema": {"fan_speed": "1..8"},
        "effect": "Задаёт скорость вентилятора климата (HVAC_FAN_SPEED).",
    },
    {
        "id": "climate.fan_direction",
        "category": "climate",
        "title": "Направление обдува",
        "tool": "set_climate",
        "args_schema": {
            "fan_dir": "face|foot|face_foot|defrost|defrost_foot"
        },
        "effect": "Задаёт направление потока воздуха (HVAC_FAN_DIRECTION): в лицо, в ноги, лицо+ноги, на стекло, стекло+ноги.",
    },
    {
        "id": "climate.combined",
        "category": "climate",
        "title": "Несколько параметров климата одним запросом",
        "tool": "set_climate",
        "args_schema": "комбинация допустимых аргументов set_climate",
        "effect": "Один вызов set_climate с несколькими аргументами (например, power, driver_temp, fan_speed).",
        "notes": "Схема допускает несколько аргументов одного инструмента, но не два разных инструмента в одном JSON.",
    },
    # --- Сиденья и руль ---
    {
        "id": "heating.steering_wheel",
        "category": "seats",
        "title": "Обогрев руля",
        "tool": "set_heating",
        "args_schema": {"steering_wheel": "on|off|toggle"},
        "effect": "Включает, выключает или переключает обогрев рулевого колеса (STEERING_WHEEL_HEAT_SWITCH).",
    },
    {
        "id": "heating.seat_heat",
        "category": "seats",
        "title": "Обогрев сидений",
        "tool": "set_heating",
        "args_schema": {"seat": "fl|fr|rl|rr|front|all", "heat": "0..3"},
        "effect": "Задаёт обогрев выбранного сиденья: 0 — выключить, 1–3 — ступени. seat=front — оба передних, seat=all — все четыре.",
        "notes": "Задние сиденья поддерживают только обогрев, без вентиляции.",
    },
    {
        "id": "heating.seat_ventilation",
        "category": "seats",
        "title": "Вентиляция сидений",
        "tool": "set_heating",
        "args_schema": {"seat": "fl|fr|front", "vent": "0..3"},
        "effect": "Задаёт вентиляцию переднего сиденья: 0 — выключить, 1–3 — ступени. seat=front — оба передних.",
        "notes": "Для задних сидений вентиляция недоступна: код молча пропускает vent-значения.",
    },
    {
        "id": "heating.combined",
        "category": "seats",
        "title": "Руль и сиденье одним запросом",
        "tool": "set_heating",
        "args_schema": "steering_wheel + seat + heat",
        "effect": "Один вызов set_heating одновременно управляет обогревом руля и сиденья.",
    },
    # --- Режимы движения ---
    {
        "id": "drive_mode.set",
        "category": "drive_mode",
        "title": "Режим движения",
        "tool": "set_drive_mode",
        "args_schema": {"mode": "eco|normal|sport|snow|mud|sand|smart"},
        "effect": "Переключает режим движения (VEHICLE_DRIVEMODE и, для не-МКПП, VEHICLE_DRIVEMODE_6DCT_WET).",
    },
    # --- ADAS ---
    {
        "id": "adas.parking_radar",
        "category": "adas",
        "title": "Парктроники",
        "tool": "set_adas",
        "args_schema": {"target": "parking_radar", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает парковочный радар (PARKING_RADAR_SWITCH).",
    },
    {
        "id": "adas.avh",
        "category": "adas",
        "title": "Auto Hold (AVH)",
        "tool": "set_adas",
        "args_schema": {"target": "avh", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает автоудержание (AVH_SWITCH).",
    },
    {
        "id": "adas.hdc",
        "category": "adas",
        "title": "Помощь при спуске (HDC)",
        "tool": "set_adas",
        "args_schema": {"target": "hdc", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает помощь при спуске (HDC_SWITCH).",
    },
    {
        "id": "adas.esc_off",
        "category": "adas",
        "title": "ESC OFF (система стабилизации)",
        "tool": "set_adas",
        "args_schema": {"target": "esc_off", "state": "on|off|toggle"},
        "effect": "state=on включает переключатель ESC OFF, то есть отключает стабилизацию; state=off возвращает её.",
        "notes": "Важно: state относится к переключателю ESC_OFF_SWITCH, а не к самой стабилизации. Фразы «отключи ESP» → state=on, «включи ESP» → state=off.",
    },
    {
        "id": "adas.fcw",
        "category": "adas",
        "title": "Предупреждение о столкновении (FCW)",
        "tool": "set_adas",
        "args_schema": {"target": "fcw", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает предупреждение о фронтальном столкновении (FCW_SWITCH).",
    },
    {
        "id": "adas.bsd",
        "category": "adas",
        "title": "Контроль слепых зон (BSD)",
        "tool": "set_adas",
        "args_schema": {"target": "bsd", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает контроль слепых зон (BSD_SWITCH).",
    },
    {
        "id": "adas.dow",
        "category": "adas",
        "title": "Предупреждение при открытии дверей (DOW)",
        "tool": "set_adas",
        "args_schema": {"target": "dow", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает предупреждение об опасности при открытии дверей (DOW_SWITCH).",
    },
    {
        "id": "adas.ldw",
        "category": "adas",
        "title": "Предупреждение о сходе с полосы (LDW)",
        "tool": "set_adas",
        "args_schema": {"target": "ldw", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает предупреждение о выезде из полосы (LDW_SWITCH).",
    },
    {
        "id": "adas.lka",
        "category": "adas",
        "title": "Удержание в полосе (LKA/LAS)",
        "tool": "set_adas",
        "args_schema": {"target": "lka", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает удержание в полосе (LAS_MODE_SELECTION). target=las — допустимый синоним lka.",
    },
    {
        "id": "adas.hma",
        "category": "adas",
        "title": "Автоматический дальний свет (HMA)",
        "tool": "set_adas",
        "args_schema": {"target": "hma", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает автоматическое переключение дальнего света (HMA_SWITCH).",
    },
    # --- Кузов ---
    {
        "id": "body.windows",
        "category": "body",
        "title": "Стёкла дверей",
        "tool": "set_body",
        "args_schema": {
            "target": "window_fl|window_fr|window_rl|window_rr|windows|windows_front|windows_rear",
            "state": "open|close|vent",
            "percent": "0..100 в контракте; в датасете только достижимые 20|80|100",
        },
        "effect": "Открывает, закрывает или приоткрывает выбранные стёкла. Без percent open/close/vent используют штатные ступени; percent задаёт положение в процентах.",
        "notes": "На Android 9 окна сводятся к шагам 0/20/80/100%, поэтому в датасете для окон только percent 20/80/100 (и close без percent для 0). На Android 10 при state=open/vent/close состояние имеет приоритет и percent не учитывается; в датасете percent-строки всегда state=open, поэтому на A10 они откроют окно полностью. Проверяйте на своём ГУ.",
    },
    {
        "id": "body.sunroof",
        "category": "body",
        "title": "Люк",
        "tool": "set_body",
        "args_schema": {
            "target": "sunroof",
            "state": "open|close|tilt",
            "percent": "0..100, необязательно",
        },
        "effect": "Открывает, закрывает, наклоняет люк или задаёт положение в процентах (SUNROOF_CONTROL).",
    },
    {
        "id": "body.sunshade",
        "category": "body",
        "title": "Шторка люка",
        "tool": "set_body",
        "args_schema": {
            "target": "sunshade",
            "state": "open|close|vent",
            "percent": "0..100, необязательно",
        },
        "effect": "Открывает, закрывает или приоткрывает шторку люка; percent задаёт положение (SUNSHADE_POS).",
    },
    {
        "id": "body.mirrors",
        "category": "body",
        "title": "Складывание зеркал",
        "tool": "set_body",
        "args_schema": {"target": "mirrors", "state": "fold|unfold|toggle"},
        "effect": "Складывает, раскладывает или переключает боковые зеркала (MIRROR_FOLD_SWITCH).",
    },
    {
        "id": "body.trunk",
        "category": "body",
        "title": "Багажник",
        "tool": "set_body",
        "args_schema": {"target": "trunk", "state": "open_close|pause"},
        "effect": "open_close запускает открытие/закрытие электробагажника (одна команда-переключатель), pause останавливает движение.",
        "safety": ["speed_max_2_kmh", "gear_p"],
        "notes": "Команда open_close не различает открытие и закрытие. При скорости >2 км/ч или КПП не в P AssistantTools вернёт Blocked.",
    },
    {
        "id": "body.rear_fog",
        "category": "body",
        "title": "Задняя противотуманная фара",
        "tool": "set_body",
        "args_schema": {"target": "rear_fog", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает заднюю ПТФ (REAR_FOG_LIGHT).",
    },
    {
        "id": "body.wireless_charging",
        "category": "body",
        "title": "Беспроводная зарядка",
        "tool": "set_body",
        "args_schema": {"target": "wireless_charging", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает беспроводную зарядку (CHG_WIRELESS_SWITCH).",
    },
    {
        "id": "body.door_autolock",
        "category": "body",
        "title": "Автоблокировка дверей",
        "tool": "set_body",
        "args_schema": {"target": "door_autolock", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает автоматическую блокировку дверей (DOOR_AUTO_LOCK).",
    },
    {
        "id": "body.car_wash_mode",
        "category": "body",
        "title": "Режим мойки",
        "tool": "set_body",
        "args_schema": {"target": "car_wash_mode", "state": "on|off|toggle"},
        "effect": "Включает, выключает или переключает режим мойки (VEHICLE_VEHWASH_MODESET).",
        "safety": ["speed_max_2_kmh"],
        "notes": "При скорости >2 км/ч AssistantTools вернёт Blocked.",
    },
    # --- Аудио ---
    {
        "id": "audio.mute",
        "category": "audio",
        "title": "Отключить звук",
        "tool": "set_audio",
        "args_schema": {"action": "mute"},
        "effect": "Отключает звук медиа-потока (AudioManager.ADJUST_MUTE для STREAM_MUSIC).",
    },
    {
        "id": "audio.unmute",
        "category": "audio",
        "title": "Вернуть звук",
        "tool": "set_audio",
        "args_schema": {"action": "unmute"},
        "effect": "Снимает mute с медиа-потока (AudioManager.ADJUST_UNMUTE для STREAM_MUSIC).",
    },
    {
        "id": "audio.playback",
        "category": "audio",
        "title": "Управление воспроизведением",
        "tool": "set_audio",
        "args_schema": {"action": "play|pause|next|prev"},
        "effect": "play/pause вызывают playPause активного плеера, next/prev переключают трек (SharedMediaControlService).",
        "notes": "В текущем AssistantTools.action play и pause оба вызывают playPause (toggle). См. раздел «Известные оговорки» в README.",
    },
    {
        "id": "audio.volume_set",
        "category": "audio",
        "title": "Громкость канала",
        "tool": "set_audio",
        "args_schema": {
            "channel": "media|navi|phone|voice",
            "volume": "media 0..30; phone 1..30; navi 0..10; voice 2..10",
        },
        "effect": "Устанавливает абсолютную громкость выбранного канала (PlatformAudioRepository.setChannelVolume).",
        "notes": "SYSTEM_PROMPT называет общий диапазон 0..30, но PlatformVolumeChannel имеет свои границы; датасет использует реальные границы канала.",
    },
    {
        "id": "audio.volume_delta",
        "category": "audio",
        "title": "Громкость канала на шаг",
        "tool": "set_audio",
        "args_schema": {"channel": "media|navi|phone|voice", "delta": "-10..10, не 0"},
        "effect": "Прибавляет delta к текущей громкости канала; результат ограничивается границами канала.",
        "notes": "Без названного канала используется media. Без явного числа «громче»/«тише» датасет использует +3/−3, как быстрый роутер.",
    },
    # --- Дисплей ---
    {
        "id": "display.brightness_set",
        "category": "display",
        "title": "Яркость экрана",
        "tool": "set_display",
        "args_schema": {"brightness": "1..10"},
        "effect": "Устанавливает яркость интерфейса ГУ (HeadUnitBrightnessRepository.writeBrightnessUiLevel).",
    },
    {
        "id": "display.brightness_delta",
        "category": "display",
        "title": "Яркость экрана на шаг",
        "tool": "set_display",
        "args_schema": {"delta": "-5..5, не 0"},
        "effect": "Изменяет яркость на delta; итог ограничивается диапазоном 1..10.",
    },
    {
        "id": "display.theme",
        "category": "display",
        "title": "Тема оформления",
        "tool": "set_display",
        "args_schema": {"theme": "light|dark|toggle"},
        "effect": "Переключает светлую/тёмную тему лаунчера (LauncherThemeState.setDarkTheme).",
    },
    {
        "id": "display.screen_off",
        "category": "display",
        "title": "Выключить экран",
        "tool": "set_display",
        "args_schema": {"screen_off": "true"},
        "effect": "Открывает LauncherScreenOffActivity — экран ГУ гаснет; обратное включение этим инструментом не предусмотрено.",
    },
    {
        "id": "display.combined",
        "category": "display",
        "title": "Яркость и тема одним запросом",
        "tool": "set_display",
        "args_schema": "brightness/delta + theme",
        "effect": "Один вызов set_display с несколькими аргументами.",
    },
    # --- Камера ---
    {
        "id": "camera.avm360",
        "category": "camera",
        "title": "Камеры кругового обзора",
        "tool": "open_camera",
        "args_schema": {"mode": "avm_360|toggle"},
        "effect": "Открывает штатное приложение камер 360 (com.mengbo.avm) в рабочей области лаунчера. mode в текущем коде не влияет на запуск.",
    },
    # --- Приложения ---
    {
        "id": "open_app",
        "category": "apps",
        "title": "Открыть приложение",
        "tool": "open_app",
        "args_schema": {"query": "название установленного приложения или известный алиас"},
        "effect": "Находит установленное приложение через AssistantAppMatcher и открывает его в лаунчере. query лучше приводить к именительному падежу названия.",
        "notes": "Работает только для установленных launchable-приложений. Неизвестное имя вернёт «Приложение … не найдено».",
    },
    # --- Навигация и звонки ---
    {
        "id": "navigate_to",
        "category": "navigation",
        "title": "Маршрут к сохранённому адресу",
        "tool": "navigate_to",
        "args_schema": {"query": "название сохранённого пункта назначения"},
        "effect": "Ищет точное или частичное совпадение среди сохранённых пунктов назначения и открывает маршрут.",
        "notes": "Произвольный адрес или POI не поддерживаются этим инструментом. В датасете использованы примеры названий «Дом», «Работа» и т. п.; замените их на реальные пресеты.",
    },
    {
        "id": "call_contact",
        "category": "phone",
        "title": "Звонок сохранённому контакту",
        "tool": "call_contact",
        "args_schema": {"query": "имя сохранённого контакта"},
        "effect": "Ищет контакт среди сохранённых телефонных пресетов и запускает набор номера.",
        "notes": "Телефонная книга и произвольные номера не поддерживаются. Примеры имён в датасете — «Мама», «Папа» и т. п.; замените на реальные пресеты.",
    },
    # --- Вне домена ---
    {
        "id": "reply_only",
        "category": "fallback",
        "title": "Короткий ответ без действия",
        "tool": "reply_only",
        "args_schema": {},
        "effect": "Ничего не меняет в автомобиле; возвращает короткую реплику.",
    },
    {
        "id": "delegate_to_cloud",
        "category": "fallback",
        "title": "Передать вопрос в облако",
        "tool": "delegate_to_cloud",
        "args_schema": {"query": "вопрос не про автомобиль"},
        "effect": "Возвращает CloudDelegation; в текущей сборке облачный fallback не настроен (UnconfiguredAssistantCloudFallback).",
        "notes": "Инструмент есть в схеме, но облачный ответ зависит от будущей реализации AssistantCloudFallback.",
    },
]

INTENTS = {item["id"]: item for item in INTENT_DEFS}
assert len(INTENTS) == len(INTENT_DEFS), "Дубликаты id в INTENT_DEFS"


# ---------------------------------------------------------------------------
# Сборка строк
# ---------------------------------------------------------------------------

ROWS: list[dict[str, Any]] = []
_BY_TEXT: dict[str, int] = {}
_BY_NORM: dict[str, list[int]] = collections.defaultdict(list)
CONFLICTS: list[str] = []
_COUNTER: collections.Counter[str] = collections.Counter()


def norm_text(text: str) -> str:
    text = re.sub(r"\s+", " ", text).strip()
    return text


def conflict_key(text: str) -> str:
    return norm_text(text).lower().replace("ё", "е")


def add(
    intent_id: str,
    text: str,
    args: dict[str, Any],
    reply: str,
    style: str = "imperative",
    *,
    allow_duplicate_text: bool = False,
) -> None:
    """Добавить учебную пару «фраза → JSON-вызов».

    Одинаковый текст с тем же выходом дедуплицируется. Одинаковый текст с
    другим выходом — ошибка покрытия (его нельзя однозначно разметить).
    """
    if intent_id not in INTENTS:
        raise KeyError(f"Неизвестный intent: {intent_id}")
    text = norm_text(text)
    item = INTENTS[intent_id]
    tool = item["tool"]
    output = {"tool": tool, "args": args, "reply": reply}
    nkey = conflict_key(text)
    for idx in list(_BY_NORM.get(nkey, [])):
        prior = ROWS[idx]
        if prior["_output_key"] != json.dumps(output, ensure_ascii=False, sort_keys=True):
            CONFLICTS.append(
                f"{text!r}: {prior['intent']} {prior['output']} ↔ {intent_id} {output}"
            )
            return
    if nkey in _BY_NORM and not allow_duplicate_text:
        return
    _COUNTER[intent_id] += 1
    row_id = f"{intent_id}.{_COUNTER[intent_id]:04d}"
    guards = list(item.get("safety", []))
    row = {
        "id": row_id,
        "intent": intent_id,
        "category": item["category"],
        "text": text,
        "style": style,
        "output": output,
        "_output_key": json.dumps(output, ensure_ascii=False, sort_keys=True),
    }
    if guards:
        row["guards"] = guards
    idx = len(ROWS)
    ROWS.append(row)
    _BY_TEXT[text] = idx
    _BY_NORM[nkey].append(idx)


IMPERATIVE_WORDS = frozenset(
    """
    включи выключи отключи открой закрой поставь сделай переключи переведи
    установи направь опусти подними приоткрой проветри запусти сложи разложи
    подогрей обогрей охлади покажи погаси потуши сдвинь задвинь наклони
    оставь убери добавь раздвинь отодвинь выдвини сбавь убавь увеличь уменьши
    восстанови верни сними заглуши вызови поехали вези построй проложи отвези
    зайди набери соедини свяжи нажми поменяй смени прибавь позвони продолжи
    синхронизируй возобнови выровняй раздели разреши разъедини перекрой пусти
    дай продуй перестань разморозь понизь вруби раскрой выйди играй мотай
    выкрути останови приостанови
    """.split()
)

INFINITIVES = {
    "включи": "включить",
    "выключи": "выключить",
    "отключи": "отключить",
    "открой": "открыть",
    "закрой": "закрыть",
    "поставь": "поставить",
    "сделай": "сделать",
    "переключи": "переключить",
    "переведи": "перевести",
    "установи": "установить",
    "направь": "направить",
    "опусти": "опустить",
    "подними": "поднять",
    "приоткрой": "приоткрыть",
    "проветри": "проветрить",
    "запусти": "запустить",
    "сложи": "сложить",
    "разложи": "разложить",
    "подогрей": "подогреть",
    "обогрей": "обогреть",
    "охлади": "охладить",
    "покажи": "показать",
    "погаси": "погасить",
    "потуши": "потушить",
    "сдвинь": "сдвинуть",
    "задвинь": "задвинуть",
    "наклони": "наклонить",
    "оставь": "оставить",
    "убери": "убрать",
    "добавь": "добавить",
    "раздвинь": "раздвинуть",
    "отодвинь": "отодвинуть",
    "выдвини": "выдвинуть",
    "сбавь": "сбавить",
    "убавь": "убавить",
    "увеличь": "увеличить",
    "уменьши": "уменьшить",
    "восстанови": "восстановить",
    "верни": "вернуть",
    "сними": "снять",
    "заглуши": "заглушить",
    "вызови": "вызвать",
    "поехали": "поехать",
    "построй": "построить",
    "проложи": "проложить",
    "отвези": "отвезти",
    "зайди": "зайти",
    "набери": "набрать",
    "соедини": "соединить",
    "свяжи": "связать",
    "нажми": "нажать",
    "поменяй": "поменять",
    "смени": "сменить",
    "прибавь": "прибавить",
    "позвони": "позвонить",
    "продолжи": "продолжить",
    "синхронизируй": "синхронизировать",
    "возобнови": "возобновить",
    "выровняй": "выровнять",
    "раздели": "разделить",
    "разреши": "разрешить",
    "разъедини": "разъединить",
    "перекрой": "перекрыть",
    "пусти": "пустить",
    "дай": "дать",
    "продуй": "продуть",
    "перестань": "перестать",
    "разморозь": "разморозить",
    "понизь": "понизить",
    "вруби": "врубить",
    "раскрой": "раскрыть",
    "выйди": "выйти",
    "играй": "играть",
    "мотай": "мотать",
    "выкрути": "выкрутить",
    "останови": "остановить",
    "приостанови": "приостановить",
}


def to_infinitive(text: str) -> str | None:
    head, sep, rest = text.partition(" ")
    if not sep:
        return None
    infinitive = INFINITIVES.get(head.lower())
    if not infinitive:
        return None
    return f"{infinitive} {rest}"


def infer_style(text: str, default: str = "imperative") -> str:
    """Уточнить стиль для неразмеченных строк в add_forms.

    Это не лингвистический парсер, а маленькая эвристика, чтобы вежливые
    обёртки не добавлялись к назывным фразам вроде «температура 22» или
    «ночной режим».
    """
    if default != "imperative":
        return default
    low = text.lower().strip()
    if low.endswith("?"):
        return "request"
    if "пожалуйста" in low:
        return "polite"
    words = re.findall(r"[а-яёa-z0-9]+", low)
    if words and (words[0] in IMPERATIVE_WORDS or words[-1] in IMPERATIVE_WORDS):
        return "imperative"
    if len(words) > 1 and words[0] in ("слегка", "полностью", "сначала") and words[1] in IMPERATIVE_WORDS:
        return "imperative"
    if low.startswith(("можно ", "можешь ", "не мог")):
        return "request"
    if low.startswith(("слушай", "ну-ка", "ну ка", "давай")):
        return "colloquial"
    if low.startswith(
        (
            "мне ",
            "я ",
            "хочется ",
            "хочу ",
            "что-то ",
            "как-то ",
            "кажется",
            "прохладно",
            "холодно",
            "жарко",
            "душно",
            "экран ",
            "плохо ",
            "слишком ",
        )
    ):
        return "indirect"
    return "elliptical"


def add_forms(
    intent_id: str,
    forms: Iterable[str | tuple[str, str]],
    args: dict[str, Any],
    reply: str,
    *,
    wrap: bool = False,
    base_style: str = "imperative",
) -> None:
    """Добавить список фраз и (опционально) вежливые/разговорные обёртки.

    Обёртки применяются только к прямым императивным формам и не дублируют
    уже встроенное «пожалуйста».
    """
    for i, entry in enumerate(forms):
        if isinstance(entry, tuple):
            text, style = entry
        else:
            text = entry
            style = infer_style(entry, base_style)
        add(intent_id, text, args, reply, style)
        if not wrap or style != "imperative":
            continue
        if "пожалуйста" in text or text.endswith("?"):
            continue
        if i % 2 == 0:
            add(intent_id, f"{text}, пожалуйста", args, reply, "polite")
        if i % 4 == 1:
            add(intent_id, f"слушай, {text}", args, reply, "colloquial")
        if i % 7 == 2:
            add(intent_id, f"будь добр, {text}", args, reply, "polite")
        infinitive = to_infinitive(text)
        if infinitive and i % 5 == 3:
            add(intent_id, f"не мог бы ты {infinitive}?", args, reply, "request")
        if infinitive and i % 9 == 4:
            add(intent_id, f"можно ли {infinitive}?", args, reply, "request")


def _toggle_pair(
    intent_id: str,
    key: str,
    on_forms: list[str],
    off_forms: list[str],
    on_reply: str,
    off_reply: str,
    *,
    extra_on: list[tuple[str, str]] | None = None,
    extra_off: list[tuple[str, str]] | None = None,
) -> None:
    add_forms(intent_id, on_forms, {key: "on"}, on_reply, wrap=True)
    if extra_on:
        add_forms(intent_id, extra_on, {key: "on"}, on_reply)
    add_forms(intent_id, off_forms, {key: "off"}, off_reply, wrap=True)
    if extra_off:
        add_forms(intent_id, extra_off, {key: "off"}, off_reply)


def build_climate() -> None:
    _toggle_pair(
        "climate.power",
        "power",
        [
            "включи климат",
            "включи климат-контроль",
            "включи климат контроль",
            "запусти климат",
            "включи климатическую систему",
            "климат включи",
            "включи климат в машине",
        ],
        [
            "выключи климат",
            "отключи климат",
            "отключи климат-контроль",
            "выключи климат-контроль",
            "останови климат",
            "климат выключи",
            "выключи климатическую систему",
        ],
        "Климат включён",
        "Климат выключен",
        extra_on=[
            ("можно включить климат?", "request"),
            ("можешь включить климат?", "request"),
            ("слушай, включи климат", "colloquial"),
            ("холодно, включи климат", "indirect"),
        ],
        extra_off=[
            ("можно выключить климат?", "request"),
            ("можешь выключить климат?", "request"),
            ("слушай, выключи климат", "colloquial"),
            ("мне больше не нужен климат", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.air_conditioning",
        "ac",
        [
            "включи кондиционер",
            "включи кондей",
            "запусти кондиционер",
            "кондиционер включи",
            "включи охлаждение салона",
            "включи кондиционер в машине",
        ],
        [
            "выключи кондиционер",
            "отключи кондиционер",
            "выключи кондей",
            "кондиционер выключи",
            "отключи охлаждение салона",
            "выключи охлаждение",
        ],
        "Кондиционер включён",
        "Кондиционер выключен",
        extra_on=[
            ("можно включить кондиционер?", "request"),
            ("жарко, включи кондиционер", "indirect"),
        ],
        extra_off=[
            ("можно выключить кондиционер?", "request"),
            ("кондиционер не нужен, выключи", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.auto",
        "auto",
        [
            "включи авторежим климата",
            "включи автоматический режим климата",
            "поставь климат на авто",
            "переведи климат в режим авто",
            "включи климат в режиме авто",
            "включи авто в климате",
            "сделай климат автоматическим",
            "пусть климат сам регулирует температуру",
        ],
        [
            "выключи авторежим климата",
            "отключи автоматический режим климата",
            "убери авто из климата",
            "выключи авто в климате",
            "переведи климат в ручной режим",
            "сделай климат ручным",
        ],
        "Авторежим климата включён",
        "Авторежим климата выключен",
        extra_on=[
            ("можно включить авторежим климата?", "request"),
            ("пусть климат работает в автомате", "colloquial"),
        ],
        extra_off=[
            ("можно выключить авторежим климата?", "request"),
            ("хочу управлять климатом вручную", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.sync",
        "sync",
        [
            "включи синхронизацию температур",
            "включи синхронизацию климата",
            "синхронизируй температуру",
            "синхронизируй зоны климата",
            "сделай одинаковую температуру с обеих сторон",
            "установи одну температуру на обе зоны",
            "выровняй температуру в салоне",
            "включи единый климат",
            "свяжи температурные зоны",
        ],
        [
            "выключи синхронизацию температур",
            "отключи синхронизацию климата",
            "раздели температуру по зонам",
            "разреши разную температуру для водителя и пассажира",
            "выключи единый климат",
            "разъедини зоны климата",
            "сделай раздельный климат",
        ],
        "Синхронизация климата включена",
        "Синхронизация климата выключена",
        extra_on=[
            ("можно включить синхронизацию климата?", "request"),
            ("сделай одинаковую температуру для водителя и пассажира", "indirect"),
        ],
        extra_off=[
            ("можно выключить синхронизацию климата?", "request"),
            ("хочу разную температуру по зонам", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.recirculation",
        "recirc",
        [
            "включи рециркуляцию",
            "включи рециркуляцию воздуха",
            "включи рециркуляцию в салоне",
            "включи внутреннюю циркуляцию воздуха",
            "переведи воздух на рециркуляцию",
            "закрой забор воздуха с улицы",
            "перекрой доступ воздуха с улицы",
            "пусть воздух циркулирует в салоне",
        ],
        [
            "выключи рециркуляцию",
            "выключи рециркуляцию воздуха",
            "отключи рециркуляцию",
            "открой забор воздуха с улицы",
            "пусти свежий воздух",
            "переключи на свежий воздух",
            "включи приток свежего воздуха",
            "дай доступ свежего воздуха",
        ],
        "Рециркуляция включена",
        "Рециркуляция выключена",
        extra_on=[
            ("можно включить рециркуляцию?", "request"),
            ("закрой доступ воздуха с улицы", "colloquial"),
        ],
        extra_off=[
            ("можно выключить рециркуляцию?", "request"),
            ("выключи рециркуляцию, дай свежего воздуха", "colloquial"),
        ],
    )
    _toggle_pair(
        "climate.front_defrost",
        "front_defrost",
        [
            "включи обдув лобового стекла",
            "включи обдув лобового",
            "включи передний обдув стекла",
            "включи дефростер лобового стекла",
            "включи дефростер",
            "продуй лобовое стекло",
            "включи обдув ветрового стекла",
            "включи максимальный обдув лобового",
        ],
        [
            "выключи обдув лобового стекла",
            "отключи обдув лобового",
            "выключи передний обдув",
            "выключи дефростер лобового",
            "выключи обдув ветрового стекла",
            "перестань обдувать лобовое стекло",
        ],
        "Обдув лобового стекла включён",
        "Обдув лобового стекла выключен",
        extra_on=[
            ("лобовое запотело, включи обдув", "indirect"),
            ("включи обдув, лобовое запотело", "indirect"),
            ("можно включить обдув лобового стекла?", "request"),
        ],
        extra_off=[
            ("можно выключить обдув лобового?", "request"),
            ("лобовое уже чистое, выключи обдув", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.rear_defrost",
        "rear_defrost",
        [
            "включи обогрев заднего стекла",
            "включи обдув заднего стекла",
            "включи задний обогрев стекла",
            "обогрей заднее стекло",
            "разморозь заднее стекло",
            "включи задний дефростер",
            "включи нить обогрева заднего стекла",
        ],
        [
            "выключи обогрев заднего стекла",
            "отключи обогрев заднего стекла",
            "выключи задний обогрев",
            "выключи обдув заднего стекла",
            "выключи задний дефростер",
            "отключи нить обогрева заднего стекла",
        ],
        "Обогрев заднего стекла включён",
        "Обогрев заднего стекла выключен",
        extra_on=[
            ("заднее стекло запотело, включи обогрев", "indirect"),
            ("можно включить обогрев заднего стекла?", "request"),
        ],
        extra_off=[
            ("можно выключить обогрев заднего стекла?", "request"),
            ("заднее стекло чистое, выключи обогрев", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.windscreen_heat",
        "windscreen_heat",
        [
            "включи обогрев лобового стекла",
            "включи обогрев лобового",
            "включи электрообогрев лобового стекла",
            "включи обогрев зоны щёток",
            "включи обогрев щёток",
            "обогрей лобовое стекло",
            "включи подогрев лобового стекла",
            "включи обогрев ветрового стекла",
            "включи подогрев зоны дворников",
        ],
        [
            "выключи обогрев лобового стекла",
            "отключи обогрев лобового",
            "выключи электрообогрев лобового стекла",
            "выключи обогрев зоны щёток",
            "отключи подогрев лобового стекла",
            "выключи подогрев зоны дворников",
        ],
        "Обогрев лобового стекла включён",
        "Обогрев лобового стекла выключен",
        extra_on=[
            ("можно включить обогрев лобового стекла?", "request"),
            ("щетки примерзли, включи обогрев", "indirect"),
        ],
        extra_off=[
            ("можно выключить обогрев лобового стекла?", "request"),
            ("стекло отогрелось, выключи обогрев", "indirect"),
        ],
    )
    _toggle_pair(
        "climate.pm25",
        "pm25",
        [
            "включи мониторинг pm2.5",
            "включи мониторинг pm 2.5",
            "включи контроль качества воздуха",
            "включи датчик pm2.5",
            "включи контроль pm2.5",
            "включи слежение за качеством воздуха",
        ],
        [
            "выключи мониторинг pm2.5",
            "выключи мониторинг pm 2.5",
            "выключи контроль качества воздуха",
            "отключи датчик pm2.5",
            "выключи контроль pm2.5",
            "отключи слежение за качеством воздуха",
        ],
        "Мониторинг PM2.5 включён",
        "Мониторинг PM2.5 выключен",
        extra_on=[("можно включить контроль качества воздуха?", "request")],
        extra_off=[("можно выключить контроль качества воздуха?", "request")],
    )

    # Булевы настройки климата в AssistantTools поддерживают и state=toggle:
    # applyBinaryValue для любого значения кроме on/off вызывает sendToggleMbCanProperty.
    climate_toggles = [
        ("climate.power", "power", ["переключи климат", "переключи климат-контроль", "смени состояние климата", "переключи питание климата"], "Климат переключён"),
        ("climate.air_conditioning", "ac", ["переключи кондиционер", "переключи кондей", "смени состояние кондиционера"], "Кондиционер переключён"),
        ("climate.auto", "auto", ["переключи авторежим климата", "переключи автоматический режим климата", "переключи авто в климате"], "Авторежим климата переключён"),
        ("climate.sync", "sync", ["переключи синхронизацию климата", "переключи синхронизацию температур", "смени режим синхронизации климата"], "Синхронизация климата переключена"),
        ("climate.recirculation", "recirc", ["переключи рециркуляцию", "переключи рециркуляцию воздуха", "смени режим рециркуляции"], "Рециркуляция переключена"),
        ("climate.front_defrost", "front_defrost", ["переключи обдув лобового", "переключи обдув лобового стекла", "переключи дефростер"], "Обдув лобового стекла переключён"),
        ("climate.rear_defrost", "rear_defrost", ["переключи обогрев заднего стекла", "переключи задний обогрев", "переключи задний дефростер"], "Обогрев заднего стекла переключён"),
        ("climate.windscreen_heat", "windscreen_heat", ["переключи обогрев лобового стекла", "переключи обогрев лобового", "переключи электрообогрев лобового стекла"], "Обогрев лобового стекла переключён"),
        ("climate.pm25", "pm25", ["переключи мониторинг pm2.5", "переключи контроль качества воздуха", "переключи датчик pm2.5"], "Мониторинг PM2.5 переключён"),
    ]
    for toggle_intent, toggle_key, toggle_forms, toggle_reply in climate_toggles:
        add_forms(
            toggle_intent,
            toggle_forms,
            {toggle_key: "toggle"},
            toggle_reply,
            wrap=True,
        )

    # --- Температура по зонам -------------------------------------------------
    teens = {
        16: "шестнадцать",
        17: "семнадцать",
        18: "восемнадцать",
        19: "девятнадцать",
        20: "двадцать",
        21: "двадцать один",
        22: "двадцать два",
        23: "двадцать три",
        24: "двадцать четыре",
        25: "двадцать пять",
        26: "двадцать шесть",
        27: "двадцать семь",
        28: "двадцать восемь",
        29: "двадцать девять",
        30: "тридцать",
    }
    values = [16 + 0.5 * i for i in range(29)]

    def temp_words(value: float) -> str:
        if value.is_integer():
            return teens[int(value)]
        whole = int(value)
        return f"{teens[whole]} с половиной"

    def temp_digits(value: float) -> str:
        if value.is_integer():
            return str(int(value))
        return f"{value:.1f}".replace(".", ",")

    def temp_degree_word(value: float) -> str:
        if not value.is_integer():
            return "градуса"
        integer = int(value)
        last = integer % 10
        if last == 1 and integer % 100 != 11:
            return "градус"
        if 2 <= last <= 4 and not (12 <= integer % 100 <= 14):
            return "градуса"
        return "градусов"

    for value in values:
        d = temp_digits(value)
        w = temp_words(value)
        noun = temp_degree_word(value)
        temperature_arg = int(value) if value.is_integer() else value
        driver_args = {"driver_temp": temperature_arg}
        passenger_args = {"pass_temp": temperature_arg}

        driver = [
            f"поставь {d} {noun}",
            f"сделай {d} {noun}",
            f"установи температуру {d}",
            f"поставь температуру {d} {noun}",
            f"климат на {d}",
            f"водителю {d} {noun}",
            f"в водительской зоне {d}",
            f"мне {d} {noun}",
            f"сделай водителю {d} {noun}",
            f"температура {d}",
        ]
        add_forms("climate.driver_temperature", driver, driver_args, f"Температура водителя: {d}°C", wrap=True)
        add("climate.driver_temperature", f"поставь {w} {noun}", driver_args, f"Температура водителя: {d}°C", "explicit")
        add("climate.driver_temperature", f"водителю {w} {noun}", driver_args, f"Температура водителя: {d}°C", "explicit")
        if not value.is_integer():
            dot = f"{value:.1f}"
            add("climate.driver_temperature", f"поставь температуру {dot}", driver_args, f"Температура водителя: {d}°C", "explicit")

        passenger = [
            f"поставь пассажиру {d} {noun}",
            f"пассажиру {d} {noun}",
            f"сделай {d} для пассажира",
            f"в пассажирской зоне {d}",
            f"справа {d} {noun}",
            f"климат пассажира на {d}",
            f"установи температуру для пассажира {d}",
            f"пассажирский климат на {d}",
        ]
        add_forms("climate.passenger_temperature", passenger, passenger_args, f"Температура пассажира: {d}°C", wrap=True)
        add("climate.passenger_temperature", f"поставь {w} {noun} пассажиру", passenger_args, f"Температура пассажира: {d}°C", "explicit")
        add("climate.passenger_temperature", f"пассажиру {w} {noun}", passenger_args, f"Температура пассажира: {d}°C", "explicit")
        if not value.is_integer():
            dot = f"{value:.1f}"
            add("climate.passenger_temperature", f"пассажиру {dot} градуса", passenger_args, f"Температура пассажира: {d}°C", "explicit")

    # --- Изменение температуры на шаг ---------------------------------------
    for delta in (1, 2, 3, 4, 5):
        word_d = {1: "один", 2: "два", 3: "три", 4: "четыре", 5: "пять"}[delta]
        word_noun = {1: "градус", 2: "градуса", 3: "градуса", 4: "градуса", 5: "градусов"}[delta]
        warm_reply = f"Теплее на {delta}°C"
        cool_reply = f"Прохладнее на {delta}°C"
        warm = [
            f"сделай на {delta} {word_noun} теплее",
            f"подними температуру на {delta} {word_noun}",
            f"прибавь {delta} {word_noun} тепла",
            f"сделай теплее на {delta}",
            f"потеплее на {delta}",
            f"хочу на {delta} теплее",
        ]
        cool = [
            f"сделай на {delta} {word_noun} холоднее",
            f"опусти температуру на {delta} {word_noun}",
            f"убавь {delta} {word_noun}",
            f"сделай холоднее на {delta}",
            f"похолоднее на {delta}",
            f"хочу на {delta} прохладнее",
        ]
        add_forms("climate.temperature_delta", warm, {"temp_delta": delta}, warm_reply, wrap=True)
        add_forms("climate.temperature_delta", cool, {"temp_delta": -delta}, cool_reply, wrap=True)
        add("climate.temperature_delta", f"на {word_d} {word_noun} теплее", {"temp_delta": delta}, warm_reply, "explicit")
        add("climate.temperature_delta", f"на {word_d} {word_noun} холоднее", {"temp_delta": -delta}, cool_reply, "explicit")
        add("climate.temperature_delta", f"сделай на {word_d} {word_noun} теплее", {"temp_delta": delta}, warm_reply, "explicit")
        add("climate.temperature_delta", f"сделай на {word_d} {word_noun} холоднее", {"temp_delta": -delta}, cool_reply, "explicit")

    warm_default = [
        "теплее",
        "сделай теплее",
        "погорячее",
        "жарче",
        "мне холодно",
        "я замёрз",
        "я замёрзла",
        "что-то похолодало",
        "можно потеплее",
        "добавь тепла",
        "подними температуру",
        "сделай температуру выше",
        "хочется тепла",
        "давай потеплее",
    ]
    cool_default = [
        "холоднее",
        "сделай холоднее",
        "сделай прохладнее",
        "прохладнее",
        "мне жарко",
        "я перегрелся",
        "я перегрелась",
        "жарко стало",
        "слишком тепло",
        "убавь температуру",
        "понизь температуру",
        "сделай похолоднее",
        "можно похолоднее",
        "сбавь жару",
        "хочется прохлады",
        "прохладно стало",
    ]
    add_forms("climate.temperature_delta", warm_default, {"temp_delta": 2}, "Теплее на 2°C", wrap=True)
    add_forms("climate.temperature_delta", cool_default, {"temp_delta": -2}, "Прохладнее на 2°C", wrap=True)
    add_forms(
        "climate.temperature_delta",
        [
            ("что-то прохладно, добавь два градуса", "indirect"),
            ("мне холодно, подними температуру на два", "indirect"),
        ],
        {"temp_delta": 2},
        "Теплее на 2°C",
    )
    add_forms(
        "climate.temperature_delta",
        [
            ("душно, сделай прохладнее", "indirect"),
            ("кажется, тут жарко, убавь температуру", "indirect"),
            ("жарко, сбавь пару градусов", "indirect"),
        ],
        {"temp_delta": -2},
        "Прохладнее на 2°C",
    )

    # --- Скорость и направление обдува --------------------------------------
    for speed in range(1, 9):
        forms = [
            f"поставь обдув на {speed}",
            f"включи обдув на {speed}",
            f"скорость вентилятора {speed}",
            f"вентилятор на {speed}",
            f"поставь вентилятор на {speed}",
            f"сделай обдув на {speed}",
            f"установи скорость обдува {speed}",
        ]
        if speed == 1:
            forms += [
                "включи минимальный обдув",
                "обдув на минимум",
                "вентилятор на минимум",
            ]
        if speed == 8:
            forms += [
                "включи максимальный обдув",
                "обдув на максимум",
                "вентилятор на максимум",
                "сделай обдув на полную",
                "включи обдув на полную мощность",
                "вруби обдув на полную",
            ]
        add_forms("climate.fan_speed", forms, {"fan_speed": speed}, f"Скорость обдува: {speed}", wrap=True)
        add("climate.fan_speed", f"можно поставить обдув на {speed}?", {"fan_speed": speed}, f"Скорость обдува: {speed}", "request")

    fan_dirs = {
        "face": [
            "направь поток воздуха в лицо",
            "направь обдув в лицо",
            "поставь обдув в лицо",
            "переключи поток на лицо",
            "пусть дует в лицо",
            "сделай поток в лицо",
            "обдув в лицо",
            "режим обдува в лицо",
        ],
        "foot": [
            "направь поток воздуха в ноги",
            "направь обдув в ноги",
            "поставь обдув в ноги",
            "переключи поток на ноги",
            "пусть дует в ноги",
            "сделай поток в ноги",
            "обдув в ноги",
            "режим обдува в ноги",
        ],
        "face_foot": [
            "направь поток воздуха в лицо и ноги",
            "поставь обдув в лицо и ноги",
            "переключи поток на лицо и ноги",
            "пусть дует в лицо и в ноги",
            "сделай обдув лицо и ноги",
            "обдув в лицо и ноги",
            "режим обдува лицо и ноги",
            "направь воздух одновременно в лицо и ноги",
        ],
        "defrost": [
            "направь поток воздуха на стекло",
            "направь обдув на лобовое стекло",
            "переключи поток на стекло",
            "поставь направление обдува на стекло",
            "пусть дует на лобовое стекло",
            "сделай поток на стекло",
            "режим обдува на стекло",
            "направление обдува на лобовое",
            "направь воздух вверх на стекло",
        ],
        "defrost_foot": [
            "направь поток воздуха на стекло и в ноги",
            "направь обдув на лобовое стекло и в ноги",
            "переключи поток на стекло и в ноги",
            "поставь обдув на стекло и в ноги",
            "пусть дует на стекло и в ноги",
            "сделай обдув стекло и ноги",
            "режим обдува стекло и ноги",
            "направь воздух на лобовое и в ноги",
        ],
    }
    fan_replies = {
        "face": "Поток воздуха: в лицо",
        "foot": "Поток воздуха: в ноги",
        "face_foot": "Поток воздуха: лицо и ноги",
        "defrost": "Поток воздуха: на стекло",
        "defrost_foot": "Поток воздуха: стекло и ноги",
    }
    for fan_dir, forms in fan_dirs.items():
        add_forms("climate.fan_direction", forms, {"fan_dir": fan_dir}, fan_replies[fan_dir], wrap=True)

    # --- Комбинированные команды в пределах set_climate ---------------------
    add("climate.combined", "сделай 22 градуса и включи обдув на 3", {"driver_temp": 22, "fan_speed": 3}, "Климат обновлён", "complex")
    add("climate.combined", "поставь температуру 23 и направь поток в ноги", {"driver_temp": 23, "fan_dir": "foot"}, "Климат обновлён", "complex")
    add("climate.combined", "включи климат на 21 и включи авторежим", {"power": "on", "driver_temp": 21, "auto": "on"}, "Климат обновлён", "complex")
    add("climate.combined", "включи кондиционер на 20 градусов и обдув в лицо", {"ac": "on", "driver_temp": 20, "fan_dir": "face"}, "Климат обновлён", "complex")
    add("climate.combined", "сделай 19 градусов, обдув на 2 и направь в лицо", {"driver_temp": 19, "fan_speed": 2, "fan_dir": "face"}, "Климат обновлён", "complex")
    add("climate.combined", "пассажиру 23, водителю 21", {"pass_temp": 23, "driver_temp": 21}, "Климат обновлён", "complex")
    add("climate.combined", "мне 22, пассажиру 24", {"driver_temp": 22, "pass_temp": 24}, "Климат обновлён", "complex")
    add("climate.combined", "включи обогрев лобового и обдув на максимум", {"windscreen_heat": "on", "fan_speed": 8}, "Климат обновлён", "complex")
    add("climate.combined", "выключи кондиционер и включи рециркуляцию", {"ac": "off", "recirc": "on"}, "Климат обновлён", "complex")
    add("climate.combined", "включи авторежим и синхронизацию", {"auto": "on", "sync": "on"}, "Климат обновлён", "complex")
    add("climate.combined", "поменяй температуру на 24 и включи вентилятор на 4", {"driver_temp": 24, "fan_speed": 4}, "Климат обновлён", "complex")
    add("climate.combined", "поставь климат на 22 и отключи авторежим", {"driver_temp": 22, "auto": "off"}, "Климат обновлён", "complex")
    add("climate.combined", "включи обдув лобового на 8", {"front_defrost": "on", "fan_speed": 8}, "Климат обновлён", "complex")
    add("climate.combined", "сделай прохладнее на 2 и обдув на 5", {"temp_delta": -2, "fan_speed": 5}, "Климат обновлён", "complex")
    add("climate.combined", "сделай теплее на 3 и включи вентилятор на 6", {"temp_delta": 3, "fan_speed": 6}, "Климат обновлён", "complex")
    add("climate.combined", "выключи рециркуляцию и включи кондиционер", {"recirc": "off", "ac": "on"}, "Климат обновлён", "complex")
    add("climate.combined", "включи климат, поставь 22 и направь поток в ноги", {"power": "on", "driver_temp": 22, "fan_dir": "foot"}, "Климат обновлён", "complex")
    add("climate.combined", "поставь 24 градуса, обдув на 2 и поток в лицо и ноги", {"driver_temp": 24, "fan_speed": 2, "fan_dir": "face_foot"}, "Климат обновлён", "complex")
    add("climate.combined", "водителю 22, пассажиру 20, обдув на 3", {"driver_temp": 22, "pass_temp": 20, "fan_speed": 3}, "Климат обновлён", "complex")
    add("climate.combined", "включи синхронизацию и поставь 22 градуса", {"sync": "on", "driver_temp": 22}, "Климат обновлён", "complex")
    add("climate.combined", "включи задний обогрев и обдув на 6", {"rear_defrost": "on", "fan_speed": 6}, "Климат обновлён", "complex")


SEAT_HEAT_TARGETS = {
    "fl": {
        "gen": "водительского сиденья",
        "acc": "водительское сиденье",
        "nom": "водительское сиденье",
        "reply": "водительского сиденья",
    },
    "fr": {
        "gen": "пассажирского сиденья",
        "acc": "пассажирское сиденье",
        "nom": "пассажирское сиденье",
        "reply": "пассажирского сиденья",
    },
    "rl": {
        "gen": "заднего левого сиденья",
        "acc": "заднее левое сиденье",
        "nom": "заднее левое сиденье",
        "reply": "заднего левого сиденья",
    },
    "rr": {
        "gen": "заднего правого сиденья",
        "acc": "заднее правое сиденье",
        "nom": "заднее правое сиденье",
        "reply": "заднего правого сиденья",
    },
    "front": {
        "gen": "передних сидений",
        "acc": "передние сиденья",
        "nom": "передние сиденья",
        "reply": "передних сидений",
    },
    "all": {
        "gen": "всех сидений",
        "acc": "все сиденья",
        "nom": "все сиденья",
        "reply": "всех сидений",
    },
}

SEAT_VENT_TARGETS = ("fl", "fr", "front")


def _seat_level_words(level: int) -> list[str]:
    return {
        1: ["на минимальный уровень", "на первый уровень", "на 1", "на единицу"],
        2: ["на средний уровень", "на второй уровень", "на 2", "на двойку"],
        3: ["на максимальный уровень", "на третий уровень", "на 3", "на тройку", "на максимум"],
    }[level]


def build_seats() -> None:
    add_forms(
        "heating.steering_wheel",
        [
            "включи обогрев руля",
            "включи подогрев руля",
            "включи обогрев рулевого колеса",
            "включи подогрев рулевого колеса",
            "обогрей руль",
            "руль холодный, включи обогрев",
        ],
        {"steering_wheel": "on"},
        "Обогрев руля включён",
        wrap=True,
    )
    add_forms(
        "heating.steering_wheel",
        [
            "выключи обогрев руля",
            "выключи подогрев руля",
            "отключи обогрев рулевого колеса",
            "отключи подогрев рулевого колеса",
            "убери обогрев руля",
        ],
        {"steering_wheel": "off"},
        "Обогрев руля выключен",
        wrap=True,
    )
    add_forms(
        "heating.steering_wheel",
        [
            "переключи обогрев руля",
            "переключи подогрев рулевого колеса",
            "поменяй режим обогрева руля",
            "смени состояние обогрева руля",
        ],
        {"steering_wheel": "toggle"},
        "Обогрев руля переключён",
        wrap=True,
    )
    add_forms(
        "heating.steering_wheel",
        [
            ("можно включить обогрев руля?", "request"),
            ("можешь выключить обогрев руля?", "request"),
            ("руль холодный, обогрей", "indirect"),
        ],
        {"steering_wheel": "on"},
        "Обогрев руля включён",
    )

    # Обогрев сидений: 4 уровня × 6 целей. 0 — выключение, 2 — «просто
    # включи» без уточнения (как в AssistantFastPathRouter).
    for seat, labels in SEAT_HEAT_TARGETS.items():
        reply_prefix = "Обогрев"
        for level in (1, 2, 3):
            args = {"seat": seat, "heat": level}
            reply = f"Обогрев {labels['reply']}: {level}"
            for phrase in _seat_level_words(level):
                forms = [
                    f"включи обогрев {labels['gen']} {phrase}",
                    f"поставь обогрев {labels['gen']} {phrase}",
                    f"сделай обогрев {labels['gen']} {phrase}",
                    f"подогрей {labels['acc']} {phrase}",
                ]
                add_forms("heating.seat_heat", forms, args, reply, wrap=True)
        # Включение без уровня: default heat=2.
        forms = [
            f"включи обогрев {labels['gen']}",
            f"включи подогрев {labels['gen']}",
            f"подогрей {labels['acc']}",
            f"обогрей {labels['acc']}",
            f"запусти подогрев {labels['gen']}",
        ]
        add_forms("heating.seat_heat", forms, {"seat": seat, "heat": 2}, f"Обогрев {labels['reply']}: 2", wrap=True)
        # Выключение.
        off_forms = [
            f"выключи обогрев {labels['gen']}",
            f"отключи подогрев {labels['gen']}",
            f"убери обогрев {labels['gen']}",
            f"поставь обогрев {labels['gen']} на ноль",
            f"сделай обогрев {labels['gen']} выключенным",
        ]
        add_forms("heating.seat_heat", off_forms, {"seat": seat, "heat": 0}, f"Обогрев {labels['reply']} выключен", wrap=True)
        add_forms(
            "heating.seat_heat",
            [
                (f"можно включить обогрев {labels['gen']}?", "request"),
                (f"мне холодно, подогрей {labels['acc']}", "indirect"),
            ],
            {"seat": seat, "heat": 2},
            f"Обогрев {labels['reply']}: 2",
        )

    # Вентиляция доступна только передним сиденьям (и паре seat=front).
    for seat in SEAT_VENT_TARGETS:
        labels = SEAT_HEAT_TARGETS[seat]
        for level in (1, 2, 3):
            args = {"seat": seat, "vent": level}
            reply = f"Вентиляция {labels['reply']}: {level}"
            for phrase in _seat_level_words(level):
                forms = [
                    f"включи вентиляцию {labels['gen']} {phrase}",
                    f"поставь вентиляцию {labels['gen']} {phrase}",
                    f"сделай вентиляцию {labels['gen']} {phrase}",
                    f"поставь обдув {labels['gen']} {phrase}",
                ]
                add_forms("heating.seat_ventilation", forms, args, reply, wrap=True)
        vent_default = [
            f"включи вентиляцию {labels['gen']}",
            f"включи обдув {labels['gen']}",
            f"включи охлаждение {labels['gen']}",
            f"охлади {labels['acc']}",
        ]
        add_forms("heating.seat_ventilation", vent_default, {"seat": seat, "vent": 2}, f"Вентиляция {labels['reply']}: 2", wrap=True)
        vent_off = [
            f"выключи вентиляцию {labels['gen']}",
            f"отключи вентиляцию {labels['gen']}",
            f"выключи обдув {labels['gen']}",
            f"выключи охлаждение {labels['gen']}",
        ]
        add_forms("heating.seat_ventilation", vent_off, {"seat": seat, "vent": 0}, f"Вентиляция {labels['reply']} выключена", wrap=True)
        add_forms(
            "heating.seat_ventilation",
            [
                (f"можно включить вентиляцию {labels['gen']}?", "request"),
            ],
            {"seat": seat, "vent": 2},
            f"Вентиляция {labels['reply']}: 2",
        )
        add("heating.seat_ventilation", f"включи максимальную вентиляцию {labels['gen']}", {"seat": seat, "vent": 3}, f"Вентиляция {labels['reply']}: 3", "imperative")
        add("heating.seat_ventilation", f"включи минимальную вентиляцию {labels['gen']}", {"seat": seat, "vent": 1}, f"Вентиляция {labels['reply']}: 1", "imperative")

    # Комбинированные команды heating: руль + одно сиденье.
    combined = [
        ("включи обогрев руля и водительского сиденья", {"steering_wheel": "on", "seat": "fl", "heat": 2}, "Обогрев руля и сиденья обновлён"),
        ("включи обогрев руля и сиденья водителя на 2", {"steering_wheel": "on", "seat": "fl", "heat": 2}, "Обогрев руля и сиденья обновлён"),
        ("обогрей руль и водительское сиденье", {"steering_wheel": "on", "seat": "fl", "heat": 2}, "Обогрев руля и сиденья обновлён"),
        ("включи подогрев руля и водительского сиденья на максимум", {"steering_wheel": "on", "seat": "fl", "heat": 3}, "Обогрев руля и сиденья обновлён"),
        ("подогрей руль и сиденье водителя на 3", {"steering_wheel": "on", "seat": "fl", "heat": 3}, "Обогрев руля и сиденья обновлён"),
        ("выключи обогрев руля и водительского сиденья", {"steering_wheel": "off", "seat": "fl", "heat": 0}, "Обогрев руля и сиденья обновлён"),
        ("включи обогрев руля и пассажирского сиденья на 1", {"steering_wheel": "on", "seat": "fr", "heat": 1}, "Обогрев руля и сиденья обновлён"),
        ("включи обогрев руля и передних сидений", {"steering_wheel": "on", "seat": "front", "heat": 2}, "Обогрев руля и сидений обновлён"),
        ("включи обогрев руля и всех сидений на 2", {"steering_wheel": "on", "seat": "all", "heat": 2}, "Обогрев руля и сидений обновлён"),
        ("выключи подогрев руля и передних сидений", {"steering_wheel": "off", "seat": "front", "heat": 0}, "Обогрев руля и сидений обновлён"),
        ("включи обогрев руля и заднего левого сиденья", {"steering_wheel": "on", "seat": "rl", "heat": 2}, "Обогрев руля и сиденья обновлён"),
        ("включи обогрев руля и заднего правого сиденья на 3", {"steering_wheel": "on", "seat": "rr", "heat": 3}, "Обогрев руля и сиденья обновлён"),
        ("переключи обогрев руля и включи водительское сиденье на 2", {"steering_wheel": "toggle", "seat": "fl", "heat": 2}, "Обогрев руля переключён, сиденье: 2"),
    ]
    for text, args, reply in combined:
        add("heating.combined", text, args, reply, "complex")


DRIVE_MODE_FORMS = {
    "eco": {
        "label": "Эко",
        "forms": [
            "включи эко режим",
            "включи режим эко",
            "переключи на эко",
            "поставь эко",
            "переведи машину в эко",
            "сделай экономичный режим",
            "включи экономичный режим",
            "включи режим экономии",
            "переключи режим движения на эко",
        ],
    },
    "normal": {
        "label": "Нормальный",
        "forms": [
            "включи обычный режим",
            "включи обычный режим движения",
            "поставь нормальный режим",
            "переключи на обычный режим",
            "верни обычный режим",
            "включи комфортный режим",
            "включи режим комфорт",
            "переведи в нормальный режим",
            "сделай нормальный режим",
        ],
    },
    "sport": {
        "label": "Спорт",
        "forms": [
            "включи спортивный режим",
            "включи спорт",
            "поставь спорт",
            "переключи на спорт",
            "переведи машину в спорт",
            "давай спортивный режим",
            "включи режим спорт",
            "сделай спортивный режим",
        ],
    },
    "snow": {
        "label": "Снег",
        "forms": [
            "включи снежный режим",
            "включи режим снег",
            "переключи на снег",
            "поставь снег",
            "включи режим для снега",
            "переведи в снежный режим",
            "включи снег",
            "сделай снежный режим",
        ],
    },
    "mud": {
        "label": "Грязь",
        "forms": [
            "включи грязевой режим",
            "включи режим грязь",
            "переключи на грязь",
            "поставь грязь",
            "включи режим для грязи",
            "переведи в грязевой режим",
            "сделай грязевой режим",
        ],
    },
    "sand": {
        "label": "Песок",
        "forms": [
            "включи песчаный режим",
            "включи режим песок",
            "переключи на песок",
            "поставь песок",
            "включи режим для песка",
            "переведи в песчаный режим",
            "сделай песчаный режим",
        ],
    },
    "smart": {
        "label": "Смарт",
        "forms": [
            "включи умный режим",
            "включи смарт режим",
            "включи режим смарт",
            "переключи на смарт",
            "поставь смарт",
            "включи интеллектуальный режим",
            "сделай умный режим",
        ],
    },
}


def build_drive_modes() -> None:
    for mode, spec in DRIVE_MODE_FORMS.items():
        reply = f"Режим: {spec['label']}"
        add_forms("drive_mode.set", spec["forms"], {"mode": mode}, reply, wrap=True)
        add(
            "drive_mode.set",
            f"можно включить {spec['forms'][0].replace('включи ', '')}?",
            {"mode": mode},
            reply,
            "request",
        )


ADAS_SPECS = [
    {
        "intent": "adas.parking_radar",
        "label": "Парктроники",
        "on": [
            "включи парктроники",
            "включи парковочный радар",
            "включи парковочные датчики",
            "включи парктроник",
            "включи систему парктроников",
        ],
        "off": [
            "выключи парктроники",
            "отключи парковочный радар",
            "выключи парковочные датчики",
            "выключи парктроник",
            "отключи парктроники",
        ],
        "toggle": [
            "переключи парктроники",
            "переключи парковочный радар",
            "смени состояние парктроников",
            "переключи парковочные датчики",
        ],
        "replies": ("Парктроники включены", "Парктроники выключены", "Парктроники переключены"),
    },
    {
        "intent": "adas.avh",
        "label": "Auto Hold",
        "on": [
            "включи автохолд",
            "включи авто холд",
            "включи avh",
            "включи систему auto hold",
            "включи автоматическое удержание",
            "включи удержание автомобиля",
            "включи электронный автохолд",
        ],
        "off": [
            "выключи автохолд",
            "выключи авто холд",
            "выключи avh",
            "отключи систему auto hold",
            "выключи автоматическое удержание",
            "отключи удержание автомобиля",
            "выключи электронный автохолд",
        ],
        "toggle": [
            "переключи автохолд",
            "переключи auto hold",
            "переключи avh",
            "смени состояние автохолда",
        ],
        "replies": ("Auto Hold включён", "Auto Hold выключен", "Auto Hold переключён"),
    },
    {
        "intent": "adas.hdc",
        "label": "Помощь при спуске",
        "on": [
            "включи помощь при спуске",
            "включи помощь на спуске",
            "включи систему помощи при спуске",
            "включи контроль спуска",
            "включи hdc",
            "включи ассистента спуска с горы",
            "включи спусковой ассистент",
        ],
        "off": [
            "выключи помощь при спуске",
            "выключи помощь на спуске",
            "отключи систему помощи при спуске",
            "выключи контроль спуска",
            "выключи hdc",
            "выключи ассистента спуска с горы",
        ],
        "toggle": [
            "переключи помощь при спуске",
            "переключи hdc",
            "переключи контроль спуска",
            "смени состояние помощи при спуске",
        ],
        "replies": ("Помощь при спуске включена", "Помощь при спуске выключена", "Помощь при спуске переключена"),
    },
    {
        "intent": "adas.esc_off",
        "label": "ESC OFF",
        "on": [
            "отключи esp",
            "отключи esc",
            "выключи систему стабилизации",
            "выключи стабилизацию",
            "отключи стабилизацию",
            "отключи антизанос",
            "включи esc off",
            "включи режим esc off",
            "отключи контроль устойчивости",
            "выключи систему курсовой устойчивости",
        ],
        "off": [
            "включи esp",
            "включи esc",
            "включи систему стабилизации",
            "включи стабилизацию",
            "верни стабилизацию",
            "включи антизанос",
            "выключи esc off",
            "выключи режим esc off",
            "включи контроль устойчивости",
        ],
        "toggle": [
            "переключи esp",
            "переключи esc",
            "переключи систему стабилизации",
            "переключи стабилизацию",
            "переключи esc off",
        ],
        "replies": ("Стабилизация отключена", "Стабилизация включена", "Стабилизация переключена"),
        "extra_on": [("отключи стабилизацию на бездорожье", "colloquial")],
    },
    {
        "intent": "adas.fcw",
        "label": "FCW",
        "on": [
            "включи предупреждение о столкновении",
            "включи предупреждение о фронтальном столкновении",
            "включи контроль сближения",
            "включи fcw",
            "включи систему предупреждения столкновений",
            "включи фронтальное предупреждение",
        ],
        "off": [
            "выключи предупреждение о столкновении",
            "выключи предупреждение о фронтальном столкновении",
            "отключи контроль сближения",
            "выключи fcw",
            "выключи систему предупреждения столкновений",
        ],
        "toggle": [
            "переключи предупреждение о столкновении",
            "переключи fcw",
            "переключи контроль сближения",
            "смени состояние fcw",
        ],
        "replies": ("FCW включён", "FCW выключен", "FCW переключён"),
    },
    {
        "intent": "adas.bsd",
        "label": "BSD",
        "on": [
            "включи контроль слепых зон",
            "включи слепые зоны",
            "включи bsd",
            "включи мониторинг слепых зон",
            "включи детектор слепых зон",
            "включи ассистента слепых зон",
        ],
        "off": [
            "выключи контроль слепых зон",
            "выключи слепые зоны",
            "выключи bsd",
            "отключи мониторинг слепых зон",
            "выключи детектор слепых зон",
            "отключи ассистента слепых зон",
        ],
        "toggle": [
            "переключи контроль слепых зон",
            "переключи bsd",
            "переключи слепые зоны",
            "смени состояние контроля слепых зон",
        ],
        "replies": ("Контроль слепых зон включён", "Контроль слепых зон выключен", "Контроль слепых зон переключён"),
    },
    {
        "intent": "adas.dow",
        "label": "DOW",
        "on": [
            "включи предупреждение об открытии дверей",
            "включи предупреждение о выходе из машины",
            "включи контроль открытия двери",
            "включи dow",
            "включи защиту при открывании двери",
            "включи предупреждение при открытии двери",
        ],
        "off": [
            "выключи предупреждение об открытии дверей",
            "выключи предупреждение о выходе из машины",
            "отключи контроль открытия двери",
            "выключи dow",
            "отключи защиту при открывании двери",
            "выключи предупреждение при открытии двери",
        ],
        "toggle": [
            "переключи предупреждение об открытии дверей",
            "переключи dow",
            "переключи контроль открытия двери",
            "смени состояние dow",
        ],
        "replies": ("Контроль открытия дверей включён", "Контроль открытия дверей выключен", "Контроль открытия дверей переключён"),
    },
    {
        "intent": "adas.ldw",
        "label": "LDW",
        "on": [
            "включи предупреждение о выезде из полосы",
            "включи предупреждение о сходе с полосы",
            "включи контроль разметки",
            "включи ldw",
            "включи напоминание о полосе",
            "включи слежение за разметкой",
            "включи предупреждение выезда из полосы",
        ],
        "off": [
            "выключи предупреждение о выезде из полосы",
            "выключи предупреждение о сходе с полосы",
            "отключи контроль разметки",
            "выключи ldw",
            "выключи напоминание о полосе",
            "отключи слежение за разметкой",
        ],
        "toggle": [
            "переключи предупреждение о выезде из полосы",
            "переключи ldw",
            "переключи контроль разметки",
            "смени состояние ldw",
        ],
        "replies": ("LDW включён", "LDW выключен", "LDW переключён"),
    },
    {
        "intent": "adas.lka",
        "label": "Удержание в полосе",
        "on": [
            "включи удержание в полосе",
            "включи удержание полосы",
            "включи ассистента удержания в полосе",
            "включи подруливание",
            "включи lka",
            "включи lane keep assist",
            "включи подруливающий ассистент",
            "включи помощь в полосе",
        ],
        "off": [
            "выключи удержание в полосе",
            "выключи удержание полосы",
            "выключи ассистента удержания в полосе",
            "отключи подруливание",
            "выключи lka",
            "выключи lane keep assist",
            "отключи подруливающий ассистент",
            "выключи помощь в полосе",
        ],
        "toggle": [
            "переключи удержание в полосе",
            "переключи lka",
            "переключи подруливание",
            "смени состояние удержания в полосе",
        ],
        "replies": ("Удержание в полосе включено", "Удержание в полосе выключено", "Удержание в полосе переключено"),
    },
    {
        "intent": "adas.hma",
        "label": "Автодальний свет",
        "on": [
            "включи автоматический дальний свет",
            "включи автодальний",
            "включи автодальний свет",
            "включи hma",
            "включи автоматическое переключение дальнего света",
            "включи автоматический дальний",
            "включи автопереключение дальнего",
        ],
        "off": [
            "выключи автоматический дальний свет",
            "выключи автодальний",
            "выключи автодальний свет",
            "выключи hma",
            "выключи автоматическое переключение дальнего света",
            "выключи автоматический дальний",
        ],
        "toggle": [
            "переключи автоматический дальний свет",
            "переключи автодальний",
            "переключи hma",
            "смени состояние автоматического дальнего света",
        ],
        "replies": ("Автодальний свет включён", "Автодальний свет выключен", "Автодальний свет переключён"),
    },
]


def build_adas() -> None:
    for spec in ADAS_SPECS:
        intent = spec["intent"]
        on_reply, off_reply, toggle_reply = spec["replies"]
        for state_value, forms, reply in (
            ("on", spec["on"], on_reply),
            ("off", spec["off"], off_reply),
            ("toggle", spec["toggle"], toggle_reply),
        ):
            add_forms(
                intent,
                forms,
                {"target": intent.split(".", 1)[1], "state": state_value},
                reply,
                wrap=True,
            )
        if spec.get("extra_on"):
            add_forms(
                intent,
                spec["extra_on"],
                {"target": intent.split(".", 1)[1], "state": "on"},
                on_reply,
            )
        if spec.get("extra_off"):
            add_forms(
                intent,
                spec["extra_off"],
                {"target": intent.split(".", 1)[1], "state": "off"},
                off_reply,
            )
        def request_from_forms(text: str) -> str | None:
            for prefix, infinitive in (
                ("включи ", "включить "),
                ("выключи ", "выключить "),
                ("отключи ", "отключить "),
            ):
                if text.startswith(prefix):
                    return f"можно {infinitive}{text[len(prefix):]}?"
            return None

        request_on = request_from_forms(spec["on"][0])
        request_off = request_from_forms(spec["off"][0])
        if request_on:
            add(
                intent,
                request_on,
                {"target": intent.split(".", 1)[1], "state": "on"},
                on_reply,
                "request",
            )
        if request_off:
            add(
                intent,
                request_off,
                {"target": intent.split(".", 1)[1], "state": "off"},
                off_reply,
                "request",
            )


WINDOW_TARGETS = {
    "window_fl": {
        "names": [
            "водительское окно",
            "окно водителя",
            "переднее левое окно",
            "левое переднее окно",
            "стекло водителя",
            "левое переднее стекло",
        ],
        "reply": "водительское окно",
        "plural": False,
    },
    "window_fr": {
        "names": [
            "пассажирское окно",
            "окно пассажира",
            "переднее правое окно",
            "правое переднее окно",
            "переднее пассажирское окно",
            "правое переднее стекло",
        ],
        "reply": "пассажирское окно",
        "plural": False,
    },
    "window_rl": {
        "names": [
            "заднее левое окно",
            "левое заднее окно",
            "заднее левое стекло",
            "окно сзади слева",
        ],
        "reply": "заднее левое окно",
        "plural": False,
    },
    "window_rr": {
        "names": [
            "заднее правое окно",
            "правое заднее окно",
            "заднее правое стекло",
            "окно сзади справа",
        ],
        "reply": "заднее правое окно",
        "plural": False,
    },
    "windows_front": {
        "names": [
            "передние окна",
            "оба передних окна",
            "передние стёкла",
            "стёкла спереди",
        ],
        "reply": "передние окна",
        "plural": True,
    },
    "windows_rear": {
        "names": [
            "задние окна",
            "оба задних окна",
            "задние стёкла",
            "стёкла сзади",
        ],
        "reply": "задние окна",
        "plural": True,
    },
    "windows": {
        "names": [
            "все окна",
            "все стёкла",
            "все четыре окна",
            "все окна в машине",
            "все стёкла в салоне",
        ],
        "reply": "все окна",
        "plural": True,
    },
}


def _window_state_forms() -> None:
    for target, spec in WINDOW_TARGETS.items():
        names = spec["names"]
        reply_label = spec["reply"]
        # Открыть.
        forms: list[str | tuple[str, str]] = []
        for name in names[:4]:
            forms.append(f"открой {name}")
            forms.append(f"опусти {name}")
        opened = "открытыми" if spec["plural"] else "открытым"
        forms += [f"полностью открой {names[0]}", f"сделай {names[0]} {opened}"]
        add_forms("body.windows", forms, {"target": target, "state": "open"}, f"Открываю {reply_label}", wrap=True)
        # Закрыть.
        forms = []
        for name in names[:4]:
            forms.append(f"закрой {name}")
            forms.append(f"подними {name}")
        closed = "закрытыми" if spec["plural"] else "закрытым"
        forms += [f"сделай {names[0]} {closed}"]
        add_forms("body.windows", forms, {"target": target, "state": "close"}, f"Закрываю {reply_label}", wrap=True)
        # Приоткрыть.
        forms = []
        for name in names[:3]:
            forms.append(f"приоткрой {name}")
            forms.append(f"слегка открой {name}")
        forms.append(f"проветри {names[0]}")
        add_forms("body.windows", forms, {"target": target, "state": "vent"}, f"Приоткрываю {reply_label}", wrap=True)

    # Естественные фразы «проветрить салон» для всех окон.
    add_forms(
        "body.windows",
        [
            "проветри салон",
            "проветри машину",
            "проветри авто",
            "давай проветрим салон",
            "открой окна немного",
            "приоткрой все окна для проветривания",
            "слегка приоткрой все окна",
            "открой все окна для воздуха",
        ],
        {"target": "windows", "state": "vent"},
        "Приоткрываю все окна",
        wrap=False,
    )

    # Проценты окон: только реально достижимые на Android 9 ступени.
    # Значения 10–70 и 90 округляются кодом до 0/20/80, поэтому не кладём их
    # в gold-разметку. Для люка и шторки шаг 10% задаётся ниже отдельно.
    for target, spec in WINDOW_TARGETS.items():
        name = spec["names"][0]
        reply_label = spec["reply"]
        for percent in (20, 80, 100):
            args = {"target": target, "state": "open", "percent": percent}
            reply = f"{reply_label.capitalize()}: {percent}%"
            forms = [
                f"открой {name} на {percent}%",
                f"опусти {name} на {percent}%",
            ]
            if percent == 100:
                forms += [f"открой {name} полностью", f"опусти {name} до конца"]
            add_forms("body.windows", forms, args, reply, wrap=True)
            if percent in (20, 80, 100):
                add("body.windows", f"открой {name} на {percent} процентов", args, reply, "explicit")


def build_body() -> None:
    _window_state_forms()

    # --- Люк -----------------------------------------------------------------
    sunroof_names = ["люк", "люк на крыше", "солнечный люк", "люк в крыше"]
    sunroof_open = [f"открой {n}" for n in sunroof_names] + [
        "сдвинь люк",
        "открой люк полностью",
        "сдвинь люк до конца",
    ]
    sunroof_close = [f"закрой {n}" for n in sunroof_names] + [
        "задвинь люк",
        "сдвинь люк обратно",
        "закрой люк полностью",
    ]
    sunroof_tilt = [f"приоткрой {n}" for n in sunroof_names] + [
        "наклони люк",
        "поставь люк на проветривание",
        "подними люк в режим проветривания",
        "открой люк на проветривание",
        "оставь люк приоткрытым",
    ]
    add_forms("body.sunroof", sunroof_open, {"target": "sunroof", "state": "open"}, "Открываю люк", wrap=True)
    add_forms("body.sunroof", sunroof_close, {"target": "sunroof", "state": "close"}, "Закрываю люк", wrap=True)
    add_forms("body.sunroof", sunroof_tilt, {"target": "sunroof", "state": "tilt"}, "Приоткрываю люк", wrap=True)
    add("body.sunroof", "можно открыть люк?", {"target": "sunroof", "state": "open"}, "Открываю люк", "request")
    add("body.sunroof", "можно закрыть люк?", {"target": "sunroof", "state": "close"}, "Закрываю люк", "request")
    for percent in range(10, 101, 10):
        args = {"target": "sunroof", "state": "open", "percent": percent}
        reply = f"Люк: {percent}%"
        forms = [f"открой люк на {percent}%", f"поставь люк на {percent}%"]
        if percent == 50:
            forms.append("открой люк наполовину")
        if percent == 100:
            forms.append("открой люк до конца")
        add_forms("body.sunroof", forms, args, reply, wrap=True)

    # --- Шторка люка ---------------------------------------------------------
    shade_names_acc = ["шторку люка", "солнцезащитную шторку", "шторку", "шторку от солнца"]
    shade_open = [f"открой {n}" for n in shade_names_acc] + [
        "раздвинь шторку",
        "отодвинь шторку",
        "убери шторку",
    ]
    shade_close = [f"закрой {n}" for n in shade_names_acc] + [
        "задвинь шторку",
        "выдвини шторку",
    ]
    shade_vent = [f"приоткрой {n}" for n in shade_names_acc] + [
        "слегка открой шторку",
        "открой шторку немного",
    ]
    add_forms("body.sunshade", shade_open, {"target": "sunshade", "state": "open"}, "Открываю шторку люка", wrap=True)
    add_forms("body.sunshade", shade_close, {"target": "sunshade", "state": "close"}, "Закрываю шторку люка", wrap=True)
    add_forms("body.sunshade", shade_vent, {"target": "sunshade", "state": "vent"}, "Приоткрываю шторку люка", wrap=True)
    add("body.sunshade", "можно открыть шторку люка?", {"target": "sunshade", "state": "open"}, "Открываю шторку люка", "request")
    add("body.sunshade", "можно закрыть шторку люка?", {"target": "sunshade", "state": "close"}, "Закрываю шторку люка", "request")
    for percent in range(10, 101, 10):
        args = {"target": "sunshade", "state": "open", "percent": percent}
        reply = f"Шторка люка: {percent}%"
        forms = [f"открой шторку люка на {percent}%", f"поставь шторку люка на {percent}%"]
        if percent == 50:
            forms.append("открой шторку люка наполовину")
        if percent == 100:
            forms.append("открой шторку люка до конца")
        add_forms("body.sunshade", forms, args, reply, wrap=True)

    # --- Зеркала -------------------------------------------------------------
    add_forms(
        "body.mirrors",
        [
            "сложи зеркала",
            "сложи боковые зеркала",
            "закрой зеркала",
            "убери зеркала",
            "сложи зеркала заднего вида",
        ],
        {"target": "mirrors", "state": "fold"},
        "Складываю зеркала",
        wrap=True,
    )
    add_forms(
        "body.mirrors",
        [
            "разложи зеркала",
            "разложи боковые зеркала",
            "открой зеркала",
            "раскрой зеркала",
            "верни зеркала в рабочее положение",
        ],
        {"target": "mirrors", "state": "unfold"},
        "Раскладываю зеркала",
        wrap=True,
    )
    add_forms(
        "body.mirrors",
        [
            "переключи зеркала",
            "поменяй положение зеркал",
            "переключи режим складывания зеркал",
            "смени положение боковых зеркал",
        ],
        {"target": "mirrors", "state": "toggle"},
        "Переключаю зеркала",
        wrap=True,
    )
    add("body.mirrors", "можно сложить зеркала?", {"target": "mirrors", "state": "fold"}, "Складываю зеркала", "request")
    add("body.mirrors", "можно разложить зеркала?", {"target": "mirrors", "state": "unfold"}, "Раскладываю зеркала", "request")

    # --- Багажник ------------------------------------------------------------
    trunk_forms = [
        "открой багажник",
        "открой крышку багажника",
        "подними багажник",
        "открой заднюю часть багажника",
        "закрой багажник",
        "закрой крышку багажника",
        "опусти багажник",
        "багажник открой",
        "багажник закрой",
    ]
    add_forms(
        "body.trunk",
        trunk_forms,
        {"target": "trunk", "state": "open_close"},
        "Команда багажнику отправлена",
        wrap=True,
    )
    add_forms(
        "body.trunk",
        [
            "останови багажник",
            "поставь багажник на паузу",
            "приостанови открытие багажника",
            "останови крышку багажника",
            "останови электробагажник",
        ],
        {"target": "trunk", "state": "pause"},
        "Движение багажника остановлено",
        wrap=True,
    )
    add_forms(
        "body.trunk",
        [
            ("можно открыть багажник?", "request"),
            ("можно закрыть багажник?", "request"),
        ],
        {"target": "trunk", "state": "open_close"},
        "Команда багажнику отправлена",
    )

    # --- Задняя ПТФ ----------------------------------------------------------
    add_forms(
        "body.rear_fog",
        [
            "включи заднюю противотуманку",
            "включи задний противотуманный фонарь",
            "включи заднюю птф",
            "включи противотуманку сзади",
            "включи задний противотуманный свет",
            "включи задние противотуманки",
        ],
        {"target": "rear_fog", "state": "on"},
        "Задняя ПТФ включена",
        wrap=True,
    )
    add_forms(
        "body.rear_fog",
        [
            "выключи заднюю противотуманку",
            "выключи задний противотуманный фонарь",
            "выключи заднюю птф",
            "отключи заднюю противотуманку",
            "выключи задний противотуманный свет",
            "выключи задние противотуманки",
        ],
        {"target": "rear_fog", "state": "off"},
        "Задняя ПТФ выключена",
        wrap=True,
    )
    add_forms(
        "body.rear_fog",
        [
            "переключи заднюю противотуманку",
            "переключи задний противотуманный фонарь",
            "переключи заднюю птф",
            "смени состояние задней противотуманки",
        ],
        {"target": "rear_fog", "state": "toggle"},
        "Задняя ПТФ переключена",
        wrap=True,
    )

    # --- Беспроводная зарядка ------------------------------------------------
    add_forms(
        "body.wireless_charging",
        [
            "включи беспроводную зарядку",
            "включи беспроводную зарядку телефона",
            "включи беспроводную зарядку в машине",
            "включи qi зарядку",
            "включи зарядку для телефона",
        ],
        {"target": "wireless_charging", "state": "on"},
        "Беспроводная зарядка включена",
        wrap=True,
    )
    add_forms(
        "body.wireless_charging",
        [
            "выключи беспроводную зарядку",
            "выключи беспроводную зарядку телефона",
            "отключи беспроводную зарядку в машине",
            "выключи qi зарядку",
            "выключи зарядку для телефона",
        ],
        {"target": "wireless_charging", "state": "off"},
        "Беспроводная зарядка выключена",
        wrap=True,
    )
    add_forms(
        "body.wireless_charging",
        [
            "переключи беспроводную зарядку",
            "переключи зарядку для телефона",
            "смени состояние беспроводной зарядки",
        ],
        {"target": "wireless_charging", "state": "toggle"},
        "Беспроводная зарядка переключена",
        wrap=True,
    )

    # --- Автоблокировка дверей ----------------------------------------------
    add_forms(
        "body.door_autolock",
        [
            "включи автоблокировку дверей",
            "включи автоматическую блокировку дверей",
            "включи автозамок дверей",
            "включи автоматическое запирание дверей",
            "включи блокировку дверей при движении",
            "сделай, чтобы двери блокировались сами",
        ],
        {"target": "door_autolock", "state": "on"},
        "Автоблокировка дверей включена",
        wrap=True,
    )
    add_forms(
        "body.door_autolock",
        [
            "выключи автоблокировку дверей",
            "отключи автоматическую блокировку дверей",
            "выключи автозамок дверей",
            "выключи автоматическое запирание дверей",
            "отключи блокировку дверей при движении",
            "не блокируй двери автоматически",
        ],
        {"target": "door_autolock", "state": "off"},
        "Автоблокировка дверей выключена",
        wrap=True,
    )
    add_forms(
        "body.door_autolock",
        [
            "переключи автоблокировку дверей",
            "переключи автоматическую блокировку дверей",
            "смени состояние автоблокировки дверей",
        ],
        {"target": "door_autolock", "state": "toggle"},
        "Автоблокировка дверей переключена",
        wrap=True,
    )

    # --- Режим мойки ---------------------------------------------------------
    add_forms(
        "body.car_wash_mode",
        [
            "включи режим мойки",
            "включи режим автомойки",
            "включи режим для мойки",
            "переведи машину в режим мойки",
            "переключи на режим мойки",
            "включи мойку",
        ],
        {"target": "car_wash_mode", "state": "on"},
        "Режим мойки включён",
        wrap=True,
    )
    add_forms(
        "body.car_wash_mode",
        [
            "выключи режим мойки",
            "отключи режим автомойки",
            "выключи режим для мойки",
            "выйди из режима мойки",
            "выключи мойку",
        ],
        {"target": "car_wash_mode", "state": "off"},
        "Режим мойки выключен",
        wrap=True,
    )
    add_forms(
        "body.car_wash_mode",
        [
            "переключи режим мойки",
            "смени состояние режима мойки",
        ],
        {"target": "car_wash_mode", "state": "toggle"},
        "Режим мойки переключён",
        wrap=True,
    )


def build_audio() -> None:
    add_forms(
        "audio.mute",
        [
            "выключи звук",
            "выключи звук полностью",
            "отключи звук",
            "поставь без звука",
            "без звука",
            "заглуши звук",
            "убери звук",
            "сделай тишину",
            "выключи звук на магнитоле",
            "выключи аудио",
            "включи беззвучный режим",
            "сделай беззвучно",
        ],
        {"action": "mute"},
        "Звук выключен",
        wrap=True,
    )
    add_forms(
        "audio.mute",
        [
            ("мне нужна тишина", "indirect"),
            ("можно без звука?", "request"),
            ("сделай потише, вообще без звука", "colloquial"),
        ],
        {"action": "mute"},
        "Звук выключен",
    )
    add_forms(
        "audio.unmute",
        [
            "включи звук",
            "верни звук",
            "включи звук обратно",
            "восстанови звук",
            "сними mute",
            "отключи беззвучный режим",
            "убери без звука",
            "включи аудио",
        ],
        {"action": "unmute"},
        "Звук включён",
        wrap=True,
    )
    add_forms(
        "audio.unmute",
        [("можно включить звук?", "request"), ("верни звук, пожалуйста", "polite")],
        {"action": "unmute"},
        "Звук включён",
    )

    add_forms(
        "audio.playback",
        [
            "включи музыку",
            "продолжи воспроизведение",
            "продолжи музыку",
            "возобнови воспроизведение",
            "возобнови музыку",
            "запусти музыку",
            "играй",
            "продолжи трек",
            "включи воспроизведение",
            "плей",
        ],
        {"action": "play"},
        "Продолжаю воспроизведение",
        wrap=True,
    )
    add_forms(
        "audio.playback",
        [
            "пауза",
            "поставь на паузу",
            "останови музыку",
            "приостанови воспроизведение",
            "выключи музыку",
            "стоп музыка",
            "останови воспроизведение",
            "сделай паузу",
            "приостанови музыку",
            "нажми паузу",
        ],
        {"action": "pause"},
        "Ставлю на паузу",
        wrap=True,
    )
    add_forms(
        "audio.playback",
        [
            "следующий трек",
            "следующая песня",
            "переключи трек",
            "переключи на следующий",
            "дальше",
            "мотай дальше",
            "след трек",
            "включи следующий трек",
            "переключи на следующую песню",
            "переключи на следующий трек",
            "поставь следующий трек",
        ],
        {"action": "next"},
        "Следующий трек",
        wrap=True,
    )
    add_forms(
        "audio.playback",
        [
            "предыдущий трек",
            "предыдущая песня",
            "верни предыдущий трек",
            "переключи на предыдущий",
            "трек назад",
            "верни предыдущую песню",
            "поставь предыдущий трек",
            "переключи на предыдущую песню",
            "предыдущая",
        ],
        {"action": "prev"},
        "Предыдущий трек",
        wrap=True,
    )
    add("audio.playback", "можно переключить на следующий трек?", {"action": "next"}, "Следующий трек", "request")
    add("audio.playback", "можно поставить на паузу?", {"action": "pause"}, "Ставлю на паузу", "request")
    add("audio.playback", "можно продолжить музыку?", {"action": "play"}, "Продолжаю воспроизведение", "request")

    # --- Абсолютная громкость канала ----------------------------------------
    volume_domains = {
        "media": range(0, 31),
        "navi": range(0, 11),
        "phone": range(1, 31),
        "voice": range(2, 11),
    }
    volume_labels = {
        "media": "медиа",
        "navi": "навигации",
        "phone": "звонков",
        "voice": "голоса",
    }
    for channel, values in volume_domains.items():
        for volume in values:
            reply = f"Громкость {volume_labels[channel]}: {volume}"
            if channel == "media":
                forms = [
                    f"громкость {volume}",
                    f"звук на {volume}",
                    f"поставь громкость на {volume}",
                    f"громкость музыки {volume}",
                    f"сделай громкость {volume}",
                ]
            elif channel == "navi":
                forms = [
                    f"громкость навигации {volume}",
                    f"громкость навигатора {volume}",
                    f"навигатор на {volume}",
                    f"сделай навигатор на {volume}",
                    f"громкость подсказок {volume}",
                    f"навигационные подсказки на {volume}",
                ]
            elif channel == "phone":
                forms = [
                    f"громкость звонков {volume}",
                    f"звонки на {volume}",
                    f"телефон на {volume}",
                    f"громкость телефона {volume}",
                    f"сделай звонки на {volume}",
                ]
            else:
                forms = [
                    f"громкость ассистента {volume}",
                    f"голос ассистента на {volume}",
                    f"голос на {volume}",
                    f"громкость голоса {volume}",
                    f"сделай голос на {volume}",
                ]
            add_forms(
                "audio.volume_set",
                forms,
                {"channel": channel, "volume": volume},
                reply,
                wrap=True,
            )

    # Максимумы/минимумы каналов.
    volume_extremes = [
        ("media", 30, ["громкость на максимум", "звук на максимум", "громкость на всю", "выкрути громкость на максимум", "сделай громкость на максимум"]),
        ("media", 0, ["громкость на минимум", "звук на минимум", "сделай громкость на минимум"]),
        ("navi", 10, ["громкость навигации на максимум", "навигатор на максимум", "навигацию на максимум"]),
        ("navi", 0, ["громкость навигации на минимум", "навигатор на минимум"]),
        ("phone", 30, ["громкость звонков на максимум", "звонки на максимум"]),
        ("phone", 1, ["громкость звонков на минимум", "звонки на минимум"]),
        ("voice", 10, ["громкость ассистента на максимум", "голос на максимум"]),
        ("voice", 2, ["громкость ассистента на минимум", "голос на минимум"]),
    ]
    for channel, volume, forms in volume_extremes:
        add_forms(
            "audio.volume_set",
            forms,
            {"channel": channel, "volume": volume},
            f"Громкость {volume_labels[channel]}: {volume}",
            wrap=True,
        )

    # --- Громкость на шаг ----------------------------------------------------
    media_louder = [
        "громче",
        "сделай громче",
        "прибавь звук",
        "прибавь громкость",
        "увеличь громкость",
        "сделай погромче",
        "добавь звука",
        "звук громче",
        "сделай музыку громче",
    ]
    media_quieter = [
        "тише",
        "сделай тише",
        "убавь звук",
        "убавь громкость",
        "уменьши громкость",
        "сделай потише",
        "сбавь громкость",
        "звук тише",
        "сделай музыку тише",
    ]
    add_forms("audio.volume_delta", media_louder, {"channel": "media", "delta": 3}, "Делаю громче", wrap=True)
    add_forms("audio.volume_delta", media_quieter, {"channel": "media", "delta": -3}, "Делаю тише", wrap=True)
    add(
        "audio.volume_delta",
        "можно громче?",
        {"channel": "media", "delta": 3},
        "Делаю громче",
        "request",
    )
    add(
        "audio.volume_delta",
        "можно потише?",
        {"channel": "media", "delta": -3},
        "Делаю тише",
        "request",
    )

    for delta in range(1, 11):
        add_forms(
            "audio.volume_delta",
            [
                f"сделай громче на {delta}",
                f"прибавь громкость на {delta}",
                f"увеличь звук на {delta}",
                f"сделай на {delta} громче",
            ],
            {"channel": "media", "delta": delta},
            f"Громче на {delta}",
            wrap=True,
        )
        add_forms(
            "audio.volume_delta",
            [
                f"сделай тише на {delta}",
                f"убавь громкость на {delta}",
                f"уменьши звук на {delta}",
                f"сделай на {delta} тише",
            ],
            {"channel": "media", "delta": -delta},
            f"Тише на {delta}",
            wrap=True,
        )
        for channel, channel_word, reply_more, reply_less in (
            ("navi", "навигации", "Навигация громче", "Навигация тише"),
            ("phone", "звонков", "Звонки громче", "Звонки тише"),
            ("voice", "ассистента", "Голос громче", "Голос тише"),
        ):
            add(
                "audio.volume_delta",
                f"прибавь громкость {channel_word} на {delta}",
                {"channel": channel, "delta": delta},
                f"Громче на {delta}",
                "imperative",
            )
            add(
                "audio.volume_delta",
                f"убавь громкость {channel_word} на {delta}",
                {"channel": channel, "delta": -delta},
                f"Тише на {delta}",
                "imperative",
            )

    channel_delta_defaults = {
        "navi": (
            ["навигатор громче", "сделай навигацию громче", "прибавь громкость навигации", "увеличь громкость подсказок"],
            ["навигатор тише", "сделай навигацию тише", "убавь громкость навигации", "сделай подсказки тише"],
        ),
        "phone": (
            ["звонки громче", "сделай звонки громче", "прибавь громкость звонков", "телефон громче"],
            ["звонки тише", "сделай звонки тише", "убавь громкость звонков", "телефон потише"],
        ),
        "voice": (
            ["голос ассистента громче", "сделай голос громче", "прибавь громкость ассистента"],
            ["голос ассистента тише", "сделай ассистента тише", "убавь громкость голоса", "ассистент потише"],
        ),
    }
    for channel, (louder, quieter) in channel_delta_defaults.items():
        add_forms("audio.volume_delta", louder, {"channel": channel, "delta": 3}, "Делаю громче", wrap=True)
        add_forms("audio.volume_delta", quieter, {"channel": channel, "delta": -3}, "Делаю тише", wrap=True)


def build_display() -> None:
    for brightness in range(1, 11):
        reply = f"Яркость: {brightness}"
        forms = [
            f"яркость {brightness}",
            f"яркость экрана {brightness}",
            f"поставь яркость на {brightness}",
            f"сделай яркость {brightness}",
            f"установи яркость экрана {brightness}",
        ]
        add_forms(
            "display.brightness_set",
            forms,
            {"brightness": brightness},
            reply,
            wrap=True,
        )
    add_forms(
        "display.brightness_set",
        ["яркость на максимум", "сделай яркость на максимум", "яркость экрана на максимум"],
        {"brightness": 10},
        "Яркость: 10",
        wrap=True,
    )
    add_forms(
        "display.brightness_set",
        ["яркость на минимум", "сделай яркость на минимум"],
        {"brightness": 1},
        "Яркость: 1",
        wrap=True,
    )

    add_forms(
        "display.brightness_delta",
        ["ярче", "сделай ярче", "поярче", "прибавь яркость", "подними яркость", "сделай экран ярче"],
        {"delta": 2},
        "Делаю ярче",
        wrap=True,
    )
    add_forms(
        "display.brightness_delta",
        ["темнее", "сделай темнее", "потемнее", "убавь яркость", "опусти яркость", "сделай экран темнее"],
        {"delta": -2},
        "Делаю темнее",
        wrap=True,
    )
    add_forms(
        "display.brightness_delta",
        [
            ("экран слишком тусклый, прибавь яркость", "indirect"),
            ("плохо видно, прибавь яркость", "indirect"),
        ],
        {"delta": 2},
        "Делаю ярче",
    )
    add_forms(
        "display.brightness_delta",
        [
            ("экран слишком яркий, убавь яркость", "indirect"),
            ("слишком светло от экрана, убавь яркость", "indirect"),
            ("слишком ярко, убавь яркость экрана", "indirect"),
        ],
        {"delta": -2},
        "Делаю темнее",
    )
    for delta in (1, 2, 3, 4, 5):
        add_forms(
            "display.brightness_delta",
            [
                f"прибавь яркость на {delta}",
                f"сделай ярче на {delta}",
                f"увеличь яркость на {delta}",
                f"подними яркость на {delta}",
            ],
            {"delta": delta},
            f"Ярче на {delta}",
            wrap=True,
        )
        add_forms(
            "display.brightness_delta",
            [
                f"убавь яркость на {delta}",
                f"сделай темнее на {delta}",
                f"уменьши яркость на {delta}",
                f"опусти яркость на {delta}",
            ],
            {"delta": -delta},
            f"Темнее на {delta}",
            wrap=True,
        )
    add("display.brightness_delta", "можно поярче?", {"delta": 2}, "Делаю ярче", "request")
    add(
        "display.brightness_delta",
        "можно потемнее?",
        {"delta": -2},
        "Делаю темнее",
        "request",
    )

    add_forms(
        "display.theme",
        [
            "включи тёмную тему",
            "включи темную тему",
            "переключи на тёмную тему",
            "переключи на темную тему",
            "включи ночной режим",
            "поставь тёмную тему",
            "сделай тему тёмной",
            "включи тёмное оформление",
            "ночной режим",
        ],
        {"theme": "dark"},
        "Тёмная тема",
        wrap=True,
    )
    add_forms(
        "display.theme",
        [
            "включи светлую тему",
            "переключи на светлую тему",
            "включи дневной режим",
            "поставь светлую тему",
            "сделай тему светлой",
            "включи светлое оформление",
            "дневной режим",
        ],
        {"theme": "light"},
        "Светлая тема",
        wrap=True,
    )
    add_forms(
        "display.theme",
        [
            "переключи тему",
            "поменяй тему",
            "смени тему",
            "переключи оформление",
            "смени оформление",
            "поменяй тему интерфейса",
        ],
        {"theme": "toggle"},
        "Тема переключена",
        wrap=True,
    )

    add_forms(
        "display.screen_off",
        [
            "выключи экран",
            "погаси экран",
            "отключи дисплей",
            "потуши экран",
            "выключи дисплей",
            "сделай экран чёрным",
            "переведи экран в спящий режим",
        ],
        {"screen_off": True},
        "Выключаю экран",
        wrap=True,
    )
    add_forms(
        "display.screen_off",
        [
            ("можно выключить экран?", "request"),
            ("экран мешает, погаси", "indirect"),
        ],
        {"screen_off": True},
        "Выключаю экран",
    )

    combined = [
        ("поставь яркость 4 и включи тёмную тему", {"brightness": 4, "theme": "dark"}, "Экран обновлён"),
        ("включи тёмную тему и яркость на 3", {"brightness": 3, "theme": "dark"}, "Экран обновлён"),
        ("сделай тему светлой и яркость 7", {"brightness": 7, "theme": "light"}, "Экран обновлён"),
        ("прибавь яркость на 2 и переключи тему", {"delta": 2, "theme": "toggle"}, "Экран обновлён"),
        ("яркость 5, ночной режим", {"brightness": 5, "theme": "dark"}, "Экран обновлён"),
        ("поставь яркость на 7 и переключи на светлую тему", {"brightness": 7, "theme": "light"}, "Экран обновлён"),
        ("сделай яркость 6 и включи дневной режим", {"brightness": 6, "theme": "light"}, "Экран обновлён"),
        ("убавь яркость на 1 и включи ночную тему", {"delta": -1, "theme": "dark"}, "Экран обновлён"),
        ("включи тёмную тему и поставь яркость 4", {"brightness": 4, "theme": "dark"}, "Экран обновлён"),
    ]
    for text, args, reply in combined:
        add("display.combined", text, args, reply, "complex")


def build_camera() -> None:
    add_forms(
        "camera.avm360",
        [
            "открой камеры 360",
            "включи камеры 360",
            "включи камеру 360",
            "открой круговой обзор",
            "покажи круговой обзор",
            "включи обзор 360",
            "открой обзор 360",
            "включи камеры кругового обзора",
            "открой камеры кругового обзора",
            "покажи камеры 360",
            "включи avm",
            "открой avm",
            "включи камеру",
            "открой камеру",
            "камеры 360",
        ],
        {"mode": "avm_360"},
        "Открываю камеры 360",
        wrap=True,
    )
    add_forms(
        "camera.avm360",
        [
            "переключи камеры",
            "смени вид камер",
            "переключи вид камер 360",
            "переключи камеры 360",
        ],
        {"mode": "toggle"},
        "Открываю камеры 360",
        wrap=True,
    )
    add_forms(
        "camera.avm360",
        [("можно открыть камеры 360?", "request"), ("покажи, что вокруг машины", "indirect")],
        {"mode": "avm_360"},
        "Открываю камеры 360",
    )


APP_SPECS = [
    {
        "query": "Яндекс Навигатор",
        "nom": "Яндекс Навигатор",
        "spoken": ["Яндекс Навигатор", "навигатор", "Яндекс Нави", "Yandex Navi"],
    },
    {
        "query": "Яндекс Карты",
        "nom": "Яндекс Карты",
        "spoken": ["Яндекс Карты", "карты", "Яндекс.Карты"],
    },
    {
        "query": "Яндекс Музыка",
        "nom": "Яндекс Музыка",
        "spoken": ["Яндекс Музыку", "музыку Яндекса"],
    },
    {
        "query": "2ГИС",
        "nom": "2ГИС",
        "spoken": ["2ГИС", "2 ГИС", "ДубльГИС", "два гис"],
    },
    {
        "query": "YouTube",
        "nom": "YouTube",
        "spoken": ["YouTube", "Ютуб", "Ютюб"],
    },
    {
        "query": "Кинопоиск",
        "nom": "Кинопоиск",
        "spoken": ["Кинопоиск"],
    },
    {
        "query": "VK Видео",
        "nom": "VK Видео",
        "spoken": ["VK Видео", "ВК Видео", "vk video"],
    },
    {
        "query": "ВКонтакте",
        "nom": "ВКонтакте",
        "spoken": ["ВКонтакте", "ВК"],
    },
    {
        "query": "Telegram",
        "nom": "Telegram",
        "spoken": ["Telegram", "Телеграм", "Телеграмм", "ТГ"],
    },
    {
        "query": "WhatsApp",
        "nom": "WhatsApp",
        "spoken": ["WhatsApp", "Ватсап", "Вотсап"],
    },
    {
        "query": "Браузер",
        "nom": "браузер",
        "spoken": ["браузер"],
    },
    {
        "query": "Яндекс Браузер",
        "nom": "Яндекс Браузер",
        "spoken": ["Яндекс Браузер"],
    },
    {
        "query": "Chrome",
        "nom": "Chrome",
        "spoken": ["Chrome", "Хром"],
    },
    {
        "query": "Радио",
        "nom": "Радио",
        "spoken": ["радио"],
    },
    {
        "query": "Настройки",
        "nom": "Настройки",
        "spoken": ["настройки", "настройки системы"],
    },
]


def build_apps() -> None:
    for spec in APP_SPECS:
        query = spec["query"]
        nom = spec["nom"]
        reply = f"Открываю приложение «{query}»"
        for spoken in spec["spoken"]:
            forms = [
                f"открой {spoken}",
                f"запусти {spoken}",
                f"включи {spoken}",
                f"зайди в {spoken}",
            ]
            add_forms("open_app", forms, {"query": query}, reply, wrap=True)
        add_forms(
            "open_app",
            [
                f"открой приложение {nom}",
                f"запусти приложение {nom}",
            ],
            {"query": query},
            reply,
            wrap=True,
        )
        add_forms(
            "open_app",
            [
                (f"можно открыть {spec['spoken'][0]}?", "request"),
                (f"можешь открыть {spec['spoken'][0]}?", "request"),
            ],
            {"query": query},
            reply,
        )


NAV_PLACES = [
    {
        "query": "Дом",
        "forms": [
            "поехали домой",
            "вези домой",
            "построй маршрут до дома",
            "проложи путь домой",
            "навигатор до дома",
            "направь меня домой",
            "едем домой",
            "отвези меня домой",
            "давай домой",
            "строим маршрут до дома",
            "проложи маршрут до дома",
            "домой",
        ],
    },
    {
        "query": "Работа",
        "forms": [
            "поехали на работу",
            "построй маршрут на работу",
            "навигатор на работу",
            "едем на работу",
            "направь на работу",
            "проложи путь на работу",
            "отвези меня на работу",
            "давай на работу",
            "проложи маршрут на работу",
            "на работу",
            "мне на работу",
        ],
    },
    {
        "query": "Дача",
        "forms": [
            "поехали на дачу",
            "маршрут до дачи",
            "навигатор на дачу",
            "едем на дачу",
            "проложи путь на дачу",
            "на дачу",
            "отвези меня на дачу",
            "построй маршрут на дачу",
            "направь на дачу",
            "давай на дачу",
        ],
    },
    {
        "query": "Аэропорт",
        "forms": [
            "поехали в аэропорт",
            "маршрут до аэропорта",
            "навигатор в аэропорт",
            "едем в аэропорт",
            "проложи путь в аэропорт",
            "в аэропорт",
            "отвези меня в аэропорт",
            "построй маршрут до аэропорта",
            "направь в аэропорт",
            "давай в аэропорт",
        ],
    },
    {
        "query": "Вокзал",
        "forms": [
            "поехали на вокзал",
            "маршрут до вокзала",
            "навигатор на вокзал",
            "едем на вокзал",
            "проложи путь до вокзала",
            "на вокзал",
            "отвези меня на вокзал",
            "построй маршрут на вокзал",
            "направь на вокзал",
        ],
    },
    {
        "query": "Спортзал",
        "forms": [
            "поехали в спортзал",
            "маршрут в спортзал",
            "навигатор в спортзал",
            "едем в спортзал",
            "проложи путь в спортзал",
            "в спортзал",
            "отвези меня в спортзал",
            "направь в спортзал",
            "мне в спортзал",
        ],
    },
    {
        "query": "ТЦ",
        "forms": [
            "поехали в тц",
            "маршрут до тц",
            "навигатор в тц",
            "едем в тц",
            "проложи путь в тц",
            "отвези меня в тц",
            "в тц",
            "построй маршрут в тц",
        ],
    },
    {
        "query": "Парк",
        "forms": [
            "поехали в парк",
            "маршрут до парка",
            "навигатор в парк",
            "едем в парк",
            "проложи путь в парк",
            "в парк",
            "отвези меня в парк",
            "направь в парк",
        ],
    },
]


def build_navigation() -> None:
    requests = {
        "Дом": "можно построить маршрут до дома?",
        "Работа": "можно построить маршрут на работу?",
        "Дача": "можно построить маршрут на дачу?",
        "Аэропорт": "можно построить маршрут до аэропорта?",
        "Вокзал": "можно построить маршрут до вокзала?",
        "Спортзал": "можно построить маршрут до спортзала?",
        "ТЦ": "можно построить маршрут до ТЦ?",
        "Парк": "можно построить маршрут до парка?",
    }
    for spec in NAV_PLACES:
        query = spec["query"]
        reply = f"Строю маршрут: {query}"
        add_forms("navigate_to", spec["forms"], {"query": query}, reply, wrap=True)
        add(
            "navigate_to",
            requests[query],
            {"query": query},
            reply,
            "request",
        )
    # Полезные короткие формы без предлога «до».
    add("navigate_to", "навигатор, домой", {"query": "Дом"}, "Строю маршрут: Дом", "elliptical")
    add("navigate_to", "навигатор, на работу", {"query": "Работа"}, "Строю маршрут: Работа", "elliptical")
    add("navigate_to", "навигатор, в аэропорт", {"query": "Аэропорт"}, "Строю маршрут: Аэропорт", "elliptical")


PHONE_CONTACTS = [
    {"query": "Мама", "dat": "маме", "instr": "мамой", "acc": "маму"},
    {"query": "Папа", "dat": "папе", "instr": "папой", "acc": "папу"},
    {"query": "Жена", "dat": "жене", "instr": "женой", "acc": "жену"},
    {"query": "Муж", "dat": "мужу", "instr": "мужем", "acc": "мужа"},
    {"query": "Дима", "dat": "Диме", "instr": "Димой", "acc": "Диму"},
    {"query": "Анна", "dat": "Анне", "instr": "Анной", "acc": "Анну"},
    {"query": "Сергей", "dat": "Сергею", "instr": "Сергеем", "acc": "Сергея"},
    {"query": "Автосервис", "dat": "автосервису", "instr": "автосервисом", "acc": None},
]


def build_phone() -> None:
    for spec in PHONE_CONTACTS:
        query = spec["query"]
        reply = f"Звоню: {query}"
        forms = [
            f"позвони {spec['dat']}",
            f"набери {spec['dat']}",
            f"соедини меня с {spec['instr']}",
            f"свяжи меня с {spec['instr']}",
            f"позвони {spec['dat']} по телефону",
        ]
        if spec["acc"]:
            forms.append(f"вызови {spec['acc']}")
        if query == "Автосервис":
            forms[0:0] = ["позвони в автосервис"]
        add_forms("call_contact", forms, {"query": query}, reply, wrap=True)
        add_forms(
            "call_contact",
            [
                (f"можно позвонить {spec['dat']}?", "request"),
                (f"можешь позвонить {spec['dat']}?", "request"),
            ],
            {"query": query},
            reply,
        )


def build_fallback() -> None:
    reply_only = [
        ("привет", "Привет! Чем помочь?"),
        ("здравствуй", "Здравствуйте! Чем помочь?"),
        ("добрый день", "Добрый день! Чем помочь?"),
        ("доброе утро", "Доброе утро! Чем помочь?"),
        ("добрый вечер", "Добрый вечер! Чем помочь?"),
        ("спасибо", "Пожалуйста, обращайтесь!"),
        ("спасибо большое", "Пожалуйста, обращайтесь!"),
        ("благодарю", "Пожалуйста, обращайтесь!"),
        ("как дела", "Всё хорошо, готов помочь."),
        ("как ты", "У меня всё хорошо."),
        ("кто ты", "Я голосовой ассистент автомобиля."),
        ("как тебя зовут", "Я голосовой ассистент автомобиля."),
        ("что ты умеешь", "Управляю климатом, окнами, медиа, ассистентами."),
        ("помощь", "Скажите команду, например: «включи климат»."),
        ("отмена", "Хорошо, готов помочь."),
        ("ничего", "Хорошо, готов помочь."),
    ]
    for text, reply in reply_only:
        add("reply_only", text, {}, reply, "smalltalk")

    delegate = [
        "какая сегодня погода",
        "погода в Москве",
        "какая погода в Санкт-Петербурге",
        "какие сегодня новости",
        "что нового в мире",
        "расскажи анекдот",
        "кто выиграл матч вчера",
        "сколько стоит доллар",
        "что приготовить на ужин",
        "найди рецепт борща",
        "где находится ближайшая аптека",
        "где ближайшая заправка",
        "переведи слово hello",
        "который час",
        "сколько будет два плюс два",
        "что такое чёрная дыра",
        "расскажи интересный факт о космосе",
        "посоветуй фильм на вечер",
        "кто написал войну и мир",
        "как выучить английский язык",
    ]
    for text in delegate:
        add("delegate_to_cloud", text, {"query": text}, "Передаю запрос в облако", "cloud")


# ---------------------------------------------------------------------------
# Проверка и экспорт
# ---------------------------------------------------------------------------

TOOLS = {item["tool"] for item in INTENT_DEFS}
STYLES = {
    "imperative": "Прямая команда в повелительном наклонении.",
    "polite": "Команда с «пожалуйста» или «будь добр».",
    "request": "Вопросительная просьба: «можно…?», «можешь…?».",
    "colloquial": "Разговорная форма: «слушай», «вруби», «давай».",
    "indirect": "Желание или состояние вместо приказа: «мне жарко», «лобовое запотело».",
    "elliptical": "Короткая/назывная форма без глагола: «температура 22», «ночной режим».",
    "explicit": "Явная форма с числительным словом или необычной записью.",
    "complex": "Один вызов инструмента с несколькими аргументами.",
    "smalltalk": "Нейтральная реплика без управления автомобилем.",
    "cloud": "Вопрос вне домена автомобиля.",
}

DOMAINS = {
    "temperature_c": {"type": "number", "min": 16, "max": 30, "step": 0.5},
    "temp_delta_c": {"type": "number", "min": -5, "max": 5, "exclude": [0]},
    "fan_speed": {"type": "integer", "min": 1, "max": 8},
    "seat_heat": {"type": "integer", "min": 0, "max": 3},
    "seat_vent": {"type": "integer", "min": 0, "max": 3, "seats": ["fl", "fr", "front"]},
    "window_percent": {"type": "integer", "min": 0, "max": 100, "dataset_values": [20, 80, 100]},
    "audio_volume": {
        "media": {"min": 0, "max": 30},
        "phone": {"min": 1, "max": 30},
        "navi": {"min": 0, "max": 10},
        "voice": {"min": 2, "max": 10},
    },
    "audio_delta": {"type": "integer", "min": -10, "max": 10, "exclude": [0]},
    "brightness": {"type": "integer", "min": 1, "max": 10},
    "brightness_delta": {"type": "integer", "min": -5, "max": 5, "exclude": [0]},
}

KNOWN_CAVEATS = [
    {
        "id": "single_tool_call",
        "text": "Один ответ TOOL_CALL_GBNF содержит один инструмент; совмещать можно только аргументы одного инструмента (интенты *.combined).",
    },
    {
        "id": "esc_off_state_inverted",
        "text": "Для adas.esc_off state=on включает переключатель ESC OFF (отключает стабилизацию); «включи ESP» → state=off.",
    },
    {
        "id": "trunk_is_toggle",
        "text": "body.trunk.state=open_close — переключатель; отдельного open/close нет. Guard: скорость ≤ 2 км/ч и P (если trunkRequirePark).",
    },
    {
        "id": "play_pause_toggle",
        "text": "В AssistantTools action=play и action=pause оба вызывают SharedMediaControlService.playPause, то есть переключают воспроизведение.",
    },
    {
        "id": "defrost_shared_property",
        "text": "climate.front_defrost и climate.rear_defrost пишут один HVAC_DEFROSTER_SWITCH; ac использует тот же HVAC_POWER, что power.",
    },
    {
        "id": "open_camera_mode_ignored",
        "text": "open_camera.mode не влияет на запуск: и avm_360, и toggle открывают com.mengbo.avm.",
    },
    {
        "id": "percent_quantization",
        "text": "Окна: Android 9 использует 0/20/80/100%. На Android 10 state имеет приоритет над percent: percent-строки датасета (state=open) откроют окно полностью. Люк и шторка — шаг 10%.",
    },
    {
        "id": "saved_presets_only",
        "text": "navigate_to и call_contact работают только по сохранённым пресетам; примеры названий в датасете нужно заменить на реальные.",
    },
    {
        "id": "volume_channel_ranges",
        "text": "Границы громкости: media 0..30, phone 1..30, navi 0..10, voice 2..10. В SYSTEM_PROMPT указан общий 0..30.",
    },
    {
        "id": "cloud_not_configured",
        "text": "delegate_to_cloud возвращает CloudDelegation, но текущий UnconfiguredAssistantCloudFallback не настроен.",
    },
    {
        "id": "screen_off_one_way",
        "text": "set_display screen_off=true только выключает экран; обратного действия в инструменте нет.",
    },
    {
        "id": "no_read_tools",
        "text": "Статусные вопросы не размечены: read-инструментов в AssistantTools нет, снимок состояния в промпте ограничен.",
    },
    {
        "id": "fast_path_precedes_llm",
        "text": "AssistantOrchestrator всегда вызывает AssistantFastPathRouter до LLM. Для части коротких фраз он сейчас возвращает другой args (дробные температуры, числовые шаги громкости/яркости, часть окон и обогревов, «подруливание» как «руль»). Датасет — целевой контракт AssistantTools; при использовании с текущим роутером отключайте/исправляйте fast path или исключайте конфликтующие фразы.",
    },
]


def _is_number(value: Any) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def _is_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def validate_args(tool: str, args: Any) -> list[str]:
    errors: list[str] = []
    if not isinstance(args, dict):
        return [f"args не объект: {args!r}"]
    keys = set(args)

    if tool == "set_climate":
        allowed = {
            "power",
            "ac",
            "auto",
            "sync",
            "recirc",
            "front_defrost",
            "rear_defrost",
            "windscreen_heat",
            "pm25",
            "driver_temp",
            "pass_temp",
            "temp_delta",
            "fan_speed",
            "fan_dir",
        }
        if not keys:
            errors.append("set_climate: пустые args")
        if keys - allowed:
            errors.append(f"set_climate: лишние аргументы {keys - allowed}")
        for key in ("power", "ac", "auto", "sync", "recirc", "front_defrost", "rear_defrost", "windscreen_heat", "pm25"):
            if key in args and args[key] not in ("on", "off", "toggle"):
                errors.append(f"set_climate.{key}: {args[key]!r}")
        for key in ("driver_temp", "pass_temp"):
            if key in args:
                value = args[key]
                if not _is_number(value) or not (16 <= value <= 30) or (value * 2) % 1 != 0:
                    errors.append(f"set_climate.{key}: {value!r} вне 16..30/0.5")
        if "temp_delta" in args:
            value = args["temp_delta"]
            if not _is_number(value) or not (-5 <= value <= 5) or value == 0:
                errors.append(f"set_climate.temp_delta: {value!r}")
        if "fan_speed" in args:
            value = args["fan_speed"]
            if not _is_int(value) or not (1 <= value <= 8):
                errors.append(f"set_climate.fan_speed: {value!r}")
        if "fan_dir" in args and args["fan_dir"] not in ("face", "foot", "face_foot", "defrost", "defrost_foot"):
            errors.append(f"set_climate.fan_dir: {args['fan_dir']!r}")

    elif tool == "set_heating":
        allowed = {"steering_wheel", "seat", "heat", "vent"}
        if not keys:
            errors.append("set_heating: пустые args")
        if keys - allowed:
            errors.append(f"set_heating: лишние аргументы {keys - allowed}")
        if "steering_wheel" in args and args["steering_wheel"] not in ("on", "off", "toggle"):
            errors.append(f"set_heating.steering_wheel: {args['steering_wheel']!r}")
        if "seat" in args and args["seat"] not in ("fl", "fr", "rl", "rr", "front", "all"):
            errors.append(f"set_heating.seat: {args['seat']!r}")
        if ("heat" in args or "vent" in args) and "seat" not in args:
            errors.append("set_heating: heat/vent без seat")
        if "heat" in args:
            value = args["heat"]
            if not _is_int(value) or not (0 <= value <= 3):
                errors.append(f"set_heating.heat: {value!r}")
        if "vent" in args:
            value = args["vent"]
            if not _is_int(value) or not (0 <= value <= 3):
                errors.append(f"set_heating.vent: {value!r}")
            if args.get("seat") not in ("fl", "fr", "front"):
                errors.append("set_heating: вентиляция задних сидений не поддерживается")

    elif tool == "set_drive_mode":
        if set(args) != {"mode"} or args.get("mode") not in (
            "eco",
            "normal",
            "sport",
            "snow",
            "mud",
            "sand",
            "smart",
        ):
            errors.append(f"set_drive_mode: {args!r}")

    elif tool == "set_adas":
        targets = {
            "parking_radar",
            "avh",
            "hdc",
            "esc_off",
            "fcw",
            "bsd",
            "dow",
            "ldw",
            "lka",
            "hma",
        }
        if set(args) != {"target", "state"}:
            errors.append(f"set_adas: неверный набор аргументов {args!r}")
        elif args["target"] not in targets or args["state"] not in ("on", "off", "toggle"):
            errors.append(f"set_adas: {args!r}")

    elif tool == "set_body":
        targets = {
            "window_fl",
            "window_fr",
            "window_rl",
            "window_rr",
            "windows",
            "windows_front",
            "windows_rear",
            "sunroof",
            "sunshade",
            "mirrors",
            "trunk",
            "rear_fog",
            "wireless_charging",
            "door_autolock",
            "car_wash_mode",
        }
        target = args.get("target")
        state = args.get("state")
        if target not in targets:
            errors.append(f"set_body.target: {target!r}")
        else:
            allowed_keys = {"target", "state"}
            if target in {"window_fl", "window_fr", "window_rl", "window_rr", "windows", "windows_front", "windows_rear", "sunroof", "sunshade"}:
                allowed_keys.add("percent")
            if keys - allowed_keys:
                errors.append(f"set_body: лишние аргументы {keys - allowed_keys}")
            if "percent" in args:
                if not _is_int(args["percent"]) or not (0 <= args["percent"] <= 100):
                    errors.append(f"set_body.percent: {args['percent']!r}")
            if target.startswith("window"):
                if state not in ("open", "close", "vent"):
                    errors.append(f"set_body {target}: state {state!r}")
            elif target == "sunroof":
                if state not in ("open", "close", "tilt"):
                    errors.append(f"set_body.sunroof: state {state!r}")
            elif target == "sunshade":
                if state not in ("open", "close", "vent"):
                    errors.append(f"set_body.sunshade: state {state!r}")
            elif target == "mirrors":
                if state not in ("fold", "unfold", "toggle"):
                    errors.append(f"set_body.mirrors: state {state!r}")
            elif target == "trunk":
                if state not in ("open_close", "pause"):
                    errors.append(f"set_body.trunk: state {state!r}")
            elif target in ("rear_fog", "wireless_charging", "door_autolock", "car_wash_mode"):
                if state not in ("on", "off", "toggle"):
                    errors.append(f"set_body.{target}: state {state!r}")

    elif tool == "set_audio":
        channel_ranges = {"media": (0, 31), "phone": (1, 31), "navi": (0, 10), "voice": (2, 10)}
        if "action" in args:
            if set(args) != {"action"} or args["action"] not in ("mute", "unmute", "play", "pause", "next", "prev"):
                errors.append(f"set_audio.action: {args!r}")
        else:
            allowed = {"channel", "volume", "delta"}
            if keys - allowed or "channel" not in args or "volume" not in args and "delta" not in args:
                errors.append(f"set_audio: неверный набор {args!r}")
            elif args.get("channel") not in channel_ranges:
                errors.append(f"set_audio.channel: {args.get('channel')!r}")
            else:
                low, high = channel_ranges[args["channel"]]
                if "volume" in args:
                    if "delta" in args or not _is_int(args["volume"]) or not (low <= args["volume"] <= high):
                        errors.append(f"set_audio.volume: {args['volume']!r} / {args['channel']}")
                if "delta" in args:
                    if not _is_int(args["delta"]) or not (-10 <= args["delta"] <= 10) or args["delta"] == 0:
                        errors.append(f"set_audio.delta: {args['delta']!r}")

    elif tool == "set_display":
        allowed = {"brightness", "delta", "theme", "screen_off"}
        if keys - allowed:
            errors.append(f"set_display: лишние аргументы {keys - allowed}")
        if args.get("screen_off") is True:
            if keys != {"screen_off"}:
                errors.append("set_display.screen_off: должен быть единственным аргументом")
        else:
            if "screen_off" in args:
                errors.append(f"set_display.screen_off: {args['screen_off']!r}")
            if not keys:
                errors.append("set_display: пустые args")
            if "brightness" in args:
                value = args["brightness"]
                if not _is_int(value) or not (1 <= value <= 10):
                    errors.append(f"set_display.brightness: {value!r}")
            if "delta" in args:
                value = args["delta"]
                if not _is_int(value) or not (-5 <= value <= 5) or value == 0:
                    errors.append(f"set_display.delta: {value!r}")
            if "theme" in args and args["theme"] not in ("light", "dark", "toggle"):
                errors.append(f"set_display.theme: {args['theme']!r}")

    elif tool == "open_camera":
        if set(args) != {"mode"} or args["mode"] not in ("avm_360", "toggle"):
            errors.append(f"open_camera: {args!r}")

    elif tool in ("open_app", "navigate_to", "call_contact"):
        if set(args) != {"query"} or not isinstance(args.get("query"), str) or not args["query"].strip():
            errors.append(f"{tool}: {args!r}")

    elif tool == "delegate_to_cloud":
        if set(args) != {"query"} or not isinstance(args.get("query"), str) or not args["query"].strip():
            errors.append(f"delegate_to_cloud: {args!r}")

    elif tool == "reply_only":
        if args:
            errors.append(f"reply_only: args должны быть пустыми: {args!r}")

    else:
        errors.append(f"Неизвестный tool: {tool!r}")

    return errors


def validate_dataset() -> list[str]:
    errors: list[str] = []
    if CONFLICTS:
        errors.append("Конфликты одинакового текста с разным выходом:")
        errors.extend("  " + line for line in CONFLICTS)
    seen_ids: set[str] = set()
    for row in ROWS:
        rid = row["id"]
        if rid in seen_ids:
            errors.append(f"duplicate id: {rid}")
        seen_ids.add(rid)
        if row["intent"] not in INTENTS:
            errors.append(f"{rid}: неизвестный intent")
            continue
        spec = INTENTS[row["intent"]]
        if row["category"] != spec["category"]:
            errors.append(f"{rid}: category != spec")
        if row["output"]["tool"] != spec["tool"]:
            errors.append(f"{rid}: tool != spec")
        if not row["output"].get("reply"):
            errors.append(f"{rid}: пустой reply")
        if set(row["output"]) != {"tool", "args", "reply"}:
            errors.append(f"{rid}: неверный набор ключей output")
        errors.extend(f"{rid}: {e}" for e in validate_args(spec["tool"], row["output"]["args"]))
        expected_guards = list(spec.get("safety", []))
        if expected_guards != row.get("guards", []):
            errors.append(f"{rid}: guards != spec {expected_guards}")
        if row["style"] not in STYLES:
            errors.append(f"{rid}: неизвестный style {row['style']!r}")
        if row["text"] != row["text"].strip() or "  " in row["text"]:
            errors.append(f"{rid}: пробелы в text")

    # Для не-комбинированных интентов проверяем соответствие args_schema.
    for intent_id, spec in INTENTS.items():
        schema = spec["args_schema"]
        if not isinstance(schema, dict) or intent_id.endswith(".combined"):
            continue
        required = set(schema)
        if intent_id in ("body.windows", "body.sunroof", "body.sunshade"):
            required.discard("percent")
        for row in ROWS:
            if row["intent"] != intent_id:
                continue
            got = set(row["output"]["args"])
            if not required.issubset(got):
                errors.append(f"{row['id']}: нет обязательных args {required - got}")
            if got - set(schema):
                errors.append(f"{row['id']}: args вне args_schema {got - set(schema)}")

    # Покрытие значений.
    def values(intent_id: str, key: str) -> set[Any]:
        return {
            row["output"]["args"][key]
            for row in ROWS
            if row["intent"] == intent_id and key in row["output"]["args"]
        }

    temperature_values = {16 + 0.5 * i for i in range(29)}
    for intent_id in ("climate.driver_temperature", "climate.passenger_temperature"):
        if {float(v) for v in values(intent_id, "driver_temp" if "driver" in intent_id else "pass_temp")} != temperature_values:
            errors.append(f"Покрытие температур неполное: {intent_id}")
    for intent_id, key, expected in (
        ("climate.temperature_delta", "temp_delta", set(range(-5, 0)) | set(range(1, 6))),
        ("climate.fan_speed", "fan_speed", set(range(1, 9))),
        ("climate.fan_direction", "fan_dir", {"face", "foot", "face_foot", "defrost", "defrost_foot"}),
        ("drive_mode.set", "mode", {"eco", "normal", "sport", "snow", "mud", "sand", "smart"}),
        ("display.brightness_set", "brightness", set(range(1, 11))),
        ("display.brightness_delta", "delta", set(range(-5, 0)) | set(range(1, 6))),
        ("display.theme", "theme", {"light", "dark", "toggle"}),
        ("camera.avm360", "mode", {"avm_360", "toggle"}),
    ):
        if values(intent_id, key) != expected:
            errors.append(f"Покрытие {intent_id}.{key}: {values(intent_id, key) ^ expected}")

    for intent_id, key in (
        ("climate.power", "power"),
        ("climate.air_conditioning", "ac"),
        ("climate.auto", "auto"),
        ("climate.sync", "sync"),
        ("climate.recirculation", "recirc"),
        ("climate.front_defrost", "front_defrost"),
        ("climate.rear_defrost", "rear_defrost"),
        ("climate.windscreen_heat", "windscreen_heat"),
        ("climate.pm25", "pm25"),
    ):
        if values(intent_id, key) != {"on", "off", "toggle"}:
            errors.append(f"Покрытие {intent_id}.{key}")

    # Сиденья.
    if values("heating.steering_wheel", "steering_wheel") != {"on", "off", "toggle"}:
        errors.append("Покрытие heating.steering_wheel")
    heat_pairs = {
        (row["output"]["args"]["seat"], row["output"]["args"]["heat"])
        for row in ROWS
        if row["intent"] == "heating.seat_heat"
    }
    expected_heat_pairs = {
        (seat, level)
        for seat in ("fl", "fr", "rl", "rr", "front", "all")
        for level in (0, 1, 2, 3)
    }
    if heat_pairs != expected_heat_pairs:
        errors.append(f"Покрытие heating.seat_heat: {expected_heat_pairs ^ heat_pairs}")
    vent_pairs = {
        (row["output"]["args"]["seat"], row["output"]["args"]["vent"])
        for row in ROWS
        if row["intent"] == "heating.seat_ventilation"
    }
    expected_vent_pairs = {
        (seat, level)
        for seat in ("fl", "fr", "front")
        for level in (0, 1, 2, 3)
    }
    if vent_pairs != expected_vent_pairs:
        errors.append(f"Покрытие heating.seat_ventilation: {expected_vent_pairs ^ vent_pairs}")

    # ADAS.
    adas_targets = {
        "parking_radar",
        "avh",
        "hdc",
        "esc_off",
        "fcw",
        "bsd",
        "dow",
        "ldw",
        "lka",
        "hma",
    }
    for target in adas_targets:
        intent_id = f"adas.{target}"
        if values(intent_id, "state") != {"on", "off", "toggle"}:
            errors.append(f"Покрытие {intent_id}.state")
        if values(intent_id, "target") != {target}:
            errors.append(f"Покрытие {intent_id}.target")

    # Кузов.
    window_targets = {
        "window_fl",
        "window_fr",
        "window_rl",
        "window_rr",
        "windows",
        "windows_front",
        "windows_rear",
    }
    window_states = {
        (row["output"]["args"]["target"], row["output"]["args"]["state"])
        for row in ROWS
        if row["intent"] == "body.windows"
    }
    expected_window_states = {(t, s) for t in window_targets for s in ("open", "close", "vent")}
    if not expected_window_states.issubset(window_states):
        errors.append(f"Покрытие body.windows: {expected_window_states - window_states}")
    window_percents = {
        (row["output"]["args"]["target"], row["output"]["args"]["percent"])
        for row in ROWS
        if row["intent"] == "body.windows" and "percent" in row["output"]["args"]
    }
    expected_window_percents = {(t, p) for t in window_targets for p in (20, 80, 100)}
    if not expected_window_percents.issubset(window_percents):
        errors.append(f"Покрытие body.windows percent: {expected_window_percents - window_percents}")
    if values("body.sunroof", "state") != {"open", "close", "tilt"}:
        errors.append(f"Покрытие body.sunroof.state: {values('body.sunroof', 'state')}")
    if values("body.sunshade", "state") != {"open", "close", "vent"}:
        errors.append(f"Покрытие body.sunshade.state: {values('body.sunshade', 'state')}")
    if values("body.mirrors", "state") != {"fold", "unfold", "toggle"}:
        errors.append("Покрытие body.mirrors.state")
    if values("body.trunk", "state") != {"open_close", "pause"}:
        errors.append("Покрытие body.trunk.state")
    for intent_id in ("body.rear_fog", "body.wireless_charging", "body.door_autolock", "body.car_wash_mode"):
        if values(intent_id, "state") != {"on", "off", "toggle"}:
            errors.append(f"Покрытие {intent_id}.state")
    for intent_id in ("body.sunroof", "body.sunshade"):
        got = {
            row["output"]["args"]["percent"]
            for row in ROWS
            if row["intent"] == intent_id and "percent" in row["output"]["args"]
        }
        if not set(range(10, 101, 10)).issubset(got):
            errors.append(f"Покрытие {intent_id}.percent")

    # Аудио.
    if values("audio.mute", "action") != {"mute"} or values("audio.unmute", "action") != {"unmute"}:
        errors.append("Покрытие mute/unmute")
    if values("audio.playback", "action") != {"play", "pause", "next", "prev"}:
        errors.append(f"Покрытие audio.playback: {values('audio.playback', 'action')}")
    expected_volumes = {
        "media": set(range(0, 31)),
        "navi": set(range(0, 11)),
        "phone": set(range(1, 31)),
        "voice": set(range(2, 11)),
    }
    for channel, expected in expected_volumes.items():
        got = {
            row["output"]["args"]["volume"]
            for row in ROWS
            if row["intent"] == "audio.volume_set" and row["output"]["args"].get("channel") == channel
        }
        if got != expected:
            errors.append(f"Покрытие audio.volume_set.{channel}: {got ^ expected}")
        got_delta = {
            row["output"]["args"]["delta"]
            for row in ROWS
            if row["intent"] == "audio.volume_delta" and row["output"]["args"].get("channel") == channel
        }
        expected_delta = set(range(-10, 0)) | set(range(1, 11))
        if got_delta != expected_delta:
            errors.append(f"Покрытие audio.volume_delta.{channel}: {got_delta ^ expected_delta}")

    # Приложения, адреса, контакты.
    if {row["output"]["args"]["query"] for row in ROWS if row["intent"] == "open_app"} != {
        spec["query"] for spec in APP_SPECS
    }:
        errors.append("Покрытие open_app.query не совпадает с APP_SPECS")
    if {row["output"]["args"]["query"] for row in ROWS if row["intent"] == "navigate_to"} != {
        spec["query"] for spec in NAV_PLACES
    }:
        errors.append("Покрытие navigate_to.query не совпадает с NAV_PLACES")
    if {row["output"]["args"]["query"] for row in ROWS if row["intent"] == "call_contact"} != {
        spec["query"] for spec in PHONE_CONTACTS
    }:
        errors.append("Покрытие call_contact.query не совпадает с PHONE_CONTACTS")
    if values("display.screen_off", "screen_off") != {True}:
        errors.append("Покрытие display.screen_off")
    if not any(row["intent"] == "reply_only" for row in ROWS):
        errors.append("Нет reply_only")
    if not any(row["intent"] == "delegate_to_cloud" for row in ROWS):
        errors.append("Нет delegate_to_cloud")
    for intent_id in ("climate.combined", "heating.combined", "display.combined"):
        if not any(row["intent"] == intent_id for row in ROWS):
            errors.append(f"Нет {intent_id}")

    return errors


def _catalog() -> dict[str, Any]:
    counts = collections.Counter(row["intent"] for row in ROWS)
    by_category = collections.Counter(row["category"] for row in ROWS)
    first_by_intent: dict[str, dict[str, Any]] = {}
    for row in ROWS:
        first_by_intent.setdefault(row["intent"], row)
    intents = []
    for definition in INTENT_DEFS:
        item = dict(definition)
        item["count"] = counts.get(definition["id"], 0)
        sample = first_by_intent.get(definition["id"])
        if sample:
            item["sample"] = sample["text"]
        intents.append(item)
    return {
        "schema_version": 1,
        "locale": "ru-RU",
        "generated": DATE,
        "description": "Словарь и обучающий датасет голосовых команд TBox Launcher (Jetour Dashing, локальный ассистент).",
        "contract_sources": {
            "prompt_and_grammar": "launcher/src/main/java/vad/dashing/tbox/assistant/AssistantLlmEngine.kt",
            "execution": "launcher/src/main/java/vad/dashing/tbox/assistant/AssistantTools.kt",
            "fast_path": "launcher/src/main/java/vad/dashing/tbox/assistant/AssistantFastPathRouter.kt",
            "notes": "Снимок контракта на дату generated. Перед обучением сверяйте SYSTEM_PROMPT и AssistantTools.",
        },
        "output_format": {
            "tool": "имя инструмента из AssistantToolParser.ALLOWED_TOOLS",
            "args": "аргументы инструмента",
            "reply": "короткая реплика ассистента; AssistantTools исполняет args, а не reply",
        },
        "categories": [{"id": cid, "title": title, "count": by_category.get(cid, 0)} for cid, title in CATEGORIES],
        "styles": STYLES,
        "domains": DOMAINS,
        "safety": SAFETY_LEVELS,
        "known_caveats": KNOWN_CAVEATS,
        "intents": intents,
        "counts": {
            "total": len(ROWS),
            "by_intent": dict(sorted(counts.items())),
            "by_category": dict(by_category),
        },
    }


def _stats() -> dict[str, Any]:
    return {
        "total": len(ROWS),
        "by_category": dict(collections.Counter(row["category"] for row in ROWS)),
        "by_style": dict(collections.Counter(row["style"] for row in ROWS)),
        "by_intent": dict(collections.Counter(row["intent"] for row in ROWS)),
        "guarded": sum(1 for row in ROWS if row.get("guards")),
        "unique_texts": len({row["text"].lower().replace("ё", "е") for row in ROWS}),
    }


def _public_row(row: dict[str, Any]) -> dict[str, Any]:
    out = {key: value for key, value in row.items() if not key.startswith("_")}
    return out


def _dump_jsonl(rows: Iterable[dict[str, Any]]) -> str:
    return "".join(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n" for row in rows)


def build() -> None:
    build_climate()
    build_seats()
    build_drive_modes()
    build_adas()
    build_body()
    build_audio()
    build_display()
    build_camera()
    build_apps()
    build_navigation()
    build_phone()
    build_fallback()


def output_files() -> dict[str, str]:
    public_rows = [_public_row(row) for row in ROWS]
    sft_rows = []
    for row in public_rows:
        sft_rows.append(
            {
                "messages": [
                    {"role": "user", "content": row["text"]},
                    {
                        "role": "assistant",
                        "content": json.dumps(row["output"], ensure_ascii=False, separators=(",", ":")),
                    },
                ]
            }
        )
    return {
        "dataset.ru.jsonl": _dump_jsonl(public_rows),
        "sft.ru.jsonl": _dump_jsonl(sft_rows),
        "catalog.ru.json": json.dumps(_catalog(), ensure_ascii=False, indent=2) + "\n",
        "stats.ru.json": json.dumps(_stats(), ensure_ascii=False, indent=2) + "\n",
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT, help="каталог для выходных файлов")
    parser.add_argument("--check", action="store_true", help="не записывать, а проверить существующие файлы")
    args = parser.parse_args()

    build()
    errors = validate_dataset()
    if errors:
        print(f"Ошибок валидации: {len(errors)}", file=sys.stderr)
        for line in errors[:80]:
            print("  " + line, file=sys.stderr)
        if len(errors) > 80:
            print(f"  … ещё {len(errors) - 80}", file=sys.stderr)
        return 1

    files = output_files()
    if args.check:
        missing = []
        changed = []
        for name, content in files.items():
            path = args.out / name
            if not path.exists():
                missing.append(name)
            elif path.read_text(encoding="utf-8") != content:
                changed.append(name)
        if missing or changed:
            print(f"Проверка не пройдена: missing={missing}, changed={changed}", file=sys.stderr)
            print("Перегенерируйте: python3 tools/build_voice_command_dataset.py", file=sys.stderr)
            return 1
        print(f"OK: {len(ROWS)} строк, {len(INTENT_DEFS)} интентов; файлы актуальны.")
        return 0

    args.out.mkdir(parents=True, exist_ok=True)
    for name, content in files.items():
        (args.out / name).write_text(content, encoding="utf-8")
    print(f"Готово: {len(ROWS)} строк, {len(INTENT_DEFS)} интентов → {args.out}")
    print("Файлы: " + ", ".join(files))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
