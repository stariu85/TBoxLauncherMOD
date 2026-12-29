# Руководство по интеграции с DCL Launcher API v4 (для разработчика `com.jitur.dashingvoice`)

Данная инструкция описывает подключение отдельного голосового ассистента `com.jitur.dashingvoice` к DCL Launcher (`ras.dashing.tbox.launcher`) через существующий `ContentProvider` API (`DclLauncherApiProvider`), общий с TBox Monitor.

API позволяет голосовому ассистенту:
- запускать приложения в рабочей зоне лаунчера (`app_area`), на всю ширину без ADAS (`full_width`) или на весь экран (`fullscreen`);
- получать список настроенных пользователем сплит-пресетов и признак доступности их приложений на устройстве;
- запускать сохранённый сплит-пресет по `presetId` или по названию (`presetName`);
- проверять наличие и состояние опционально скачиваемой локальной модели Qwen3 (`getLlmState`) и отправлять ей запросы офлайн (`queryLlm`);
- отображать, обновлять и скрывать системный бабл статуса ассистента поверх лаунчера/приложений (`showAssistantBubble`, `hideAssistantBubble`, `getAssistantBubbleState`);
- запрашивать возможности API (`getCapabilities`) и текущее состояние экрана (`getUiState`).

---

## 1. Основные параметры протокола

| Параметр | Значение |
| :--- | :--- |
| **Authority** | `ras.dashing.tbox.launcher.api` |
| **URI** | `content://ras.dashing.tbox.launcher.api` |
| **Транспорт** | `ContentProviderClient.call(method, arg, extras)` |
| **Разрешение** | `ras.dashing.tbox.launcher.permission.CALL_LAUNCHER_API` (`protectionLevel="normal"`) |
| **Авторизация** | Автоматическая по UID вызывающего пакета из allowlist (`vad.dashing.tbox`, `com.jitur.dashingvoice`). Отдельная подпись общим ключом не требуется. |
| **Версия API** | `apiVersion = 4` (см. `getCapabilities`) |
| **Целевой пакет лаунчера** | `ras.dashing.tbox.launcher` |

> **Примечание:** Push-уведомления Broadcast (`UI_STATE_CHANGED` / `UI_CHROME_CHANGED`) сейчас отправляются только в `vad.dashing.tbox`. Для проверки актуального состояния экрана из `com.jitur.dashingvoice` используйте метод `getUiState`.

---

## 2. Настройка `AndroidManifest.xml` в `com.jitur.dashingvoice`

Добавьте разрешение и (для совместимости с Android 11+ / `targetSdk >= 30`) блок `<queries>`:

```xml
<uses-permission android:name="ras.dashing.tbox.launcher.permission.CALL_LAUNCHER_API" />

<queries>
    <package android:name="ras.dashing.tbox.launcher" />
    <provider android:authorities="ras.dashing.tbox.launcher.api" />
</queries>
```

> **Важно про порядок установки:** разрешение имеет `protectionLevel="normal"` и выдаётся системой автоматически при установке APK. Если `com.jitur.dashingvoice` был установлен *раньше*, чем версия лаунчера с объявленным permission, на некоторых прошивках может потребоваться переустановка `com.jitur.dashingvoice`.

---

## 3. Важное правило вызова ContentProvider

Чтобы при обновлении APK лаунчера (`ras.dashing.tbox.launcher`) система Android ActivityManager не завершала процесс `com.jitur.dashingvoice` из-за удерживаемой стабильной связи:

1. **Всегда используйте `acquireUnstableContentProviderClient(URI)`.**
2. **Делайте один вызов и сразу закрывайте клиент в `finally { client.close() }`.**
3. **Не храните ссылку на `ContentProviderClient` между вызовами.**

---

## 4. Справочник методов API

### 4.1. `getCapabilities` — проверка поддержки возможностей

Позволяет убедиться, что установлена версия лаунчера с поддержкой сплит-пресетов (`apiVersion >= 2`), локальной модели Qwen3 (`apiVersion >= 3`) и системного бабла ассистента (`apiVersion >= 4`).

**Параметры:** `arg = null`, `extras = null`.

