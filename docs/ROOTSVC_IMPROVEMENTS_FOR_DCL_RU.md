# План доработок `vad.dashing.rootsvc` для полной совместимости с DCL (`ras.dashing.tbox.launcher`)

Документ составлен по результатам сверки актуального кода `TBox/preRelease` (`rootsvc/daemon`, `shared/rootsvc`, `docs/DCL_ROOT_SERVICE_FOR_VENDOR_RU.md`) с текущими требованиями Dashing Club Launcher (`ras.dashing.tbox.launcher`).

**Цель:** обеспечить полную замену отдельного `dclwm` и всех обращений DCL к `/sdcard/autorun.sh` на централизованную службу `vad.dashing.rootsvc` без регрессий по функциональности и отзывчивости.

> Полная инструкция по переносу `dclwm`, включая виртуальные дисплеи, system `VdAgent`, Binder protocol v16 и multi-client изоляцию: [DCLWM_INTEGRATION_FOR_ROOTSVC_RU.md](DCLWM_INTEGRATION_FOR_ROOTSVC_RU.md). Настоящий документ описывает первоначальный этап переноса `wm.*`; при расхождениях порядок fallback и VD-требования сверять с новой инструкцией и актуальным кодом `tools/dclwm`.

---

## P0 — Критические блокеры

Без этих пунктов DCL не сможет перевести управление окнами на `wm.*` и полностью отказаться от `dclwm`.

### 1. Исправить `wm.list` (`WmCommands.read()`): парсинг на Android 9 и флаг `visible`

**Проблема в текущем `WmCommands.java` (`preRelease`, v1.0.4):**
- `WmCommands.read()` запускает `am stack list`, затем пытается парсить вывод через `WmStackListParser`, который ожидает формат `^task id=... stack=...` (собственный текстовый формат ответа `dclwm`, а **не** вывод `am stack list`).
- Далее идёт fallback на `parseDumpsys()`, регулярка которого ожидает формат `dumpsys activity activities` (`taskId=...stackId=...topActivity=ComponentInfo{...}mBounds=Rect(...)`), тогда как `am stack list` на Android 9 печатает:
  ```text
  Stack id=4 bounds=[344,37][1920,1000]
    ... mWindowingMode=freeform ...
    taskId=406: pkg/act bounds=[344,37][1920,1000] ... visible=true
  ```
- В итоге на Android 9 `wm.list` рискует возвращать пустой список `tasks: []`, из-за чего `wm.resize` / `wm.minimize` / `wm.dismiss` будут падать с `failed: not_found`.
- В `parseDumpsys()` жёстко захардкожено `t.visible = true`. В DCL трекер `YandexNavWindowTracker` опирается на реальное значение `visible`, чтобы определять, виден ли Яндекс.Навигатор на экране (`isOnScreen`). Всегда `true` ломает логику виджета навигации.

**Что нужно сделать:**
- Перенести в `WmCommands.java` реализацию чтения стеков из актуального `tools/dclwm/Session.java` и `StackListParser.java`:
  1. **Primary:** Binder-вызов `ActivityManager.getService().getAllStackInfos()` (быстро, ~2–5 мс, без fork процесса `am`, даёт реальные `taskBounds`, `stackBounds`, `windowingMode` и `visible`).
  2. **Fallback:** парсер реального вывода `am stack list` (`Stack id=... bounds=[l,t][r,b]`, `mWindowingMode=...`, `taskId=...: pkg/act bounds=[l,t][r,b] ... visible=(true|false)`).
- В элементах `tasks[]` ответа `wm.list` гарантировать корректный `visible` и либо отдавать дополнительные поля `stackLeft`, `stackTop`, `stackRight`, `stackBottom`, либо гарантировать, что после `wm.minimize` возвращаемые координаты отражают off-screen позицию (`>= 2000`, т.к. DCL проверяет `left >= 2000 || top >= 2000`).

---

### 2. Добавить 3 недостающие оконные команды в `WmCommands.java`, `RootSvcProtocol.java` и `Allowlist.DCL_CAPS`

В DCL реализовано 3 пользовательских режима сворачивания окон по кнопке «Домой» (помимо off-screen minimize). Для двух из них сейчас нет команд в `rootsvc`:

#### 2.1. `wm.move_to_back` (режим «Сворачивание в фон»)
- **Запрос:**
  ```json
  {"v":1,"id":"d10","cmd":"wm.move_to_back","args":{"taskId":406}}
  ```
