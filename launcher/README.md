# Standalone TBox Launcher (`:launcher`)

Отдельное Android HOME-приложение на базе Tesla-style лаунчера из TBox Monitor.

| | TBox Monitor (`:app`) | Launcher (`:launcher`) |
|--|--|--|
| `applicationId` | `vad.dashing.tbox` | `ras.dashing.tbox.launcher` |
| Назначение | Monitor + trips + fuel + HOME | HOME / 3D / climate / apps + TBox статус |
| tbox-proxy UDP | да | да (лёгкий клиент) |
| Trips / fuel / themes | да | нет |

## Сборка

```
./gradlew :launcher:assembleRuDebug
./gradlew :launcher:assembleEnDebug
```

APK: `launcher/build/outputs/apk/ru/debug/`.

## Установка рядом с Monitor

Оба APK могут стоять одновременно (разные `applicationId`). После установки выберите **TBox Launcher** как HOME на ГУ.

`tbox-proxy` владеет UDP **50047** через `TBoxBridgeService`. Если оба приложения установлены, оба подключаются к одному мосту по IPC (тот, кто поднял сервис первым, держит сокет). Monitor уже умеет работать с этим прокси.

```
adb install -r launcher/build/outputs/apk/ru/debug/launcher-ru-debug.apk
```

## OTA

Кнопка **«Настроить»** открывает экран about + обновлений.

После замены APK launcher автоматически открывается заново по системному
`MY_PACKAGE_REPLACED`. При первом запуске новой версии может появиться
предложение перезагрузить ГУ.

### Публичные папки (чтение с ГУ)

В `local.properties`:

```
launcher.update.devPublicKey=https://cloud.mail.ru/public/yT4V/JC5C1FwA9
launcher.update.releasePublicKey=https://cloud.mail.ru/public/yT4V/JC5C1FwA9
```

Публичные ссылки — **только чтение**.
### Токен (один раз)

1. Создать приложение на https://oauth.yandex.ru/ (доступ к Диску: write + read).
2. Открыть в браузере: `https://oauth.yandex.ru/authorize?response_type=token&client_id=<CLIENT_ID>`
3. Скопировать `access_token` в `yandex.disk.oauth=...`

### Сборка + автозагрузка

```
python tools/build_ota_launcher.py --channel dev --upload
python tools/build_ota_launcher.py --channel release --changelog "…" --upload
```

Скрипт соберёт APK, положит локально `tbox_launcher-v.…-{ru,en}.apk` + `version.json` и зальёт их в `/launcher-dev` или `/launcher-release` на Диске.
## Что уже работает

- HOME-активность, 3D-модель, ADAS/body/tire overlays
- Bottom bar (климат / сиденья через mbCAN)
- Freeform / embedded launch приложений
- Виртуальные экраны «одно приложение — один экран»: 6 экранов разбиты на 2 группы: 1–2 для навигаторов и 3–6 для остальных программ без разбивки по категориям; новые приложения группы открываются по очереди без закрытия предыдущего на экране, а при сплите двух приложений с одного экрана второе переезжает на другой экран своей группы; DPI приложения можно переопределить в настройках его ярлыка, иначе используется общий DPI
- VD: шевроны на левом и правом краях открывают picker с соответствующей стороны; показываются только приложения с рабочего стола, отсортированные по частоте и недавности запусков, с учётом per-app DPI; при бездействии пользователя шевроны автоматически скрываются через 5 секунд (тач-зона остаётся активной) и плавно появляются при любом тапе по интерфейсу; при перетаскивании шеврона или границы готового сплита масштабируется только текущий кадр, а новый размер VD применяется после отпускания; выход за минимальную долю 20% скрывает меньший дисплей и оставляет один VD
- VD (экспериментально): переключатель снятия фокуса с лаунчера в режиме виртуальных дисплеев (`exp_virtual_display_unfocus_ime`) выставляет `FLAG_NOT_FOCUSABLE` окну HOME, временно возвращая фокус при появлении системной клавиатуры (отслеживание `TYPE_INPUT_METHOD` через `LauncherNavAccessibilityService`) или оверлеев лаунчера; диагностика фокусировки дисплеев и причин ошибок пишется с тегом `VD_FOCUS` в `DclLogRecorder` и `VdAgent`
- VD fallback: если root-служба `dclwm` недоступна или не отрабатывает запуск/подключение виртуального дисплея, лаунчер автоматически переключается на классический freeform-запуск (single и split) и показывает предупреждение «Root служба не доступна. Лаунчер работает в ограниченном режиме» без сброса пользовательской настройки режима VD (при последующем запуске `dclwm` или переключении тумблера режим VD восстанавливается)
- Парящие карточки (экспериментально, `exp_floating_ui`): опциональный режим для панели ADAS и окон виртуальных дисплеев — фон автоматически разворачивается на весь экран без растяжения (`ContentScale.Crop` / `FILL_CROP`) с возвратом прежнего режима обоев при выключении; статус-бар, панель ADAS и нижний док становятся полупрозрачными на 20% (`alpha = 0.80f`) с матирующим размытием подложки; карточки приподнимаются над рабочим столом без скругления углов с отступами `10.dp` от статус-бара, дока, краёв экрана и `10.dp` зазором между карточками, с тенью только у верхней и правой грани карточек (и верхней грани дока), тонкой внешней рамкой `1.dp` (с сохранением `SurfaceView.setZOrderOnTop(true)` без чёрной подложки) и поручнями между карточками вместо шевронов для управления сплитом
- Настройки авто + скрытая симуляция
- Media mini-player (через NotificationListener)
- Статус-бар: выбор показателей и кнопок; переключатель «Средняя загрузка по ядрам» делит отображаемую загрузку CPU на 8 (по умолчанию выключен)
- TBox UDP через `TboxLinkManager` (MDC сеть + CRT CAN → скорость/руль/давление для 3D)
- OTA: проверка / скачивание / установка из экрана «Настроить»

## Что урезано / stub

- Нет trips / fuel / theme packs / floating dashboards Monitor
- `BackgroundService` — launch + mbCAN + тонкий TBox-линк
- `SettingsManager` — nav-hints, CAN mode, custom app icons, OTA channel

## Дальше

1. Убрать дубли кода (`ui/launcher`, `mbcan`) → shared library module
2. Вычистить неиспользуемые ресурсы, скопированные из `:app`
