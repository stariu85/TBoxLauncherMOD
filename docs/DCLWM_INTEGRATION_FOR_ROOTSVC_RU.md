# Интеграция `dclwm` в общую системную root-службу

Документ предназначен разработчику `vad.dashing.rootsvc`. Он описывает перенос актуальной реализации `dclwm` из DCL в общую службу так, чтобы виртуальными дисплеями и оконными функциями могли пользоваться не только DCL, но и другие разрешённые приложения.

Источник истины по текущему поведению — код `tools/dclwm` в репозитории DCL. На момент составления документа `Protocol.VERSION = 16`.

## 1. Цель и итоговая архитектура

Нужно получить один системный компонент, который:

- запускается самостоятельно после загрузки ГУ, без DCL, `/sdcard/autorun.sh` и `mb_daemon`;
- предоставляет общие команды управления задачами и окнами;
- создаёт виртуальные дисплеи, принимает клиентские `Surface`, передаёт туда приложения, касания, клавиши и фокус;
- различает клиентов по реальному UID и выдаёт только необходимые capabilities;
- изолирует виртуальные дисплеи разных приложений;
- сохраняет совместимость с DCL protocol v16 на время миграции;
- не предоставляет клиентам произвольный root shell.

Целевая схема:

```text
DCL / другое разрешённое приложение
        |
        | JSON API rootsvc или legacy socket dclwm
        v
RootSvc daemon, uid=0
  Helper / Session ------------------> ActivityManager / ActivityTaskManager / WindowManager
        |
        | запуск и контроль отдельного процесса
        v
VdAgent, uid=1000 (system)
  VirtualDisplay --------------------> DisplayManagerGlobal
  InputBridge -----------------------> InputManager
  IVdAgent Binder <------------------ авторизованные клиенты через RootSvc API
```

**Принципиально:** `Helper` и `VdAgent` нельзя бездумно объединять в один root-процесс. `VdAgent` специально понижает UID до `1000`, потому что на Android 9 виртуальный дисплей должен принадлежать `system`, а `InputManagerService.createInputForwarder(displayId)` проверяет и `INJECT_EVENTS`, и совпадение `callingUid` с `displayInfo.ownerUid`. UID относится ко всему процессу, поэтому для VD нужен отдельный процесс либо эквивалентный отдельный system-процесс общей службы.

## 2. Что именно переносить из DCL

### 2.1. Серверная часть

| Файл `tools/dclwm/src/vad/dashing/dclwm/` | Назначение | Как переносить |
| :--- | :--- | :--- |
| `Protocol.java` | Версия, имена сокетов, transaction codes, константы | Сохранить как контракт v16; DCL-specific значения вынести в конфигурацию совместимости |
| `Session.java` | Вся логика задач, окон, запуска на display и фокуса | Перенести максимально близко к оригиналу |
| `WindowTask.java` | Модель задачи, включая stack bounds, `visible`, `displayId` | Перенести без сокращения полей |
| `StackListParser.java` | Парсер реального `am stack list` на Android 9 | Обязателен |
| `Am.java`, `AmFailure.java`, `ProcessAm.java` | Запуск `am`/`cmd` без shell, таймаут и ограничение вывода | Перенести; не заменять на неограниченный `Runtime.exec` |
| `InputBridge.java`, `DisplayInputDelegate.java` | Передача input на конкретный display | Перенести |
| `VdAgent.java` | Создание VD, Surface, input, Binder API | Перенести и доработать для нескольких владельцев |
| `VdAgentDelegate.java` | Связь `Session` с supervisor VD | Перенести или заменить аналогичным интерфейсом |
| `TaskRemoveDelegate.java` | Переопределяемое удаление задачи | Перенести |
| `Helper.java` | Root socket server и supervisor `VdAgent` | Использовать как основу legacy adapter и process supervisor |
| `LauncherUid.java` | Получение UID DCL из `pm` | Для общей службы заменить общим резолвером UID/пакетов |

### 2.2. Клиентская часть и старый запуск

- `Client.java` — эталонный клиент legacy socket; оставить в compatibility package и тестах, не встраивать в daemon как серверную зависимость.
- `VdAgentInputClient.java` из `launcher/src/main/java/vad/dashing/dclwm/` — эталон очередей Binder input/focus; полезен как основа общей клиентской библиотеки.
- `DclwmInputStreamClient.java` — клиент старого бинарного `INPUT_STREAM`; текущий VD-режим DCL использует Binder, а не этот канал.
- `Starter.java` и `ArmScript.java` в общую службу **не переносить как механизм запуска**. Они реализуют путь через APK DCL, `/sdcard`, autorun и property `vendor.autorun.sdcard.logfile`. В `rootsvc` запуск должен быть собственным.

Не копировать зависимости на `vad.dashing.tbox`, `DclLogRecorder`, `RootOrchestrator` или файлы приватного каталога DCL. Серверный `tools/dclwm` от них независим; такую независимость нужно сохранить.

## 3. Сборка и размещение кода