- **Проверки:** `taskId < 0` → `bad_args`; задача не найдена → `failed` (`msg: "not_found"`); `pkg == ras.dashing.tbox.launcher` → `forbidden` (`msg: "launcher"`).
- **Реализация:** Binder `IActivityManager.moveTaskToBack(taskId)`, fallback — `am stack movetask <taskId> <stackId> false`.

#### 2.2. `wm.set_windowing_mode` (режим «Фоновый Fullscreen при нажатии Home»)
- **Запрос:**
  ```json
  {"v":1,"id":"d11","cmd":"wm.set_windowing_mode","args":{"taskId":406,"mode":1}}
  ```
- **Проверки:** `taskId >= 0`, `mode` в диапазоне `0..15` (иначе `bad_args`); задача не найдена → `failed` (`msg: "not_found"`); `pkg == ras.dashing.tbox.launcher` → `forbidden` (`msg: "launcher"`).
- **Реализация:** Binder `IActivityManager.setTaskWindowingMode(taskId, mode, false)` (с поддержкой `ActivityTaskManager` / `ActivityManager`), fallback — `am task set-windowing-mode <taskId> <mode>` / `cmd activity task set-windowing-mode <taskId> <mode>`.

#### 2.3. `wm.restore_freeform` (атомарный возврат задачи из фонового Fullscreen обратно в Freeform)
- **Запрос:**
  ```json
  {"v":1,"id":"d12","cmd":"wm.restore_freeform","args":{"taskId":406,"left":344,"top":37,"right":1920,"bottom":1000}}
  ```
- **Проверки:** как в `wm.resize` (`taskId >= 0`, `left < right`, `top < bottom`, координаты в диапазоне `-100..4000`, запрет на задачи `ras.dashing.tbox.launcher`).
- **Реализация:**
  1. `setTaskWindowingMode(taskId, 5 /* WINDOWING_MODE_FREEFORM */, false)`;
  2. перечитать актуальный `stackId` задачи (после смены режима задача переезжает в новый freeform-стек);
  3. `resizeStack(newStackId, rect)` + `resizeTask(taskId, rect)` + короткая верификация границ (2 повтора по 50 мс).
  Это убирает визуальное мигание окна на весь экран при возврате в приложение.

Все 3 команды должны присутствовать в `Allowlist.DCL_CAPS` и возвращаться в `hello.caps` для `ras.dashing.tbox.launcher`, чтобы лаунчер мог однозначно определить готовность службы ко всем оконным режимам.

---

### 3. Перевести `wm.resize` / `wm.minimize` на Binder и проверять результат

**Проблема:**
- Сейчас `wm.resize` форкает 2 shell-процесса (`am stack resize` + `am task resize`), `wm.minimize` — ещё 1 (`am stack resize`), предварительно форкнув `am stack list`. При сворачивании 3–4 приложений по нажатию «Домой» это 6–10 форков `am` подряд, что создаёт ощутимую задержку.
- Коды выхода `Shell.run` сейчас игнорируются и верификация границ отсутствует — служба возвращает `"ok":true` даже при фактическом сбое.
- При отсутствии `taskId` в `wm.minimize` / `wm.dismiss` сейчас возвращается `failed: not_found` вместо `bad_args` (расхождение с `wm.resize`).

**Что нужно сделать:**
- В `wm.resize` и `wm.minimize` использовать Binder-вызовы `IActivityManager.resizeStack` и `IActivityManager.resizeTask` с fallback на `am`.
- Проверять реальное применение границ / код выхода `am` (и удаление стека для `wm.dismiss`), возвращая `ok: false, err: "failed"` при сбое.
- В `wm.minimize` и `wm.dismiss` при отсутствии `taskId` или `taskId < 0` возвращать `bad_args`.

---

## P1 — Важные улучшения производительности и стабильности

### 4. Убрать поллинг `Thread.sleep(20L)` в `RootSvcClient.readLine()`

**Проблема:**
- В `shared/rootsvc/.../RootSvcClient.java` чтение ответа (`readLine`) реализовано через опрос `in.available()` + `Thread.sleep(20L)`.
- Так как на каждый вызов читаются 2 строки (`ACK` + результат), каждый запрос к сокету получает искусственную задержку **+20…40 мс**. На серии `wm.list` + 3–4 × `wm.minimize` при нажатии «Домой» набегает +100…200 мс.

**Что нужно сделать:**
- Заменить поллинг на блокирующее чтение с `socket.setSoTimeout((int) timeoutMs)` + `BufferedInputStream` (на Android 9 `LocalSocket.setSoTimeout()` работает стабильно, в отличие от `connect(addr, timeout)`).

---

### 5. Исправить `HelperRegistry.killByName()` для `kind = "dex"`

