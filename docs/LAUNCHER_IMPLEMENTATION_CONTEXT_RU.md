# Контекст реализации TBox Home

Этот файл хранит проверенные детали лаунчера, чтобы следующие доработки не
повторяли разведку OEM API.

## Кузов и двери (Android 9 / mbCAN)

- Основной источник: `MBCanEngine`,
  `eMBCAN_VEHICLE_BCM_STATUS` (21).
- Push API: `registCarDorListener(IMbCanVehicleDoorCallback)`.
- Callback и fallback polling читают BCM status (21). Тип 5 не использовать:
  на этой прошивке его снимок менее надёжен.
- Проверено на ГУ `10.218.232.115` 26.07.2026:
  - `1` = закрыто;
  - `2` = открыто;
  - в момент проверки была открыта передняя пассажирская дверь:
    `driver=1, passenger=2, rearLeft=1, rearRight=1, trunk=1, hood=1`.
- Не использовать проверку `raw != 0`: она помечает все закрытые двери как
  открытые.
- Значки кузова показываются только около 3D-модели и только при `raw == 2`.
  В обычном состоянии значков быть не должно.

## Автоматический Camd DVR и штатный AVM

- Порог автоматического выключения регистратора берётся из нижнего значения
  (`onSpeed` / режим `R`) ползунка скорости автовыключения штатной AVM.
- При включённом автоматическом режиме регистратора переход ниже `onSpeed` (или
  включение `R` при `onSpeed = 0`) сначала отправляет `REC OFF`. Немедленный
  `STATUS` после этой автоматической команды не отправляется.
- Через 1 секунду после успешного `REC OFF` отправляется `AVM OFF`, ещё через
  1,5 секунды — `STATUS`. Если штатный AVM не активен или `keep_avm` не снят,
  `AVM OFF` повторяется один раз.
- Пока выполняется эта последовательность, монитор скорости не отправляет
  дублирующий `AVM OFF`. Если условие низкой скорости исчезает до отправки
  AVM-команды, восстановление отменяется.
- В ручном режиме регистратора (когда автовыключение штатной AVM и
  автовыключение регистратора выключены) при включении записи сначала
  выключается штатная AVM (`AVM ON`), затем отправляется `REC ON`.
- В настройках пункт видеорегистратора недоступен при включённой штатной
  системе 360 и выключенном автовыключении AVM; при включённом автовыключении
  AVM запись автоматически следует порогам скорости AVM.
- Когда штатная AVM при парковке выключена (`camdDisableStockAvm = true`),
  доступны взаимоисключающие опции для передачи `R`: 4 камеры 360
  (`camdReverseCameras`) либо только задняя камера (`camdReverseRearOnlyCamera`).
  Режим «только задняя камера» открывает камеру из пресета виджета задней
  камеры (`camdWidgetUdBottomPreset`, fallback `CAMERA_ID_REAR`) на всю ширину
  экрана между верхней и нижней панелями (`fullWidthBounds`).

## Нижняя панель

- Центральная группа климата должна быть привязана к геометрическому центру
  экрана через `Box` + `Modifier.align(Alignment.Center)`, а не `Row.weight`.
- Боковые группы выравниваются `CenterStart` / `CenterEnd` и не должны сдвигать
  климат.
- Сиденье: raw `1=off`, `2..4=heat 1..3`, `5..7=vent 1..3`.
  UI использует optimistic raw state, чтобы быстрые повторные нажатия не
  отправляли одно и то же значение до следующего CAN polling.
- `LauncherBottomBar` обязан держать source-interest для AC, AUTO,
  рециркуляции, режима `HVAC_CUSTOM`, обоих defrost, обогрева руля и property
  138/139. Иначе mbCAN/VHAL push и fallback poll не активируются, а внешние
  OEM/voice изменения не доходят до UI.
- Опциональная кнопка `hvac_custom_mode` переключает `Эко → Средний → Сильный`;
  цвета значка: зелёный, синий и оранжевый соответственно. В стандартные слоты
  и пресеты нижней панели кнопка не входит.
- Вентиляция рисуется слоями `ic_widget_seat_vent_0..3`: уровень 1 включает
  первую лопасть, уровень 2 — две, уровень 3 — три.
- Задний ПТФ: raw `1=off`, `2=on`; отправлять явное значение, а не повторно
  читать устаревшее состояние перед каждым быстрым нажатием.