1. Сохранить Java 8-совместимость и `minApi 28`. Основная целевая прошивка — Android 9/API 28, хотя в коде есть reflection fallback для более новых Android.
2. Если daemon уже собирается как Java/DEX-модуль, включить серверные исходники непосредственно в него. Если используется отдельный helper DEX, собирать его из общего source set, а не копировать готовый `dclwm.dex` из APK DCL.
3. DEX хранить в стабильном root-owned каталоге `rootsvc`, например в уже принятом в службе `helpers/`. Не использовать `/data/user/0/ras.dashing.tbox.launcher/files/dclwm.dex`.
4. Обновление DEX выполнять через запись во временный файл, `fsync` и атомарный `rename`. Нельзя перезаписывать файл, который текущий `app_process` мог отобразить в память.
5. Версия helper и версия VD Binder должны проверяться отдельно от версии APK `rootsvc`. До завершения миграции DCL обе равны `16`.
6. `Protocol.VERSION` и transaction codes нельзя менять независимо от клиентов. Новые Binder-операции в будущем добавлять только новыми номерами; существующие номера и порядок полей не переставлять.

Для проверки оригинала перед переносом в DCL используется `tools/dclwm/build.sh`: сначала запускается `SessionTest`, затем компиляция против `android-28/android.jar` и D8 с `--min-api 28`. В `rootsvc` нужно перенести тесты в собственный test task, чтобы сборка без них не считалась полноценной проверкой.

## 4. Жизненный цикл процессов

### 4.1. Root helper

Служба должна:

- запускать helper после инициализации собственного daemon, не дожидаясь монтирования `/sdcard`;
- перед запуском проверять не только PID, но и ответ `VERSION`;
- хранить PID в root-owned каталоге службы;
- перед `kill` сверять `/proc/<pid>/cmdline`, чтобы не завершить переиспользованный PID;
- использовать ограниченный пул потоков и bounded queue;
- читать входной запрос в worker с socket timeout, а не бесконечно блокировать accept-поток;
- при переполнении очереди возвращать `busy`, а не зависать или безгранично создавать потоки;
- вести ротируемый/ограниченный по размеру журнал с PID, UID клиента, командой, результатом и длительностью.

Текущий `Helper` использует abstract local socket `dclwm`, пул 4–16 потоков, очередь 32 и read timeout 2 с. Это ориентир, а не требование сохранить все числа. Для legacy socket необходимо сохранить сам протокол и своевременные ответы.

### 4.2. System VdAgent

- Запускать лениво по первой VD-операции или заранее при включённой VD-функции — это решение службы.
- Стартовать из root-процесса, выполнить `setgid(1000)`, затем `setuid(1000)` и проверить фактический `Process.myUid() == 1000`. При неудаче процесс обязан завершиться, а не продолжать работать с непредсказуемыми правами.
- Подготовить main `Looper`: создание VD и callback-и используют `Handler(Looper.getMainLooper())`.
- Не перезапускать `VdAgent` при обычном перезапуске root helper: это разрушит живые VD и вызовет визуальный fallback. Перезапускать его при несовместимой версии, смерти процесса или неисправности.
- После запуска проверять `PING` на control socket и `VD_TX_PING` через Binder. Наличие PID-файла не означает готовность.
- Устранить жёсткий fallback `CLASSPATH` на приватный DEX DCL. Путь должен всегда принадлежать конфигурации `rootsvc`.
- Не требовать установленного или запущенного DCL для старта и регистрации агента в самой `rootsvc`.

### 4.3. SELinux

Даже корректного UID недостаточно при enforcing SELinux. На целевой прошивке проверить разрешения для:

- запуска `app_process` и смены UID/GID;
- обращения к activity/window/display/input services;
- создания system virtual display и input forwarder;
- abstract local sockets;
- вызова ContentProvider из system-процесса;
- чтения DEX и записи PID/log только в разрешённых каталогах.

Отказ нужно исправлять точечными правилами для домена `rootsvc`, а не переводом всего ГУ в permissive и не запуском всех компонентов под неограниченным доменом.

## 5. Авторизация и capabilities

### 5.1. Идентичность клиента

Доверять можно только:

- `LocalSocket.getPeerCredentials().uid` для socket API;
- `Binder.getCallingUid()` для Binder и ContentProvider API.

Нельзя принимать `packageName`, `uid` или `caller` из JSON/Bundle как доказательство личности. Пакеты для UID получать через `PackageManager.getPackagesForUid(uid)` и сверять с серверным allowlist. Кэш UID после переустановки/удаления пакета нужно инвалидировать; текущий пятисекундный кэш DCL можно заменить корректным общим механизмом.

UID `0` и `1000` разрешать только на внутренних каналах службы. Сам факт system/root UID не должен превращать публичный provider в неограниченный интерфейс регистрации Binder.

### 5.2. Разделить полномочия

Минимально рекомендуемые группы:

| Capability | Операции | Комментарий |
| :--- | :--- | :--- |
| `wm.read` | Список задач | Раскрывает пакеты, Activity, bounds и видимость; не выдавать всем VD-клиентам автоматически |
| `wm.manage` | Resize, minimize, windowing mode, move to back, dismiss | Высокий уровень доступа к чужим окнам |
| `wm.force_stop` | Force stop пакета | Выдавать отдельно; по умолчанию запрещено |
| `vd.use` | Создание и управление **собственными** VD | Основная capability для обычных клиентов |
| `vd.launch` | Запуск/перемещение задач на собственный VD | Проверять владельца display |
| `vd.input` | Touch/key/focus на собственный VD | Проверять владельца display на каждый вызов |
| `vd.admin` | Аварийная очистка чужих VD | Только внутренний административный интерфейс, не обычным приложениям |

