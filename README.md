# TBox Launcher MOD

Форк оригинального лаунчера для ГУ Jetour Dashing

Отдельный HOME-лаунчер для головного устройства Jetour Dashing (Android 9, API 28+),
выделенный из монорепозитория TBox Monitor. Устанавливается рядом с Monitor
(`applicationId=ras.dashing.tbox.launcher`) и общается с TBox через `tbox-proxy`.

## Сборка

```bash
./gradlew assembleRuDebug      # русская debug-сборка
./gradlew assembleEnDebug      # английская debug-сборка
./gradlew assembleRuRelease    # русская release-сборка
./gradlew assembleEnRelease    # английская release-сборка
```

Нужен `local.properties` в корне (не коммитится):

```properties
sdk.dir=C:\\path\\to\\android-sdk
# Публичные ссылки Облака Mail.ru для OTA-каналов:
launcher.update.devPublicKey=https://cloud.mail.ru/public/yT4V/JC5C1FwA9
launcher.update.releasePublicKey=https://cloud.mail.ru/public/yT4V/JC5C1FwA9
# OAuth-токен для автозаливки OTA (только на машине сборки):
yandex.disk.oauth=...
yandex.disk.launcher.devPath=/dashing/launcher-dev
yandex.disk.launcher.releasePath=/dashing/launcher-release
```

## OTA

`python tools/build_ota_launcher.py --channel dev --upload` — собирает APK,
формирует `version.json` и заливает в папку Яндекс.Диска. Приложение проверяет
обновления в окне «О лаунчере».

## Разрешения на ГУ (выдаются один раз через adb)

```bash
adb shell pm grant ras.dashing.tbox.launcher android.permission.WRITE_SECURE_SETTINGS
adb shell appops set ras.dashing.tbox.launcher WRITE_SETTINGS allow
adb shell pm grant ras.dashing.tbox.launcher android.permission.MANAGE_ACTIVITY_STACKS
adb shell pm grant ras.dashing.tbox.launcher android.permission.ACTIVITY_EMBEDDING
adb shell appops set ras.dashing.tbox.launcher SYSTEM_ALERT_WINDOW allow
# Для локального голосового ассистента (также можно выдать в Настройки -> Ассистент):
adb shell pm grant ras.dashing.tbox.launcher android.permission.RECORD_AUDIO
# Кнопка «Назад» в доке работает через accessibility-сервис:
adb shell settings put secure enabled_accessibility_services ras.dashing.tbox.launcher/vad.dashing.tbox.ui.launcher.LauncherNavAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

При запуске лаунчер проверяет основные и дополнительные доступы, включая
геолокацию, уведомления и хранилище. Если чего-то не хватает, после окна
первоначальной настройки появляется список недостающих прав и кнопка для
скачивания/открытия **DCLinstall**, через который их можно выдать.
Подробности: [docs/ADB_PERMISSIONS_RU.md](docs/ADB_PERMISSIONS_RU.md).

Контекст по реализации: [docs/LAUNCHER_IMPLEMENTATION_CONTEXT_RU.md](docs/LAUNCHER_IMPLEMENTATION_CONTEXT_RU.md).
API для внешних приложений:
- TBox Monitor (`vad.dashing.tbox`): [docs/DCL_LAUNCHER_API_INTEGRATION_FOR_TBM.md](docs/DCL_LAUNCHER_API_INTEGRATION_FOR_TBM.md).
- Голосовой ассистент (`com.jitur.dashingvoice`): [docs/DCL_LAUNCHER_API_INTEGRATION_FOR_DASHINGVOICE.md](docs/DCL_LAUNCHER_API_INTEGRATION_FOR_DASHINGVOICE.md).