- Панель регулировки сидений в зоне ADAS (`LauncherVehicleBodyControlsBar` /
  `body_controls_seats` и `LauncherAdasQuickSettingsWindow`): 3 равные кнопки —
  регулировка водительского сиденья (`DriverSeatOverlayWindow`, properties `173`
  `DRIVER_SEAT_BACK_FR`, `174` `DRIVER_SEAT_FR` и вертикальный ползунок высоты
  через `176` `DRIVER_SEAT_REAR_END_UD`; команды `1=up`, `2=down`, `0=stop`),
  штатные настройки сидений и
  зеркал (`launchMirrorAdjustSettingsEmbedded`), регулировка пассажирского
  сиденья (`PassengerSeatOverlayWindow`, properties `179` `PASSENGER_SEAT_BACK_FR`
  и `180` `PASSENGER_SEAT_FR`).
- Физический цикл света — property `135` (`eVEHICLE_LIGHTCONTROL`):
  `4=Off → 2=Габариты → 3=Ближний → 1=Auto → 4`.
- Property `19` — бинарный HMA/IHBC OEM-настройки, это не цикл фар.

## Настройки авто

- Реализация: Compose overlay внутри `TeslaLauncherScreen`, без WindowManager
  reveal-анимации.
- Настройки занимают 55% ширины, модель — 45%. Compose-scale всего SceneView
  запрещён; размер задаётся камерой и `SETTINGS_MODEL_SCALE=0.40`.
- Home-модель использует `HOME_MODEL_SCALE=0.52`, yaw `0°`; settings-модель
  центрируется без искусственного X/Z offset.
- Родитель карточки секции не должен перехватывать клики дочерних переключателей:
  кликабелен только заголовок.
- Минимальная активная область строки управления: 52–68 dp.
- Режим фар выбирается напрямую одной из четырёх крупных кнопок через property
  `135`: `4=Off`, `2=Position`, `3=Low`, `1=Auto`.
- Пункт «Связь с режимом вождения» в настройках атмосферной подсветки
  реализован силами лаунчера (`LauncherAppConfigStore.ambientDriveModeLinkEnabled` +
  `LauncherAmbientDriveModeController`): он активен только в принудительном
  режиме подсветки (`ATMO_LIGHT_BRIGHT = 2`), отслеживает как ручные переключения
  (`VEHICLE_DRIVEMODE` / `VEHICLE_DRIVEMODE_6DCT_WET`), так и автоматические
  переходы из CAN-шины (`0x300` `CanDataRepository.gearBoxDriveMode`, включая
  режим `SMART` и автосмену на 6DCT/7DCT), и при смене активного режима
  отправляет `ATMO_LIGHT_COLOR` (`ECO` → 3/зелёный, `NOR` → 1/синий,
  `SPT` → 6/красный, `SNOW` → 2/голубой, `MUD` → 5/оранжевый, `SAND` → 4/жёлтый).
- Новое меню настроек (`LauncherNewSettingsScreen`) строится по единому
  дизайн-коду из [NEW_SETTINGS_DESIGN_SYSTEM_RU.md](NEW_SETTINGS_DESIGN_SYSTEM_RU.md)
  (`LauncherNewSettingsDesign.kt`), а в режиме виртуальных экранов открывается
  в оверлее `LauncherNewSettingsOverlayWindow`, оформленном как виртуальный экран.

## App drawer и медиаплеер

- App drawer живёт в focusable `TYPE_APPLICATION_OVERLAY`, поэтому остаётся
  выше freeform-приложений. Перед запуском приложения окно обязательно
  удаляется через `removeViewImmediate`.
- Root `ComposeView` перехватывает `KEYCODE_BACK` на down/up, иначе после
  удаления overlay тот же Back может попасть в HOME и поднять чужую задачу.
- Drag-to-grid в system overlay отключён: координаты overlay и HOME относятся
  к разным окнам. Скрытие, сортировка, edit mode и pin-to-first-slot сохранены.
- Play мини-плеера использует `launchAppIfNeeded=true` и
  `keepPlayerForeground=true`; обложка и название открывают привязанный пакет.

## Runtime rig и TPMS

- Обязательные pivots:
  `p_door01..04`, `houbeimen_copy`,
  `wheel_lungu01/02_L/R`. Gradle task `validateLauncherCarRigAssets`
  проверяет GLB и pivot JSON перед любой сборкой.