Для DCL нужен полный текущий набор `wm.*`, запуск на display, input/focus и VD. Для новых приложений по умолчанию достаточно `vd.use`; остальное добавлять явно. Существующий `Allowlist.DCL_CAPS` можно оставить как профиль DCL, но рядом нужен общий механизм профилей по пакетам, а не единый allowlist «DCL и root».

Сохранить защищённый список пакетов, задачи которых нельзя закрывать, перемещать или менять через обычный `wm.manage`: как минимум активный HOME/DCL и сама служебная APK. Не разрешать клиенту отключать эту защиту аргументом запроса. `script.run` не требуется для реализации VD и не должен быть следствием выдачи `vd.use`.

## 6. Перенос оконной логики `Session`

### 6.1. Чтение задач: сохранить актуальный порядок fallback

В актуальном `Session.read()` порядок не такой, как в ранних версиях интеграционного плана:

1. `IBinder.shellCommand("stack", "list")` через ActivityManager;
2. `getAllStackInfos()` через ActivityTaskManager/ActivityManager;
3. отдельный процесс `am stack list` и `StackListParser`.

Первый путь предпочтителен на проблемной vendor Android 9 прошивке: `Configuration.readFromParcel()` при `getAllStackInfos()` может падать с parcel/OOM-ошибками и создавать огромный мусор. После характерной `BadParcelableException`, `ClassNotFoundException`, OOM или сообщения `Failed to allocate` Binder StackInfo API отключается до перезапуска процесса. Этот защитный код нельзя потерять при «упрощении» переноса.

Во внутренней модели каждой задачи обязательны:

```text
id, stackId, packageName, activity, mode,
left, top, right, bottom,
stackLeft, stackTop, stackRight, stackBottom,
visible, displayId
```

`visible` нельзя жёстко заменять на `true`. Для `minimize` успех проверяется именно по **stack bounds** `2000,2000,2200,2200`; одних task bounds недостаточно.

### 6.2. Мутации ActivityManager

- Все связанные оконные мутации выполнять под общим `amMutationLock`, как в `Session.handle()`. Особенно важны `RESTORE_FREEFORM` и split, где нельзя вклиниваться между сменой режима, чтением нового stack и resize.
- Сначала использовать Binder-методы с учётом разных сигнатур, затем CLI fallback.
- Не считать отсутствие Java-исключения достаточным успехом: resize/minimize/dismiss и размещение на display проверять повторным чтением состояния.
- Сохранить retry: обычно 2 повтора с паузой 50 мс для bounds; split — до 3 проверок с паузой 75 мс.
- `ProcessAm` должен сохранить timeout 8 с, ограничение вывода 512 КиБ, drain stdout/stderr и принудительное завершение процесса при timeout.
- При timeout/interrupted `am start` не повторять запуск вслепую: это может создать дублирующий запуск. Fallback на вариант без `--windowingMode` допустим только при распознанной ошибке неподдерживаемого аргумента.

### 6.3. Семантика основных операций

| Legacy команда | Предлагаемая команда rootsvc | Обязательное поведение |
| :--- | :--- | :--- |
| `LIST` | `wm.list` | Полный список с реальными `visible` и `displayId` |
| `RESIZE task l t r b` | `wm.resize` | Resize stack + task, затем проверка task bounds |
| `RESTORE_FREEFORM task l t r b` | `wm.restore_freeform` | Mode 5, повторно прочитать новый stack, resize stack + task, проверка |
| `MINIMIZE task` | `wm.minimize` | Перенести stack в `2000,2000,2200,2200`, проверить stack bounds |
| `DISMISS task` | `wm.dismiss` | Удалить stack и проверить исчезновение задачи |
| `FORCE_STOP pkg` | `wm.force_stop` | Отдельная capability, защищённые пакеты запрещены |
| `MOVE_TASK_TO_BACK [task]` | `wm.move_to_back` | Binder `moveTaskToBack`; batch-вариант можно сохранить отдельно |
| `SET_WINDOWING_MODE [task] [mode]` | `wm.set_windowing_mode` | Mode `0..15`; batch не должен молча выдавать общий успех за невыполненные задачи |
| `DONT_OVERRIDE_DISPLAY display` | внутренний вызов | Вызывать автоматически при создании VD и перед запуском на нём |
| `LAUNCH_ON_DISPLAY display pkg [component]` | `vd.launch` | Fullscreen mode 1, перемещение существующего stack, запуск и повторная проверка display |
| `LAUNCH_SPLIT_ON_DISPLAYS ...` | `vd.launch_split` | Два разных owned display, проверка обеих задач и точечное пересоздание только misplaced task |
| `MOVE_PKG_TO_DISPLAY pkg display` | `vd.move_package` | Все задачи пакета, fullscreen + move stack; `not_found`, если задач нет |
| `SEND_KEY display keyCode` | `vd.send_key` | Только owned display; DOWN/UP, результат обеих инъекций |
| `FOCUS_DISPLAY display` | `vd.focus` | Только owned display; выбрать верхнюю не-launcher задачу и проверить фокус |
| `REGISTER_VD_AGENT` | `vd.ensure_agent` | Гарантировать запуск system agent и регистрацию его Binder |