**Проблема:**
- В `HelperRegistry.java` перед перезапуском/обновлением helper-а выполняется:
  ```sh
  ps -A | grep <name> | grep -v grep | while read u p r; do kill -9 $p; done
  ```
- Для `kind = "dex"` (`app_process /system/bin vad.dashing.dclwm.Helper`) на Android 9 утилита `ps -A` в колонке имени процесса выводит `app_process` / `app_process64`, а не `mainClass` и не `name`. При обновлении dex-помощника старый процесс может не завершиться и оставить сокет занятым.

**Что нужно сделать:**
- При `killByName` искать процессы через `/proc/*/cmdline` (по `mainClass` или `name`), либо хранить PID в `/data/local/vad-rootsvc/helpers/<name>.pid` и проверять `/proc/$pid/cmdline` перед `kill`.

---

### 6. Добавить `socket.setSoTimeout()` в `ServiceMain.acceptOne()`

**Проблема:**
- В `ServiceMain.acceptOne()` входная JSON-строка читается на единственном accept-потоке без таймаута сокета. Если клиент подключится и зависнет до отправки `\n`, демон перестанет принимать подключения от остальных клиентов (Monitor, camd, DCL).

**Что нужно сделать:**
- Устанавливать короткий `socket.setSoTimeout(1_000)` перед `readLine()` в `acceptOne()`.

---

## P2 — Желательные улучшения (ускорение Home, отказ от `script.run`, самонастройка DCL без ADB)

### 7. Выделенная команда `pkg.install` (опционально)
- Сейчас DCL тихо устанавливает заглушку `monjaro_stub.apk` (`pm install -r -g <apk>`). Без выделенной команды это приходится делать через `script.run`.
- Если в будущем планируется убирать `script.run` из `DCL_CAPS`, стоит добавить команду `pkg.install` (`path`, опционально `sha256`, флаги `-r -g`, проверка что файл обычный, не симлинк). Если `script.run` остаётся в `DCL_CAPS` постоянно — не критично.

### 8. Batch-сворачивание окон (опционально, для ускорения кнопки «Домой»)
- Сейчас при нажатии «Домой» DCL делает `wm.list`, затем для каждой чужой задачи отдельное подключение (`wm.minimize` / `wm.move_to_back` / `wm.set_windowing_mode`).
- Поддержка массива `taskIds` в этих командах (или отдельной batch-команды) сократит число подключений к сокету до 1–2 и ускорит возврат на рабочий стол.

### 9. Команды для самонастройки прав DCL без ручного ADB (опционально)
Если есть цель избавить пользователя от ручного ввода ADB-команд на ГУ с установленным `rootsvc`, полезно открыть для `ras.dashing.tbox.launcher` (со строгой серверной проверкой, что меняется только сам вызывающий пакет и его компоненты):
- **`pkg.grant`** — только для `package == caller` и фиксированного белого списка прав DCL (`WRITE_SECURE_SETTINGS`, `MANAGE_ACTIVITY_STACKS`, `ACTIVITY_EMBEDDING`, `READ_LOGS`, `REAL_GET_TASKS`);
- **`settings.notif_listener.add`** — по аналогии с `settings.a11y.add`, для добавления `MediaControlNotificationListenerService` в `enabled_notification_listeners` без затирания чужих слушателей;
- **`settings.put`** (ограниченный для DCL) — для `global/policy_control` (`immersive.full=*`) и `global/enable_freeform_support` (`1`);
- *(по желанию)* **`wm.force_stop`** (`args: {"package": "..."}`) с защитой системных пакетов и самого лаунчера — для кнопки «Закрыть приложения» в доке.

### 10. Актуализация `docs/DCL_ROOT_SERVICE_FOR_VENDOR_RU.md`
Синхронизировать два противоречия в текущей документации с фактическим кодом `preRelease`:
- В §3.3 указано, что окно загрузки 60 с / 5 с «в общем клиенте не реализовано — делать в DCL», тогда как в §2, §8 и в `RootSvcClient.java` методы `waitBootWindow()` / `callWithBootWait()` уже реализованы.
- В таблице §6 для `busy` указано «сейчас не приходит», хотя в `ServiceMain.java` и §3.2 `ERR_BUSY` уже возвращается при переполнении очереди пула (`WORKER_QUEUE_CAPACITY = 8`).

---

## Итоговый минимум для запуска полной интеграции DCL

Для полного отказа DCL от `dclwm.dex` и `/sdcard/autorun.sh` на ГУ с `rootsvc` достаточно выполнить пункты **1, 2, 3 и 4** (P0 + удаление 20 мс поллинга в `RootSvcClient`). Пункты **5–10** можно дорабатывать итеративно без блокировки интеграции.