- Двери вращаются на ±65°, багажник на 60° по Z. Первый frame после recreation
  сразу принимает фактическое состояние, последующие изменения сглаживаются
  примерно за 250–400 мс.
- Скорость вне `0..300 км/ч`, steering вне `-1080..1080°`, NaN/Infinity
  отбрасываются до rig. Поворот front wheel pivot временно отключён: экспорт
  узла захватывает соседнюю геометрию подкрылка; wheel spin и TPMS anchors
  сохранены.
- Wheel anchors публикуются не чаще 10 Гц из world transforms Filament.
  TPMS-сноски ограничиваются панелью, разводятся при коллизии и рисуют линию к
  pivot; invalid/calibrating значения не выводятся.
- Люк статичен: подтверждённого production CAN/VHAL сигнала нет.

## Тема по GPS и запуск ГУ

- На Android 9 режим читается из `Settings.Global`
  `com.mb.provider.night_mode_auto` (`0=день`, `1=авто`, `2=ночь`), фактическая
  тема — из `Settings.System.DAY_NIGHT_STATUS` (`1=день`, `2=ночь`). Ручной и
  автоматический режимы записываются в `night_mode_auto`; для фактической темы
  нужен `WRITE_SETTINGS`, для режима — `WRITE_SECURE_SETTINGS`.
- На Android 10 режим и фактическая тема читаются из `Settings.Global.auto_skin`
  и `adayo_skin`. Ручная смена выключает `auto_skin` и запускает service action
  `com.adayo.launcher.SET_THEME` с extra `skin`; автоматический режим включает
  `auto_skin` и отправляет broadcast `com.adayo.auto.theme`. Пока принят маппинг
  `skin: 0=день, 1=ночь`, `auto_skin: 0=выкл, 1=вкл`: он вынесен в
  `HeadUnitDayNightMapping` и требует проверки на A10 ГУ вместе с OEM-командами.
- `ThemeObserver` и `HeadUnitDayNightRepository` наблюдают оба набора ключей, но
  читают только контракт активной версии ГУ. `LauncherThemeState` публикует
  фактическую тему в `TboxRepository.currentTheme` (`1=день`, `2=ночь`), сохраняет
  её в DataStore и восстанавливает в ручном режиме. При включённом следовании за
  системой источником остаются настройки ГУ, а не сохранённое ручное значение.
- `LauncherThemeState.init` может обновить локальную тему до первой записи в
  системные настройки, поэтому совпадение `darkTheme` с GPS-целью не подтверждает
  синхронизацию CAN-темы.
- `LauncherSolarThemeManager` отслеживает `UniversalCanRepository.availability`:
  после `MbCanAvailability.Available` с паузой 500 мс вызывается
  `syncThemeToSystem(forceSystemWrite = true)`. Принудительный вызов обновляет
  тему через контракт активной версии ГУ и Android `UiModeManager`, устраняя
  неудачную либо частичную запись ранней стадии запуска.
- Обычные периодические GPS-проверки не перезаписывают системные настройки, если
  прочитанная системная тема уже совпадает с рассчитанной.

## Проверка перед эксплуатацией

1. `compileRuDebugKotlin`.
2. Полный `testRuDebugUnitTest`; Theme-тесты используют
   `kotlin.io.path.createTempDirectory` и больше не блокируют Kotlin compiler.
3. `assembleRuDebug`.
4. Установка через ADB.
5. Скриншот 1920×1080: проверить геометрический центр климата и отсутствие
   значков закрытых дверей.
6. Сравнить открытые двери со штатным `com.wt.launcher3`.

### Hardware QA 26.07.2026 (`10.218.232.115:5555`)

- `testRuDebugUnitTest` и `assembleRuDebug` успешны; APK установлена.
- Drawer визуально подтверждён выше запущенной Я.Музыки; физический Back
  закрывает только overlay после отдельного root key interceptor.
- Cold-start Я.Музыки кнопкой Play подтверждён через resumed Activity.
- Настройки закрываются физическим Back, модель и открытые части кузова
  рендерятся; missing-pivot и TBox crash/ANR в logcat отсутствуют.
- На момент проверки TPMS не отдавал валидные pressure/temperature, поэтому
  сноски корректно скрыты. Проверка wheel spin на движущемся автомобиле и
  внешних voice-toggle климата требует физического заезда/голосовой команды.