Для новых JSON API придерживаться общего формата `rootsvc`: `bad_args`, `forbidden`, `not_found`, `failed`, `busy`, `unsupported`. Не превращать ошибку аргументов в `not_found` и не возвращать `ok: true` без фактической верификации там, где она предусмотрена.

Примеры запросов (поле `id` условное и должно соответствовать общему клиентскому протоколу):

```json
{"v":1,"id":"r1","cmd":"vd.ensure_agent","args":{}}
```

```json
{"v":1,"id":"r2","cmd":"vd.launch","args":{"displayId":7,"packageName":"ru.yandex.yandexnavi","component":"ru.yandex.yandexnavi/.MainActivity"}}
```

```json
{"v":1,"id":"r3","cmd":"vd.focus","args":{"displayId":7}}
```

Если существующий `RootSvcProtocol` требует другой стиль имён args, сохранить его, но семантику и ошибки из таблицы не менять.

## 7. Legacy socket protocol v16 для DCL

На переходном этапе проще всего оставить abstract socket `dclwm` как тонкий adapter к общей реализации `Session`.

Правила транспорта:

- одна текстовая UTF-8 команда на соединение;
- команда заканчивается `\n`;
- обычный ответ — одна строка `OK...` или `ERR...`;
- `LIST` возвращает `OK\n`, строки задач, затем `END\n`;
- `VERSION` возвращает ровно `OK 16\n`;
- клиентские timeout: 3 с для коротких команд и 12 с для долгих launch/dismiss/register;
- соединение закрывается после ответа, кроме специального `INPUT_STREAM`.

Формат строки `LIST`:

```text
task id=406 stack=4 pkg=ru.yandex.yandexnavi activity=ru.yandex.yandexnavi.Main mode=freeform bounds=344,37,1920,1000 visible=1 display=0
```

Особенности совместимости:

- `ERR unknown` для неизвестной команды: клиент DCL использует его как признак fallback для `RESTORE_FREEFORM` и `SET_WINDOWING_MODE_BATCH`;
- `SET_WINDOWING_MODE_BATCH` возвращает `OK <число переключённых>`;
- `LAUNCH_SPLIT_ON_DISPLAYS` может вернуть `OK recreated=left,right`; клиент принимает любой ответ, начинающийся с `OK`;
- unauthorized peer получает `ERR forbidden` до выполнения команды;
- размеры и диапазоны: task ID `>= 0`, координаты `-100..4000`, windowing mode `0..15`, display ID `0..10000`, но публичные операции с VD требуют `displayId > 0`;
- package/component передаются как отдельные безопасные токены, без shell interpolation; `-` в split означает отсутствие component.

Не направлять новые приложения на этот текстовый протокол, если у них есть доступ к основному JSON API. Legacy socket нужен для обратной совместимости и должен использовать тот же серверный authorization/ownership слой, а не обходить его.

## 8. VdAgent: создание виртуальных дисплеев

### 8.1. Обязательные параметры Android 9

`VdAgent` вызывает скрытый `DisplayManagerGlobal.createVirtualDisplay` через reflection, без `MediaProjection` и без системного диалога согласия. Контекст сообщает package name `android`.

Основные flags:

```text
VIRTUAL_DISPLAY_FLAG_PUBLIC          = 1
VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY = 8
VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH   = 64
```

Сначала пробуются все три flags; при неудаче — fallback `PUBLIC | OWN_CONTENT_ONLY`. После создания:

- сохранить `VirtualDisplay`, реальный `displayId`, width/height/density и текущий `Surface`;
- вызвать `dontOverrideDisplayInfo(displayId)`;
- создать input forwarder заранее (`warmUp`);
- инвалидировать focus cache для display;
- вернуть клиенту реальный `displayId > 0`; `-1` означает ошибку.

`displayId` не является постоянным идентификатором между release/recreate. Клиент всегда использует значение, возвращённое последним успешным `ATTACH_SURFACE`.

При повторном attach существующего slot нужно выполнить `resize` при изменении параметров и `setSurface(newSurface)`, затем освободить прежнюю agent-side Surface-ссылку. `SET_SURFACE_NULL` отсоединяет Surface, но сохраняет VD. `RELEASE_SLOT` дополнительно удаляет forwarder, инвалидирует focus cache и делает `VirtualDisplay.release()`.

### 8.2. Обязательная доработка для нескольких приложений

Текущий DCL `VdAgent` одноклиентский:

- слоты — один глобальный массив `0..9`;
- `linkClientDeathLocked()` заменяет прежний `linkedClientToken`;
- смерть последнего token отсоединяет все Surface;
- `RELEASE_ALL` освобождает все слоты;
- авторизация Binder разрешает только root, system и UID DCL.

**Простое добавление других UID в `isAllowedBinderCaller()` небезопасно и недопустимо.** До выдачи API другим приложениям реализовать:

1. Ключ владения `(ownerUid, slotIndex)`, где `ownerUid = Binder.getCallingUid()`.
2. Отдельные `clientToken` и `DeathRecipient` для каждого владельца. Новый attach одного приложения не отменяет death subscription другого.
3. Индекс `displayId -> ownerUid`, заполняемый при создании и очищаемый при release.
4. Проверку владельца в `SET_SURFACE_NULL`, `RESIZE`, `RELEASE_SLOT`, `FORWARD_MOTION`, `FORWARD_KEY`, `FOCUS_DISPLAY`.
5. `RELEASE_ALL` должен освобождать только слоты вызывающего UID. Глобальный release оставить отдельному внутреннему `vd.admin`.
6. При смерти клиента очищать только его Surface/VD/forwarder/focus cache. Не трогать ресурсы остальных.
7. Уникальные имена VD, например `dcl_vd_u<uid>_s<slot>`, либо эквивалентное уникальное именование в рамках службы.
8. Лимиты и на клиента, и глобально. Текущие 10 slot-ов — верхняя граница протокола DCL, а не разрешение каждому приложению безгранично расходовать память и Surface buffers.
9. `vd.launch`, `vd.move_package`, `vd.launch_split`, `vd.send_key` и legacy `INPUT_STREAM` должны применять ту же ownership map. Одна проверка в Binder не защищает обход через socket.
10. Запуск на собственный VD не должен незаметно забирать существующую задачу с чужого VD. Если исходный display принадлежит другому UID, запрещать перемещение без отдельного `wm.manage`; то же правило действует для split и `move_package`.
11. Если два пакета делят UID, они считаются одним security principal. Если это нежелательно, нужна отдельная более строгая модель с signature permission; различать их по строке пакета в args нельзя.

Для DCL сохранить slot index `0..9`; текущий UI использует шесть слотов `0..5`. Не выдавать клиенту чужой VD по известному `displayId`.

`isAllowedBinderCaller()` в самом `VdAgent` должен сверять реальный caller UID с общим allowlist/capabilities `rootsvc`. Проверки только в ContentProvider недостаточно: полученный Binder может быть передан другому процессу, поэтому каждая транзакция обязана заново проверять `Binder.getCallingUid()` и владение ресурсом.

## 9. Регистрация и выдача IVdAgent Binder

### 9.1. Почему нужен отдельный канал

Binder нельзя передать через текстовый JSON/socket ответ. Поэтому командный канал отвечает за готовность агента, а системный Android IPC — за получение Binder.

Рекомендуемая схема для общей службы:

1. В APK `rootsvc` есть ContentProvider с существующим authority службы. Если новый authority всё же нужен, можно использовать `vad.dashing.rootsvc.api` как условное имя, но оно должно быть зафиксировано в манифесте и клиентской документации.
2. Внутренний метод `registerVdAgent` принимает от system/root процесса Bundle:
   - `vd_binder: IBinder`;
   - `version: int`.
3. Provider проверяет `Binder.getCallingUid()`, сохраняет Binder и версию и подписывается на `linkToDeath`.
4. Внешний метод `getVdAgent` доступен только пакетам с `vd.use`. Ответ:
   - `status = "ok"`;
   - `vd_binder`;
   - `version = 16`.
5. Если агент ещё не готов, возвращать `status = "error"`, стабильный `errorCode` (`not_ready`, `forbidden`, `invalid_args`) и человекочитаемое `message`. Клиент сначала вызывает `vd.ensure_agent` в фоновом потоке, затем повторяет `getVdAgent`.
6. Клиент вызывает `linkToDeath` на полученном Binder и перед каждой серией операций проверяет `isBinderAlive`, версию и `VD_TX_PING`.
7. После смерти Binder клиент сбрасывает свои display ID и повторяет ensure/get; старые display ID нельзя переиспользовать.

ContentProvider-клиенты должны использовать `acquireUnstableContentProviderClient`, один вызов и немедленный `close()`. Не удерживать provider client или курсоры. Сам `VdAgent`, получая provider через `IActivityManager.getContentProviderExternal`, обязан в `finally` вызвать `removeContentProviderExternal`. Provider отвечает только за выдачу Binder; это не отменяет повторную авторизацию каждого вызова внутри `VdAgent`.

### 9.2. Совместимость с текущим DCL

Пока DCL не переведён на общий `getVdAgent`, сохранить существующий push:

```text
authority = ras.dashing.tbox.launcher.api
method    = registerVdAgent
extras    = vd_binder: IBinder, version: 16
```

DCL принимает этот метод только от UID `0`, `1000` или собственного UID. Старый `REGISTER_VD_AGENT` должен по-прежнему запускать agent и инициировать этот push. При этом внутренний запуск/регистрация агента в `rootsvc` не должны зависеть от доступности DCL provider.

После перевода DCL на общий provider DCL-specific push можно удалить отдельным этапом, только после проверки обновлённого DCL на ГУ.

## 10. Точный IVdAgent Binder protocol v16

Это raw Binder protocol, а не сгенерированный AIDL. Descriptor:

```text
vad.dashing.dclwm.IVdAgent
```

Для каждого синхронного вызова клиент:

1. создаёт `Parcel data` и `Parcel reply`;
2. вызывает `data.writeInterfaceToken(descriptor)`;
3. записывает поля строго в указанном порядке;
4. вызывает `binder.transact(code, data, reply, 0)`;
5. вызывает `reply.readException()`;
6. читает результат;
7. освобождает оба Parcel в `finally`.

Не использовать `FLAG_ONEWAY` для текущих операций: клиент ждёт результат input/focus и коды ошибок.