**Ответ (`Bundle`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `status` | `String` | `"ok"` |
| `apiVersion` | `Int` | `4` |
| `launchAppArea` | `Boolean` | `true` — поддержка запуска в рабочей зоне |
| `launchFullWidth` | `Boolean` | `true` — поддержка режима на всю ширину без ADAS |
| `launchFullscreen` | `Boolean` | `true` — поддержка полноэкранного режима |
| `splitPresets` | `Boolean` | `true` — поддержка `getSplitPresets` |
| `launchSplitPreset` | `Boolean` | `true` — поддержка `launchSplitPreset` |
| `localLlm` | `Boolean` | `true` — поддержка доступа к локальной модели Qwen3 |
| `llmStateQuery` | `Boolean` | `true` — поддержка `getLlmState` |
| `llmTextQuery` | `Boolean` | `true` — поддержка режима `mode = "text"` в `queryLlm` |
| `llmToolJsonQuery` | `Boolean` | `true` — поддержка режима `mode = "tool_json"` в `queryLlm` |
| `assistantBubble` | `Boolean` | `true` — поддержка `showAssistantBubble`, `hideAssistantBubble`, `getAssistantBubbleState` |
| `uiStateQuery` | `Boolean` | `true` — поддержка `getUiState` |
| `splitSupported` | `Boolean` | `true` |
| `smartAccControl` | `Boolean` | `true` |
| `screenModes` | `String` | `"home,single,full_width,fullscreen,split"` |

---

### 4.2. `launchApp` — запуск приложения

Открывает приложение в рабочей зоне, на всю ширину без ADAS или на весь экран.

**Параметры:**
- `arg`: опциональный fallback для `packageName`, если не передан в `extras`.
- `extras` (`Bundle`):

| Ключ | Тип | Обязательно | Описание |
| :--- | :--- | :--- | :--- |
| `packageName` | `String` | Да (или через `arg`) | Имя пакета приложения (например, `"ru.yandex.yandexnavi"`). |
| `mode` | `String` | Нет | `"app_area"` (по умолчанию — рабочая зона справа от ADAS), `"full_width"` (между верхним и нижним баром без ADAS; также принимаются алиасы `"fullwidth"`, `"full_width_no_adas"`, `"no_adas"`) или `"fullscreen"` (на весь экран). |
| `activityClass` | `String` | Нет | Конкретная Activity для запуска. Если не указана, лаунчер сам ищет launch-intent. |
| `requestId` | `String` | Нет | Уникальный ID запроса для дедупликации повторных вызовов в окне **2 секунды** (например, UUID). |

**Ответ при успехе (`status = "ok"`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `status` | `String` | `"ok"` |
| `mode` | `String` | Запрошенный режим |
| `packageName` | `String` | Пакет приложения |
| `ignored` | `Boolean` | `true`, если вызов безопасно проигнорирован (см. ниже) |
| `reason` | `String` | `"already_in_split"` или `"already_in_full_width"` (только при `ignored = true`) |
| `screenMode` | `String` | Текущий режим экрана (при `ignored = true`) |

**Особенности поведения:**
- Если передан `mode = "app_area"`, а в настройках лаунчера для этого приложения явно задан режим `FULL_WIDTH` или `FREE_WINDOW`, лаунчер уважает настройку пользователя.
- Если приложение уже открыто в активном VD-split и запрошен `mode = "app_area"`, split сохраняется (`ignored = true`, `reason = "already_in_split"`).
- Если приложение уже открыто в режиме `full_width` и запрошен `mode = "app_area"`, режим `full_width` сохраняется (`ignored = true`, `reason = "already_in_full_width"`).
- Если `requestId` уже обрабатывался в последние 2 секунды, возвращается `status = "accepted"` и `message = "Duplicate request ignored"`.
- Если `activityClass` не передан и у пакета нет launchable Activity (не установлен или не запускается), возвращается `status = "error"`, `errorCode = "app_not_found"`.

---

### 4.3. `getSplitPresets` — список сплит-пресетов

Возвращает все сплит-пресеты, сохранённые в лаунчере, и информацию о том, установлены ли их приложения на ГУ.

**Параметры:** `arg = null`, `extras = null`.

**Ответ (`Bundle`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `status` | `String` | `"ok"` |
| `count` | `Int` | Количество пресетов |
| `presetsJson` | `String` | JSON-массив объектов пресетов (удобно для парсинга без работы с `Bundle`-списками) |
| `presets` | `ArrayList<Bundle>` | Тот же список в виде вложенных `Bundle` |

**Структура каждого элемента (в `presetsJson` и в `presets`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `id` | `String` | Уникальный ID пресета (UUID) |
| `name` | `String` | Пользовательское название пресета |
| `leftPackage` | `String` | Пакет левого приложения |
| `rightPackage` | `String` | Пакет правого приложения |
| `leftRatio` | `Double` (JSON) / `Float` (Bundle) | Доля ширины левой панели (`0.2` … `0.8`) |
| `leftAvailable` | `Boolean` | Найден ли launch-intent для `leftPackage` |
| `rightAvailable` | `Boolean` | Найден ли launch-intent для `rightPackage` |
| `available` | `Boolean` | `true`, если доступны оба приложения пресета |

Пример `presetsJson`:

```json
[
  {
    "id": "4488b291-962c-4093-ab23-9ef74b448078",
    "name": "Навигатор и музыка",
    "leftPackage": "ru.yandex.yandexnavi",
    "rightPackage": "ru.yandex.music",
    "leftRatio": 0.65,
    "leftAvailable": true,
    "rightAvailable": true,
    "available": true
  }
]
```

> **Рекомендация для голосового ассистента:** перед сопоставлением голосовой команды с пресетом обновляйте список через `getSplitPresets` (пользователь может создавать, переименовывать и удалять пресеты в настройках лаунчера) и предлагайте/запускайте только пресеты с `available == true` (либо сообщайте пользователю, какое приложение не установлено).

---

### 4.4. `launchSplitPreset` — запуск сплит-пресета

Открывает сохранённый сплит-пресет в лаунчере (работает как в режиме виртуальных дисплеев VD, так и в классическом freeform-режиме).

**Параметры:**
- `arg`: опциональный fallback для `presetId`.
- `extras` (`Bundle`):

| Ключ | Тип | Обязательно | Описание |
| :--- | :--- | :--- | :--- |
| `presetId` | `String` | Одно из `presetId` / `presetName` | Точный ID пресета из `getSplitPresets`. Имеет приоритет над `presetName`. |
| `presetName` | `String` | Одно из `presetId` / `presetName` | Название пресета. Сравнение нормализованное: `trim`, нижний регистр, `ё` → `е`, схлопывание пробелов. Сначала ищется точное совпадение; если его нет — уникальное вхождение подстроки. |
| `requestId` | `String` | Нет | Уникальный ID запроса для дедупликации (окно 2 секунды). |

**Ответ при успехе (`status = "ok"`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `status` | `String` | `"ok"` (или `"accepted"` при повторном `requestId`) |
| `presetId` | `String` | ID запускаемого пресета |
| `presetName` | `String` | Имя запускаемого пресета |
| `leftPackage` | `String` | Пакет левой панели |
| `rightPackage` | `String` | Пакет правой панели |
| `leftRatio` | `Float` | Доля ширины левой панели |

**Возможные ошибки (`status = "error"`):**

| `errorCode` | Когда возвращается | Дополнительные поля |
| :--- | :--- | :--- |
| `invalid_args` | Не переданы ни `presetId`, ни `presetName` | `message` |
| `preset_not_found` | Пресет с указанным ID/именем не найден | `presetId` / `presetName`, `message` |
| `ambiguous_preset` | Под `presetName` подошло несколько пресетов (например, два «Новый пресет» или подстрока «навигатор» совпала с несколькими) | `candidateIds` (`ArrayList<String>`), `candidateNames` (`ArrayList<String>`), `message` |
| `app_not_found` | Одно или оба приложения пресета не установлены / не имеют launch-intent | `presetId`, `presetName`, `missingPackages` (`ArrayList<String>`), `message` |

> **Примечание:** если пресет найден по `presetName`, но вернулся `ambiguous_preset`, голосовой ассистент может озвучить варианты из `candidateNames`, попросить уточнить и затем вызвать `launchSplitPreset` уже по `presetId`.

---

### 4.5. `getLlmState` — состояние локальной модели Qwen3

Позволяет проверить, скачаны ли на ГУ нативный runtime (`llama.cpp`) и файл модели `Qwen3-0.6B-Dashing-Q4_K_M.gguf`, загружена ли модель в RAM и не занята ли она другим запросом.

**Параметры:** `arg = null`, `extras = null`.

**Ответ (`Bundle`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `status` | `String` | `"ok"` |
| `runtimeReady` | `Boolean` | Установлен ли runtime `llama.cpp` |
| `modelFilePresent` | `Boolean` | Есть ли на диске файл GGUF модели |
| `modelDownloaded` | `Boolean` | `true`, если `runtimeReady && modelFilePresent` (модель можно вызывать) |
| `modelLoaded` | `Boolean` | Загружена ли модель прямо сейчас в RAM |
| `downloading` | `Boolean` | Идёт ли скачивание файлов ассистента в настройках лаунчера |
| `busy` | `Boolean` | Занят ли локальный ассистент или другой внешний вызов `queryLlm` |
| `safeMode` | `Boolean` | `true`, если лаунчер в безопасном режиме (LLM отключена) |
| `modelName` | `String` | Имя файла модели (например, `"Qwen3-0.6B-Dashing-Q4_K_M.gguf"`) |
| `modelSizeBytes` | `Long` | Размер файла модели на диске (байты), `0`, если отсутствует |
| `modelIsFineTuned` | `Boolean` | `true` — модель дообучена под команды Jetour Dashing |

> **Важно о возможностях модели:** `Qwen3-0.6B-Dashing-Q4_K_M.gguf` — компактная модель на `0.6B` параметров, дообученная (fine-tuned) под команды Jetour Dashing в формате JSON `{tool, args, reply}`. В режиме `mode = "text"` она работает без строгой JSON-грамматики и подходит для коротких офлайн-ответов/fallback, но по качеству свободного диалога уступает облачным LLM.

---

### 4.6. `queryLlm` — запрос к локальной модели Qwen3 (офлайн)

Выполняет одиночный (stateless) запрос к общему экземпляру `AssistantLlmEngine` лаунчера — модель не загружается в память повторно и не открывает UI-оверлей встроенного ассистента.

> **Критично:** `queryLlm` — **синхронный** вызов, который при холодном старте загружает GGUF и затем выполняет генерацию на CPU (до нескольких секунд, при необходимости до `timeoutMs`). Вызывайте его **строго с фонового потока** (`Dispatchers.IO`).

**Параметры:**
- `arg`: опциональный fallback для `prompt`, если не передан в `extras`.
- `extras` (`Bundle`):

| Ключ | Тип | По умолчанию | Описание |
| :--- | :--- | :--- | :--- |
| `prompt` | `String` | обязательный (или через `arg`) | Текст запроса пользователя. |
| `mode` | `String` | `"text"` | `"text"` — свободный текстовый ответ без JSON-грамматики; `"tool_json"` — нативный режим fine-tuned модели (системный промпт Jetour Dashing + `TOOL_CALL_GBNF`, возвращается JSON `{"tool":"...","args":{...},"reply":"..."}`). Также принимаются алиасы `"tool"` и `"json"`. |
| `systemPrompt` | `String` | короткий русский промпт (только для `mode = "text"`) | Свой системный промпт для `mode = "text"`. Если передать ключ `systemPrompt` со значением `""`, system-блок не добавляется. В `mode = "tool_json"` игнорируется (используется фиксированный fine-tuned промпт). |
| `maxTokens` | `Int` | `256` (`text`) / `96` (`tool_json`) | Максимум генерируемых токенов (ограничивается диапазоном `16..512`). |
| `timeoutMs` | `Int` | `30000` (`text`) / `15000` (`tool_json`) | Таймаут генерации в мс (ограничивается диапазоном `2000..60000`). При истечении генерация отменяется. |
| `temperature` | `Float` | `0.7` (`text`) / `0.1` (`tool_json`) | Температура семплирования (`0.0..1.5`). |
| `topP` | `Float` | `0.9` | Top-P (`0.1..1.0`). |
| `topK` | `Int` | `20` | Top-K (`1..100`). |
| `repeatPenalty` | `Float` | `1.05` | Штраф за повторы (`0.8..2.0`). |
| `autoLoad` | `Boolean` | `true` | Если `true`, при необходимости подгрузит только LLM (без VAD/STT) в RAM. Если `false` и модель не загружена — вернёт `llm_not_loaded`. |
| `requestId` | `String` | — | Опциональный ключ дедупликации повторных запросов (окно 2 секунды). |

**Ответ при успехе (`status = "ok"`):**

| Поле | Тип | Описание |
| :--- | :--- | :--- |
| `status` | `String` | `"ok"` (или `"accepted"` при повторном `requestId`) |
| `mode` | `String` | `"text"` или `"tool_json"` |
| `text` | `String` | Сгенерированный текст (или JSON-строка в `tool_json`; случайный префикс `<think>...</think>` автоматически очищается) |
| `rawOutput` | `String` | То же значение, что и `text` |
| `inferenceMs` | `Long` | Время генерации в мс |
| `loadMs` | `Long` | Время загрузки модели в мс (`0`, если уже была загружена) |
| `modelName` | `String` | Имя файла модели |
| `modelIsFineTuned` | `Boolean` | `true` |
| `modelLoaded` | `Boolean` | `true` |

**Возможные ошибки (`status = "error"`):**

| `errorCode` | Причина | Дополнительные поля |
| :--- | :--- | :--- |
| `invalid_args` | Пустой `prompt` или неизвестный `mode` | `message` |
| `safe_mode` | Лаунчер запущен в безопасном режиме | `message` |
| `model_not_downloaded` | Не скачан runtime `llama.cpp` и/или GGUF-файл модели (Настройки → Ассистент) | `runtimeReady`, `modelFilePresent`, `downloading`, `modelName` |
| `llm_not_loaded` | Передан `autoLoad = false`, а модель ещё не в RAM | `modelName` |
| `busy` | Идёт сессия встроенного голосового ассистента или другой вызов `queryLlm` | `message` |
| `timeout` | Генерация превысила `timeoutMs` | `message` |
| `load_failed` | Ошибка загрузки нативных библиотек или GGUF | `message` |
| `inference_failed` | Ошибка `llama.cpp` или пустой ответ модели | `message` |

---

### 4.7. `showAssistantBubble` — показать или обновить бабл системного ассистента

Отображает плавающий frosted-glass бабл лаунчера (с анимированной рамкой, поддержкой светлой/тёмной темы и прозрачности панелей) поверх рабочего стола и сторонних приложений. Повторный вызов плавно обновляет текст, стадию и таймер автоскрытия без мерцания. Нажатие пользователя на бабл закрывает его.

**Параметры:**
- `arg`: опциональный fallback для `text`.
- `extras` (`Bundle`):

| Ключ | Тип | По умолчанию | Описание |
| :--- | :--- | :--- | :--- |
| `text` (алиас `statusText`) | `String` | обязательный (или через `arg`) | Основной текст в бабле (до `1000` символов, поддерживается многострочный текст до 12 строк). |
| `stage` (алиас `state`) | `String` | `"idle"` | Визуальная стадия: `"listening"` (бирюзовая точка), `"transcribing"`, `"thinking"` (алиас `"processing"`), `"loading_models"` (алиас `"loading"`), `"executing"` (янтарный спиннер), `"result"` (алиасы `"success"`, `"ok"`, `"done"` — зелёная точка), `"error"` (алиас `"failed"` — красная точка), `"idle"` (нейтральная точка). |
| `transcript` | `String` | `""` | Дополнительная строка-цитата `«...»` под основным текстом (до `300` символов; не отображается в стадии `"listening"`). |
| `autoHideMs` | `Int` | по стадии | `0` (или `< 0`) — не скрывать автоматически; иначе ограничивается `500..60000` мс. Если ключ не передан: `4500` мс для `result`/`error` (`12000` мс для многострочного текста), `0` для остальных стадий. |

**Ответ при успехе (`status = "ok"`):** `visible = true`, `stage` (каноническое имя), `owner` (имя пакета-владельца), `autoHideMs` (применённый таймаут).

**Возможные ошибки:**
- `invalid_args` — пустой `text` или неизвестный `stage`;
- `overlay_permission_missing` — у лаунчера не выдано разрешение `SYSTEM_ALERT_WINDOW`;
- `busy` — бабл сейчас занят активной сессией встроенного голосового ассистента (в ответе возвращается `stage` встроенного ассистента).

---

### 4.8. `hideAssistantBubble` — скрыть бабл ассистента

Скрывает внешний бабл с плавной анимацией, если он принадлежит вызывающему пакету. Идемпотентен: если внешний бабл уже скрыт, возвращает `status = "ok"`, `hidden = false`, `visible = false`.

**Параметры:** `arg = null`, `extras = null`.

**Ответ при успехе:** `status = "ok"`, `hidden` (`Boolean`), `visible = false`.

**Ошибка:** `busy` (если бабл сейчас принадлежит другому внешнему пакету; в ответе возвращается `owner`).

---

### 4.9. `getAssistantBubbleState` — состояние бабла

**Параметры:** `arg = null`, `extras = null`.

**Ответ (`Bundle`):** `status = "ok"`, `visible` (`Boolean`), `overlayPermissionGranted` (`Boolean`), `mode` (`"internal"` \| `"external"` \| `"none"`), `owner` (`String`), `stage` (`String`), `busyByInternal` (`Boolean`).

---

### 4.10. `getUiState` — текущее состояние экрана

Возвращает согласованный снимок UI лаунчера (`status`, `screenMode`, `foregroundPackage`, `leftPackage`, `rightPackage`, `splitRatio`, `adasPanelVisible`, `topBarVisible`, `bottomBarVisible`, `overlayOpen`, `immersive`, `appAreaBounds`, `adasPanelBounds`, `displayWidthPx`, `displayHeightPx`, `revision`, `updatedAtEpochMs`).

Возможные значения `screenMode`: `"home"`, `"single"`, `"full_width"`, `"fullscreen"`, `"split"`.

---

### 4.11. Общие ошибки для всех методов

| `errorCode` | Причина |
| :--- | :--- |
| `forbidden` | Пакет вызывающего приложения не входит в allowlist (`vad.dashing.tbox`, `com.jitur.dashingvoice`). |
| `unsupported` | Передано неизвестное имя метода. |
| `internal` | Внутренняя ошибка (например, недоступен `applicationContext`). |

---

## 5. Готовый Kotlin-клиент для `com.jitur.dashingvoice`

Пример самодостаточного клиента (без внешних зависимостей, совместим с API 28+):

```kotlin
package com.jitur.dashingvoice.launcher

import android.content.Context
import android.net.Uri
import android.os.Bundle
import org.json.JSONArray
import java.util.UUID

data class DclSplitPresetInfo(
    val id: String,
    val name: String,
    val leftPackage: String,
    val rightPackage: String,
    val leftRatio: Float,
    val leftAvailable: Boolean,
    val rightAvailable: Boolean,
    val available: Boolean,
)

data class DclLlmState(
    val runtimeReady: Boolean,
    val modelFilePresent: Boolean,
    val modelDownloaded: Boolean,
    val modelLoaded: Boolean,
    val downloading: Boolean,
    val busy: Boolean,
    val safeMode: Boolean,
    val modelName: String,
    val modelSizeBytes: Long,
    val modelIsFineTuned: Boolean,
)

sealed interface DclCallResult {
    data class Ok(val bundle: Bundle) : DclCallResult
    data class Duplicate(val bundle: Bundle) : DclCallResult
    data class Error(
        val errorCode: String,
        val message: String,
        val bundle: Bundle? = null,
    ) : DclCallResult
}

object DclLauncherApiClient {
    private val API_URI: Uri = Uri.parse("content://ras.dashing.tbox.launcher.api")

    private fun callProvider(
        context: Context,
        method: String,
        arg: String? = null,
        extras: Bundle? = null,
    ): DclCallResult {
        val client = context.contentResolver.acquireUnstableContentProviderClient(API_URI)
            ?: return DclCallResult.Error("unavailable", "DCL Launcher API provider not found")

        return try {
            val response = client.call(method, arg, extras)
                ?: return DclCallResult.Error("empty_response", "Provider returned null")

            when (response.getString("status")) {
                "ok" -> DclCallResult.Ok(response)
                "accepted" -> DclCallResult.Duplicate(response)
                else -> DclCallResult.Error(
                    errorCode = response.getString("errorCode").orEmpty().ifBlank { "unknown" },
                    message = response.getString("message").orEmpty(),
                    bundle = response,
                )
            }
        } catch (e: SecurityException) {
            DclCallResult.Error("forbidden", e.message.orEmpty())
        } catch (e: Exception) {
            DclCallResult.Error("exception", e.message.orEmpty())
        } finally {
            // КРИТИЧНО: закрывать unstable-клиент сразу после каждого вызова.
            client.close()
        }
    }

    fun getCapabilities(context: Context): Bundle? =
        (callProvider(context, "getCapabilities") as? DclCallResult.Ok)?.bundle

    fun supportsSplitPresets(context: Context): Boolean {
        val caps = getCapabilities(context) ?: return false
        return caps.getBoolean("launchSplitPreset", false) && caps.getBoolean("splitPresets", false)
    }

    fun launchApp(
        context: Context,
        packageName: String,
        mode: String = "app_area", // "app_area", "full_width", "fullscreen"
        activityClass: String? = null,
        requestId: String = UUID.randomUUID().toString(),
    ): DclCallResult {
        val extras = Bundle().apply {
            putString("packageName", packageName)
            putString("mode", mode)
            if (!activityClass.isNullOrBlank()) {
                putString("activityClass", activityClass)
            }
            putString("requestId", requestId)
        }
        return callProvider(context, "launchApp", null, extras)
    }

    fun getSplitPresets(context: Context): List<DclSplitPresetInfo> {
        val ok = callProvider(context, "getSplitPresets") as? DclCallResult.Ok ?: return emptyList()
        val json = ok.bundle.getString("presetsJson") ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        DclSplitPresetInfo(
                            id = obj.optString("id"),
                            name = obj.optString("name"),
                            leftPackage = obj.optString("leftPackage"),
                            rightPackage = obj.optString("rightPackage"),
                            leftRatio = obj.optDouble("leftRatio", 0.5).toFloat(),
                            leftAvailable = obj.optBoolean("leftAvailable", false),
                            rightAvailable = obj.optBoolean("rightAvailable", false),
                            available = obj.optBoolean("available", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun launchSplitPresetById(
        context: Context,
        presetId: String,
        requestId: String = UUID.randomUUID().toString(),
    ): DclCallResult {
        val extras = Bundle().apply {
            putString("presetId", presetId)
            putString("requestId", requestId)
        }
        return callProvider(context, "launchSplitPreset", null, extras)
    }

    fun launchSplitPresetByName(
        context: Context,
        presetName: String,
        requestId: String = UUID.randomUUID().toString(),
    ): DclCallResult {
        val extras = Bundle().apply {
            putString("presetName", presetName)
            putString("requestId", requestId)
        }
        return callProvider(context, "launchSplitPreset", null, extras)
    }

    fun supportsLocalLlm(context: Context): Boolean {
        val caps = getCapabilities(context) ?: return false
        return caps.getBoolean("localLlm", false) && caps.getBoolean("llmTextQuery", false)
    }

    fun getLlmState(context: Context): DclLlmState? {
        val ok = callProvider(context, "getLlmState") as? DclCallResult.Ok ?: return null
        val b = ok.bundle
        return DclLlmState(
            runtimeReady = b.getBoolean("runtimeReady", false),
            modelFilePresent = b.getBoolean("modelFilePresent", false),
            modelDownloaded = b.getBoolean("modelDownloaded", false),
            modelLoaded = b.getBoolean("modelLoaded", false),
            downloading = b.getBoolean("downloading", false),
            busy = b.getBoolean("busy", false),
            safeMode = b.getBoolean("safeMode", false),
            modelName = b.getString("modelName").orEmpty(),
            modelSizeBytes = b.getLong("modelSizeBytes", 0L),
            modelIsFineTuned = b.getBoolean("modelIsFineTuned", true),
        )
    }

    /**
     * Вызывать строго с фонового потока (Dispatchers.IO): при первом вызове модель грузится в RAM.
     */
    fun queryLlm(
        context: Context,
        prompt: String,
        mode: String = "text", // "text" или "tool_json"
        systemPrompt: String? = null,
        maxTokens: Int? = null,
        timeoutMs: Int? = null,
        temperature: Float? = null,
        autoLoad: Boolean = true,
        requestId: String = UUID.randomUUID().toString(),
    ): DclCallResult {
        val extras = Bundle().apply {
            putString("prompt", prompt)
            putString("mode", mode)
            if (systemPrompt != null) putString("systemPrompt", systemPrompt)
            if (maxTokens != null) putInt("maxTokens", maxTokens)
            if (timeoutMs != null) putInt("timeoutMs", timeoutMs)
            if (temperature != null) putFloat("temperature", temperature)
            putBoolean("autoLoad", autoLoad)
            putString("requestId", requestId)
        }
        return callProvider(context, "queryLlm", null, extras)
    }

    fun supportsAssistantBubble(context: Context): Boolean {
        val caps = getCapabilities(context) ?: return false
        return caps.getBoolean("assistantBubble", false)
    }

    fun showAssistantBubble(
        context: Context,
        text: String,
        stage: String = "idle",
        transcript: String? = null,
        autoHideMs: Int? = null,
    ): DclCallResult {
        val extras = Bundle().apply {
            putString("text", text)
            putString("stage", stage)
            if (transcript != null) putString("transcript", transcript)
            if (autoHideMs != null) putInt("autoHideMs", autoHideMs)
        }
        return callProvider(context, "showAssistantBubble", null, extras)
    }

    fun hideAssistantBubble(context: Context): DclCallResult =
        callProvider(context, "hideAssistantBubble")

    fun getAssistantBubbleState(context: Context): Bundle? =
        (callProvider(context, "getAssistantBubbleState") as? DclCallResult.Ok)?.bundle

    fun getUiState(context: Context): Bundle? =
        (callProvider(context, "getUiState") as? DclCallResult.Ok)?.bundle
}
```

### Пример обработки результатов в голосовом ассистенте

```kotlin
// 1. Открыть приложение в рабочей зоне
when (val res = DclLauncherApiClient.launchApp(context, "ru.yandex.yandexnavi", mode = "app_area")) {
    is DclCallResult.Ok -> {
        val ignored = res.bundle.getBoolean("ignored", false)
        // Если ignored == true, приложение уже было открыто в split или full_width
    }
    is DclCallResult.Duplicate -> Unit
    is DclCallResult.Error -> {
        if (res.errorCode == "app_not_found") {
            // Сообщить пользователю, что приложение не установлено
        }
    }
}

// 2. Открыть сплит-пресет по голосовой команде
when (val res = DclLauncherApiClient.launchSplitPresetByName(context, "навигатор и музыка")) {
    is DclCallResult.Ok -> {
        val name = res.bundle.getString("presetName").orEmpty()
        // Озвучить: "Открываю сплит $name"
    }
    is DclCallResult.Duplicate -> Unit
    is DclCallResult.Error -> when (res.errorCode) {
        "preset_not_found" -> {
            // Пресет не найден
        }
        "ambiguous_preset" -> {
            val candidates = res.bundle?.getStringArrayList("candidateNames").orEmpty()
            // Уточнить у пользователя, какой из candidates открыть, затем вызвать launchSplitPresetById
        }
        "app_not_found" -> {
            val missing = res.bundle?.getStringArrayList("missingPackages").orEmpty()
            // Сообщить, каких приложений не хватает
        }
    }
}

// 3. Офлайн-ответ через локальную Qwen3 (вызывать с Dispatchers.IO)
val llmState = DclLauncherApiClient.getLlmState(context)
if (llmState?.modelDownloaded == true && !llmState.busy) {
    when (
        val res = DclLauncherApiClient.queryLlm(
            context = context,
            prompt = "Как проверить давление в шинах?",
            mode = "text",
            maxTokens = 160,
            timeoutMs = 25_000,
        )
    ) {
        is DclCallResult.Ok -> {
            val answer = res.bundle.getString("text").orEmpty()
            // Озвучить answer
        }
        is DclCallResult.Duplicate -> Unit
        is DclCallResult.Error -> {
            // Обработать errorCode: model_not_downloaded, busy, timeout, load_failed, inference_failed
        }
    }
}

// 4. Показать статус в системном бабле лаунчера
DclLauncherApiClient.showAssistantBubble(
    context = context,
    text = "Слушаю…",
    stage = "listening",
)
DclLauncherApiClient.showAssistantBubble(
    context = context,
    text = "Думаю…",
    stage = "thinking",
    transcript = "Включи навигатор и музыку",
)
DclLauncherApiClient.showAssistantBubble(
    context = context,
    text = "Открываю сплит",
    stage = "result",
    transcript = "Включи навигатор и музыку",
    // autoHideMs не передаём — скроется автоматически через 4.5 сек
)
```

---

## 6. Проверка и диагностика

- Логи на стороне лаунчера пишутся с тегом `DclLauncherApiProvider`:
  ```bash
  adb logcat -s DclLauncherApiProvider
  ```
- Проверка через `adb shell content call` завершится с `errorCode = "forbidden"`, так как `shell` UID не входит в allowlist — тестировать вызовы необходимо именно из пакета `com.jitur.dashingvoice` (или из unit/instrumented-теста).
- Рекомендуется вызывать `DclLauncherApiClient` с фонового потока (не с UI/main thread), хотя сама обработка запуска приложения и сплита в лаунчере диспетчеризуется на главный поток.
