# TBox Launcher — права через ADB AppControl / Bugjaeger

Пакет: **`ras.dashing.tbox.launcher`**

Подходит для приложений на телефоне/планшете:
- **ADB AppControl**
- **Bugjaeger**

Подключитесь к ГУ (USB или Wi‑Fi), откройте **Shell / Console** и вставьте блок целиком.

> Если команды выполняете с ПК через `adb`, перед каждой строкой добавьте `adb shell `, либо так:  
> `adb shell "команда1; команда2; …"`.

---

## Проверка при запуске и DCLinstall

При каждом запуске лаунчер проверяет права из таблицы ниже, а также геолокацию,
доступ к уведомлениям, хранилище и разрешение на звонки (`CALL_PHONE`, которое
можно выдать прямо кнопкой «Запросить» в стартовом окне или через ADB). Если выданы
не все, отображаются только
недостающие пункты с описанием затронутых функций. При первом запуске это
предупреждение появляется после завершения окна настройки автомобиля.

Кнопка **«Скачать и установить DCLinstall»** загружает APK из репозитория
`volgunov-ad/TBox` (`preRelease/tools/dcl_install/DclInstall.apk`) и открывает
системный установщик. Если пакет `vad.dashing.dclinstall` уже установлен, кнопка
меняется на **«Открыть DCLinstall»**. После возврата из DCLinstall список прав
обновляется автоматически. Кнопка **«Позже»** скрывает предупреждение до
следующего запуска лаунчера.

## Одна команда (все нужные права)

Скопируйте и выполните в Shell:

```
pm grant ras.dashing.tbox.launcher android.permission.WRITE_SECURE_SETTINGS; appops set ras.dashing.tbox.launcher WRITE_SETTINGS allow; pm grant ras.dashing.tbox.launcher android.permission.MANAGE_ACTIVITY_STACKS; pm grant ras.dashing.tbox.launcher android.permission.ACTIVITY_EMBEDDING; pm grant ras.dashing.tbox.launcher android.permission.READ_LOGS; pm grant ras.dashing.tbox.launcher android.permission.CALL_PHONE; appops set ras.dashing.tbox.launcher SYSTEM_ALERT_WINDOW allow; appops set ras.dashing.tbox.launcher REQUEST_INSTALL_PACKAGES allow; settings put global enable_freeform_support 1; settings put global policy_control immersive.full=*; settings put secure enabled_accessibility_services ras.dashing.tbox.launcher/vad.dashing.tbox.ui.launcher.LauncherNavAccessibilityService; settings put secure accessibility_enabled 1
```

### Что это даёт

| Часть команды | Зачем |
|---------------|--------|
| `WRITE_SECURE_SETTINGS` | Freeform, immersive, режим темы ГУ, авто-включение сервиса «Назад» |
| `WRITE_SETTINGS allow` | `DAY_NIGHT_STATUS`, яркость и автояркость ГУ на Android 9 |
| `MANAGE_ACTIVITY_STACKS` | Home закрывает freeform, управление стеком задач |
| `ACTIVITY_EMBEDDING` | Запуск приложений в freeform-окнах |
| `READ_LOGS` | QR Wi‑Fi SoftAP в настройках авто |
| `CALL_PHONE` | Быстрый набор номера по Bluetooth (HFP) из контактов, виджетов, шторки и рабочего стола |
| `SYSTEM_ALERT_WINDOW allow` | Drawer / настройки / about поверх freeform |
| `REQUEST_INSTALL_PACKAGES allow` | OTA-обновления из лаунчера |
| `enable_freeform_support 1` | Включить поддержку freeform на ГУ |
| `policy_control immersive.full=*` | Полноэкранный immersive (без лишних системных панелей) |
| `enabled_accessibility_services` + `accessibility_enabled 1` | Кнопка «Назад» в доке (сервис спец. возможностей) |

`INJECT_EVENTS` через эти приложения **не выдаётся** (только системная подпись) — для лаунчера это нормально.

---

## Опционально: разрешить привязку Android-виджетов без системного диалога

Чтобы при добавлении сторонних `AppWidget` на рабочий стол Android не запрашивал подтверждение на каждый виджет через системный диалог `ACTION_APPWIDGET_BIND`:

```
appwidget grantbind --package ras.dashing.tbox.launcher --user 0
```

> В лаунчере при отсутствии этого разрешения автоматически запускается стандартный системный запрос `ACTION_APPWIDGET_BIND`, поэтому команда необязательна.

---

## Опционально: отключить родной лаунчер

Чтобы не было диалога выбора HOME и сразу грузился TBox Launcher:

```
pm disable-user --user 0 com.wt.launcher3
```

Проверка:

```
cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Ожидаемо: `ras.dashing.tbox.launcher/vad.dashing.tbox.LauncherHomeActivity`

При желании перезагрузите ГУ: `reboot`

### Вернуть родной лаунчер

```
pm enable com.wt.launcher3
```

Данные штатного лаунчера не удаляются. После включения снова может появиться выбор HOME.

**Важно:** не удаляйте TBox Launcher, пока `com.wt.launcher3` отключён. Если остались без лаунчера — выполните `pm enable com.wt.launcher3`.

---

## Проверка прав

```
dumpsys package ras.dashing.tbox.launcher | grep granted=true; appops get ras.dashing.tbox.launcher SYSTEM_ALERT_WINDOW; settings get secure enabled_accessibility_services
```

---

## Откат прав (по желанию)

```
pm revoke ras.dashing.tbox.launcher android.permission.WRITE_SECURE_SETTINGS; pm revoke ras.dashing.tbox.launcher android.permission.MANAGE_ACTIVITY_STACKS; pm revoke ras.dashing.tbox.launcher android.permission.ACTIVITY_EMBEDDING; pm revoke ras.dashing.tbox.launcher android.permission.READ_LOGS; pm revoke ras.dashing.tbox.launcher android.permission.CALL_PHONE; appops set ras.dashing.tbox.launcher SYSTEM_ALERT_WINDOW deny; appops set ras.dashing.tbox.launcher REQUEST_INSTALL_PACKAGES deny; settings put secure accessibility_enabled 0
```