| Code | Имя | Поля `data` после interface token | Ответ после `readException()` |
| ---: | :--- | :--- | :--- |
| 1 | `VD_TX_PING` | Нет | `int version`, сейчас 16 |
| 2 | `VD_TX_ATTACH_SURFACE` | `int slot`; `IBinder clientToken`; `int surfacePresent`; если 1, то `Surface` через `writeToParcel`; `int width`; `int height`; `int densityDpi` | `int displayId`, ошибка `-1` |
| 3 | `VD_TX_SET_SURFACE_NULL` | `int slot` | Нет |
| 4 | `VD_TX_RESIZE` | `int slot`; `int width`; `int height`; `int densityDpi` | Нет |
| 5 | `VD_TX_RELEASE_ALL` | Нет | Нет; в общей версии действует только на caller UID |
| 6 | `VD_TX_FORWARD_MOTION` | См. ниже | `int 1/0` — успех forward |
| 7 | `VD_TX_FORWARD_KEY` | `int displayId`; `int keyCode` | `int 1/0` |
| 8 | `VD_TX_RELEASE_SLOT` | `int slot` | Нет |
| 9 | `VD_TX_FOCUS_DISPLAY` | `int displayId`; `int focusFlags` | `int 1/0`; затем `String details` |

`FOCUS_FLAG_REFRESH_CACHE = 1`. Если бит 0 установлен, сервер не использует cached focus target. Клиент должен записывать flags всегда, хотя старый сервер умеет читать отсутствующее поле как 0.

Формат `VD_TX_FORWARD_MOTION`:

```text
int   displayId
int   action                 // полный MotionEvent.action, включая pointer index
long  downTime
long  eventTime
int   metaState
int   pointerCount           // 1..10
repeat pointerCount times:
    int   pointerId
    float x                  // уже в координатах виртуального дисплея
    float y
    float pressure
    float size
```

Дополнительные требования сервера:

- на каждый вызов выполнять `data.enforceInterface(descriptor)`;
- валидировать slot, display, размеры, density и pointer count до чтения массивов/создания объектов;
- не допускать чтение произвольного количества pointer-записей из Parcel;
- `MotionEvent` создавать с `InputDevice.SOURCE_TOUCHSCREEN`, сохраняя action, pointer ID и timestamps;
- для UP/POINTER_UP/CANCEL не подменять pressure; для остальных событий текущий DCL использует pressure `1.0`, если клиент передал `<= 0`;
- всегда `recycle()` созданному `MotionEvent`;
- unauthorized caller получает `SecurityException`, а не молча выполненную операцию;
- runtime failure одной транзакции не должен завершать весь agent без необходимости.

Пример получения Binder из общего provider (Kotlin, вызывать вне main thread):

```kotlin
val client = context.contentResolver.acquireUnstableContentProviderClient(ROOTSVC_AUTHORITY)
    ?: error("RootSvc provider unavailable")
val bundle = try {
    client.call("getVdAgent", null, null)
} finally {
    client.close()
}
if (bundle?.getString("status") != "ok") {
    error(bundle?.getString("errorCode") ?: "unknown_error")
}
val binder = bundle.getBinder("vd_binder") ?: error("Missing vd_binder")
val version = bundle.getInt("version")
check(version == 16) { "Unsupported VdAgent version=$version" }
```

Пример масштабирования координат на стороне клиента:

```kotlin
val scaleX = vdWidth.toFloat() / hostViewWidth.toFloat()
val scaleY = vdHeight.toFloat() / hostViewHeight.toFloat()
// x = event.getX(i) * scaleX; y = event.getY(i) * scaleY
```

## 11. Input и фокус: производительность и порядок

Для Android 9 основной путь — `InputManager.createInputForwarder(displayId)` и `IInputForwarder.forwardEvent(event)`. Для Android 10+ в `InputBridge` есть fallback через `InputEvent.setDisplayId()` и `injectInputEvent(..., INJECT_INPUT_EVENT_MODE_ASYNC)`. Его нужно сохранить, но основной приёмочный стенд — реальная Android 9 прошивка ГУ.

Клиентская реализация должна:

- не выполнять socket/Binder I/O на main thread;
- сохранять строгий FIFO для DOWN/MOVE/UP/CANCEL;
- объединять только подряд идущие `ACTION_MOVE` для того же display;
- никогда не объединять или отбрасывать DOWN/UP/CANCEL/KEY;
- иметь bounded queue; у DCL размер 128;
- при потере Binder/socket не пытаться бесконечно накапливать события;
- BACK отправлять как DOWN и UP, а не только один KeyEvent;
- focus выполнять на отдельном worker, чтобы медленный ActivityManager не задерживал touch;
- coalesce повторных focus requests к последнему display допустим, input queue при этом не блокируется.

В `Session` focus target cache имеет TTL 10 с. Его нужно инвалидировать при attach/detach/release VD и после запуска/перемещения задач. При выборе задачи для фокуса исключать HOME/launcher, предпочитать видимый и верхний stack/task, затем проверять, что фокус действительно оказался на совместимом display. Старый `FOCUS_DISPLAY` через root helper остаётся fallback, но для VD основной путь — system `VdAgent`.

### 11.1. Старый бинарный `INPUT_STREAM` (только если нужен legacy)

Текущий VD DCL использует Binder transactions 6/7/9. Переносить `INPUT_STREAM` для новых клиентов не требуется. Если он сохраняется для старых клиентов:

1. клиент открывает socket `dclwm` и отправляет `INPUT_STREAM\n`;
2. после авторизации сервер отвечает `OK\n`;
3. read timeout снимается, соединение остаётся открытым;
4. далее идут binary packets в big-endian формате `DataOutputStream`, без ответа на каждый packet.

| Type | Содержимое после `byte type` |
| ---: | :--- |
| 1 — motion | `int displayId, int action, long downTime, long eventTime, int metaState, int source, int pointerCount`, затем на каждый pointer `int id, float x, float y, float pressure, float size` |
| 2 — key | `int displayId, int action, int keyCode, long downTime, long eventTime` |
| 3 — evict | `int displayId` |

Для общей службы каждый packet также обязан проходить ownership check. Один только handshake авторизует канал, но не даёт права вводить события в чужой display.

## 12. Интеграция с JSON API и capabilities rootsvc

В `hello.caps` для DCL и других клиентов добавлять только реально работающие команды. Не сообщать VD capability до того, как одновременно работают:

- `vd.ensure_agent`;
- получение Binder через provider;
- attach/resize/detach/release;
- launch на owned display;
- touch/key/focus;
- очистка по death/release.

Полезно дополнительно вернуть версии в capabilities/status:

```json
{
  "dclwmProtocolVersion": 16,
  "vdBinderVersion": 16,
  "vdMultiClient": true
}
```

Это новые диагностические поля, а не замена существующему списку caps. Клиент не должен определять готовность VD только по установленной версии APK `rootsvc`.

Если старая реализация `wm.list` уже существует, её нужно перевести на общий `Session.read()`, а не оставлять второй независимый парсер. Иначе `wm.*` и `vd.*` будут по-разному видеть задачи, `visible`, stack bounds и display IDs.

## 13. Рекомендуемый план внедрения

### Этап 0. Зафиксировать поведение

- Перенести и запустить `SessionTest`.
- Добавить fixtures реального `am stack list` с Android 9 ГУ, включая display != 0, `visible=false` и off-screen stack.
- Зафиксировать raw Binder v16 тестами Parcel: для каждого transaction code записать и прочитать поля в точном порядке.

### Этап 1. Общий оконный backend

- Перенести `Session`, модель задач и process wrapper.
- Подключить существующие `wm.*` к этому backend.
- Включить legacy socket для DCL с прежними ответами. На устройстве его единственным владельцем должен быть `rootsvc`; старый helper не должен параллельно занимать то же имя.
- Проверить все режимы Home, resize/restore, list и split на устройстве.
- Пока не удалять fallback-запуск `dclwm` из DCL, если общий путь ещё не прошёл приёмку. На устройстве с работающим `rootsvc` protocol v16 DCL должен обнаруживать уже запущенный совместимый helper и не создавать второй.

### Этап 2. System VdAgent

- Добавить независимый process supervisor и system UID check.
- Перенести создание VD, Surface lifecycle, InputBridge и focus.
- Реализовать push совместимости в DCL и внутреннюю регистрацию в `rootsvc`.
- Проверить одиночный VD, split, изменение DPI, touch, BACK и перезапуск helper без потери VD.

### Этап 3. Общий API для других программ

- Реализовать `getVdAgent` и per-UID capabilities.
- Реализовать per-client slot ownership, death recipients и ограничение ресурсов.
- Добавить отрицательные тесты на чужие slot/display и `RELEASE_ALL`.
- Только после этого разрешать `vd.use` приложениям, отличным от DCL.

### Этап 4. Отказ DCL от собственного helper

- Перевести DCL с legacy socket на основной `RootSvcClient` и с DCL provider push на общий `getVdAgent`.
- Удалить watcher/ensure, копирование `dclwm.dex`, autorun и DEX asset только после успешной OTA/rollback-проверки.
- На переходный период предусмотреть явный feature flag fallback на старую схему. Не оставлять два активных daemon, одновременно слушающих `dclwm`/`dclwm_vd`.
- После миграции всех клиентов удалить legacy socket и DCL-specific push отдельным изменением протокола.

## 14. Приёмочные испытания на ГУ

### 14.1. Базовые окна

- `LIST` показывает физический display 0 и VD с корректными bounds/mode/visible.
- Resize реально применяется; при подменённом/неуспешном `am` ответ не `OK`.
- Minimize паркует stack в `2000,2000,2200,2200`; повторный `LIST` это отражает.
- Restore из fullscreen сначала меняет mode, затем использует новый stack и не даёт полноэкранной вспышки.
- Move to back, fullscreen batch, dismiss и force stop не затрагивают защищённый launcher.
- Неизвестная/битая команда и отрицательные ID возвращают корректные ошибки без падения daemon.

### 14.2. VD и запуск приложений

- Первый attach создаёт VD и возвращает положительный display ID.
- Повторный attach того же owned slot не создаёт лишний VD; replace Surface не оставляет старый буфер.
- Resize и смена DPI применяются к существующему VD.
- Запуск нового и уже работающего singleTask приложения оставляет его на требуемом display.
- Split помещает левое и правое приложения на разные VD; при ошибке пересоздаётся только misplaced task.
- `SET_SURFACE_NULL` скрывает содержимое без уничтожения VD; `RELEASE_SLOT` освобождает VD.
- После release старый display ID не используется повторно клиентом.

### 14.3. Ввод и фокус

- Tap, swipe, long press, multi-touch и BACK работают в приложении на VD.
- Координаты совпадают при одиночном VD, split и после изменения ширины панели.
- Серия MOVE не создаёт нарастающую задержку; UP не теряется.
- Касание второй панели переводит фокус на её display, клавиатура/BACK идут туда же.
- Медленный focus request не блокирует последующие touch events.
- Отсутствие задачи на display возвращает `not_found`/failure, а не фиктивный успех.

### 14.4. Жизненный цикл и обновление

- Холодная загрузка без смонтированной `/sdcard` не мешает позднее запустить VD.
- Перезапуск root helper сохраняет живой compatible VdAgent.
- Обновление несовместимой версии корректно завершает оба старых процесса и не оставляет занятые sockets.
- Смерть DCL очищает только DCL resources; повторный запуск получает новый Binder и display IDs.
- Смерть/перезапуск `rootsvc` не оставляет вечно занятые Surface и сиротские процессы без supervision.
- Откат на предыдущую версию не запускает два конкурирующих daemon.

### 14.5. Несколько клиентов и безопасность

Для двух тестовых приложений A и B с разными UID:

- A и B одновременно создают slot 0 и получают разные VD;
- B не может resize/detach/release/input/focus чужой display;
- `RELEASE_ALL` от B не влияет на A;
- attach B не отменяет death recipient A;
- смерть B не отсоединяет Surface A;
- исчерпание лимита B не мешает A;
- поддельное имя пакета в args не даёт доступ;
- VD-клиент без `wm.manage` не может изменить чужие задачи;
- VD-клиент без `wm.force_stop` не может остановить пакет;
- попытка вызвать launch/input/focus на display 0 или чужой VD запрещена политикой;
- внутренний `registerVdAgent` от обычного приложения отклоняется.

## 15. Диагностика

Минимально логировать:

- PID/UID и версию Helper/VdAgent при старте;
- результат смены UID на 1000;
- UID клиента, capability check и причину отказа;
- slot, owner UID, display ID, размеры/DPI при attach/resize/release;
- binder death и чистку ресурсов конкретного owner;
- создание/ошибку input forwarder;
- display ID, результат и диагностические details при focus failure;
- фактический fallback `am shell -> StackInfo Binder -> am exec`;
- длительность долгих операций и `busy` при переполнении.

Не логировать содержимое произвольных Bundle, OAuth-токены, пароли и полные потоки MotionEvent MOVE. Для touch достаточно DOWN/результата и координат при отладке.

Ошибки `createVirtualDisplay`, `createInputForwarder`, `BadParcelableException`, parcel allocation/OOM и SELinux denial нужно различать в журнале: у них разные причины и способы исправления.

## 16. Критерии готовности

Интеграцию можно считать завершённой только когда:

- [ ] `rootsvc` самостоятельно запускает root helper и system VdAgent без DCL и `/sdcard/autorun.sh`.
- [ ] `SessionTest` и перенесённые protocol/ownership tests проходят в сборке `rootsvc`.
- [ ] DCL protocol v16 работает без изменения transaction codes и Parcel order.
- [ ] Все оконные команды возвращают проверенный результат и корректные ошибки.
- [ ] VD attach/resize/detach/release, launch/split, touch/key/focus проверены на Android 9 ГУ.
- [ ] Реализована изоляция `(UID, slot)` и `displayId -> UID`; `RELEASE_ALL` не является глобальным для обычного клиента.
- [ ] Другие приложения получают Binder только через авторизованный общий API.
- [ ] Перезапуски, обновление, смерть клиента и нехватка ресурсов не разрушают чужие VD.
- [ ] Документация `rootsvc` содержит capabilities, provider contract, ошибки, лимиты и пример клиента.
- [ ] Только после отдельной миграции DCL удалены его DEX asset, autorun и compatibility push.

## 17. Исходники DCL для сверки

- `tools/dclwm/src/vad/dashing/dclwm/Protocol.java` — константы protocol v16.
- `tools/dclwm/src/vad/dashing/dclwm/Session.java` — команды, fallback, верификация и фокус.
- `tools/dclwm/src/vad/dashing/dclwm/VdAgent.java` — system VD и Binder server.
- `tools/dclwm/src/vad/dashing/dclwm/InputBridge.java` — Android 9 input forwarder и fallback.
- `tools/dclwm/src/vad/dashing/dclwm/Helper.java` — socket server и supervisor.
- `tools/dclwm/test/SessionTest.java` — поведенческие тесты.
- `launcher/src/main/java/vad/dashing/dclwm/Client.java` — legacy client.
- `launcher/src/main/java/vad/dashing/dclwm/VdAgentInputClient.java` — очереди Binder input/focus.
- `launcher/src/main/java/vad/dashing/tbox/api/DclLauncherApiProvider.kt` — текущий DCL `registerVdAgent`.
- `launcher/src/main/java/vad/dashing/tbox/ui/launcher/LauncherVirtualDisplayManager.kt` — реальный порядок вызовов клиента DCL.

Связанный документ `ROOTSVC_IMPROVEMENTS_FOR_DCL_RU.md` описывает первоначальный перенос `wm.*`. Для виртуальных дисплеев, multi-client изоляции и актуального порядка чтения стеков использовать настоящий документ.
