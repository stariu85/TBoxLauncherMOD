# Дизайн-код нового меню настроек TBoxLauncher

Единое руководство по стилю, размерам, типографике, компонентам и режиму отображения нового интерфейса настроек (`LauncherNewSettingsScreen`, `LauncherNewSettingsDesign`, `LauncherNewSettingsOverlayWindow`).

Все размеры зафиксированы с уменьшением масштаба на **10%** относительно исходного прототипа и адаптированы под экран головного устройства Jetour Dashing (`1920×1080`, `minSdk = 28`) с учётом `LauncherDevScaleProvider`.

---

## 1. Архитектура экрана и режимы отображения

### 1.1 Структура рабочего пространства
Настройки размещаются в правой рабочей зоне (между верхним статус-баром и нижним док-баром, справа от левой ADAS-панели, либо на всю ширину при скрытой ADAS-панели):

1. **Верхняя панель (шапка + вкладки подразделов)**:
   - Слева (`widthIn(min = 252.dp)`): круглая кнопка закрытия `×` (`40.dp`, `CircleShape`, подложка `SurfaceColor`), заголовок «Настройки» и версия сборки `vX.Y.Z` (5 тапов по версии разблокируют скрытый раздел `Служебное`).
   - Справа (в том же ряду, через зазор `11.dp`): горизонтально прокручиваемые вкладки-пилюли подразделов активной категории.
2. **Левая колонка категорий** (`SidebarWidth = 252.dp`): вертикальный список разделов (по умолчанию первым идёт `Избранное`, далее `Лаунчер`, `Автомобиль`, `Модель авто`, `Зона ADAS`, `Медиа и звук`, `Интерфейс`, `Система`, а после 5 тапов по версии — `Служебное` с вкладками `Экспериментальное` и `Симуляция`) с полоской-индикатором («поручнем») активного раздела и иконкой. Разделы **`Избранное`**, **`Модель авто`** и **`Система`** отображаются **без вкладок** (`subcategories = emptyList()`). У выбранного раздела его левый поручень можно удержать 1 с и потянуть вверх или вниз для пересортировки разделов; порядок сохраняется в `LauncherAppConfigStore` (`newSettingsCategoryOrder`).
3. **Правая область контента**: `AnimatedContent` на всю высоту под верхней панелью. Для обычных разделов, `Избранного`, `Автомобиля` (вкладка `Основные` — `NewSettingsVehicleGeneralSection` с выбором типа коробки передач, круиз-контроля, таймингами импульсов обычного круиза при выборе обычного круиза и параметрами топлива), `Зоны ADAS` (вкладка `Основное` — `NewSettingsAdasZoneGeneralSection` с настройками ширины зоны ADAS, отображения модели авто, анимации переворота, двойного тапа, подсветки режима, фар и погодных эффектов; вкладка `Панели` — `NewSettingsAdasZonePanelsSection` с разворачиваемым выбором панелей быстрого меню ADAS, разворачиваемыми пресетами круиза 1..4, умной панелью, пресетами ACC в быстром меню, привязкой скорости ACC к знакам, действием при активации круиз-контроля и сбросом расположения панелей; вкладка `Виджеты` — `NewSettingsAdasZoneWidgetsSection` с виджетом компаса, классическим виджетом распознавания знаков, звуком при превышении скорости и подразделом «Виджеты Яндекс Навигатора (требуется МОД)», включая установку демона, виджеты навигатора и разворачиваемый блок настроек миникарты), `Системы` (`NewSettingsSystemSection` — информация о приложении и перезагрузка ГУ, бэкап и восстановление, автомонтирование USB, системные обои, OTA-обновления и QR Telegram-группы) и `Служебного` (`NewSettingsExperimentalSection` — экспериментальные функции; `NewSettingsSimulationSection` — симуляция телеметрии, дверей, ремней, батареи ключа, давления в шинах и каналов PDC) — вертикально прокручиваемая область с хлебными крошками (`Категория • Подраздел`, либо прямой заголовок для разделов без вкладок), заголовком, описанием и вертикальным стеком карточек параметров. Для раздела **`Модель авто`** (`NewSettingsCarModelSection`) — интерактивная 3D-модель автомобиля (поворот, масштаб, плашки давления в шинах, резервные бейджи дверей, управление стёклами вертикальными свайпами) с прозрачным фоном `LauncherCar3DModel` прямо поверх полупрозрачной подложки новых настроек (без отдельного фона/рамки); 3D-модель на левой панели при этом продолжает работать.

### 1.2 Режим виртуальных экранов (`LauncherNewSettingsOverlayWindow`) и прозрачность панелей
Когда активен режим виртуальных экранов (`LauncherVirtualDisplayManager.isVirtualDisplayModeEffective(context)` или `LauncherVirtualDisplayManager.hasVisibleDisplays()`):

- Настройки открываются в отдельном системном окне **`TYPE_APPLICATION_OVERLAY`** (`LauncherNewSettingsOverlayWindow`), чтобы гарантированно перекрывать `VirtualDisplaySurfaceView` (`setZOrderOnTop(true)`), но не перекрывать верхний бар, док-бар и левую панель ADAS.
- **Оформление и прозрачность подложки (`LauncherNewSettingsCardContainer`)** едины для оверлея и встроенного режима в `TeslaLauncherScreen`:
  - **Современный стиль (`experimentalFloatingUi = true`)**: внешние отступы `resolveFloatingVdPadding(..., VirtualDisplayLayoutMode.EMBEDDED, adasPanelVisible)` (`start = 6.dp` при видимой ADAS-панели или `12.dp` без неё, `top = 12.dp`, `end = 12.dp`, `bottom = 12.dp`), тень и опциональная 1dp-рамка через `Modifier.floatingCardDecoration(...)`, скругление углов `FLOATING_CARD_CORNER_RADIUS` (`16.dp`). На основной фон настроек применяется размытый фон с эффектом матового стекла (`drawFloatingFrostedGlassBackground`) с той же прозрачностью (`panelSurfaceAlpha`), что и у левой/верхней/нижней панелей (`floatingUiPanelTransparency`, от 10% до 90% для текущей темы), а внутренние подложки и фон карточек пунктов (`resolvedSurfaceColor()`, `resolvedCardColor()`, `resolvedCardElevatedColor()`) сохраняют уменьшенную на **40%** прозрачность через `resolveNewSettingsBackdropTokens` для сохранения читаемости текста.
  - **Классический стиль (`experimentalFloatingUi = false`)**: без отступов (`0.dp`), без тени и рамки, скругление `0.dp`, непрозрачный фон `NewSettingsDesign.BackgroundColor`.
- Если разрешение `SYSTEM_ALERT_WINDOW` отсутствует, выполняется автоматический откат на встроенный `LauncherNewSettingsScreen` внутри `TeslaLauncherScreen`.

---

## 2. Цветовые токены (тёмная и светлая тема)

Все цвета берутся **строго через `NewSettingsDesign`** (делегирует в `LauncherColors`), без хардкода `Color(0x...)` или `Color.Black`/`Color.White` в прикладных экранах.

| Токен | Назначение | Тёмная тема | Светлая тема |
|---|---|---|---|
| `BackgroundColor` | Общий фон окна настроек | `#11151C` (`SettingsBackground`) | `#F4F5F7` (`SettingsBackground`) |
| `SurfaceColor` | Подложка левого меню, области контента, неактивных табов/чипов | `#1A1D24` (`SurfaceDark`) | `#FFFFFF` (`SurfaceDark`) |
| `CardColor` | Карточка-секция (`NewSettingsSectionCard`, `NewSettingsInfoBanner`) | `#232733` (`CardDark`) | `#F4F5F7` (`CardDark`) |
| `CardElevatedColor` | Вторичная кнопка, выделенные элементы внутри карточки, перетаскиваемый пункт | `#2A2F3D` (`CardDarkElevated`) | `#E5E7EB` (`CardDarkElevated`) |
| `AccentColor` | Индикаторы, активные тумблеры, слайдер, иконка активной категории | `#0BE4FF` (`AccentCyan`) | `#2563EB` (`AccentCyan`) |
| `SelectedTintColor` | Фон выделенного раздела в меню и активной вкладки (`AccentColor` 15%) | `AccentCyan @ 15%` | `AccentCyan @ 15%` |
| `OnAccentColor` | Текст/иконки поверх сплошного `AccentColor` (кнопки, чипы) | `#0F1115` (`CanvasDark`) | `#FFFFFF` (`White`) |
| `TextPrimaryColor` | Заголовки и основные подписи параметров | `#F3F4F6` | `#1F2937` |
| `TextSecondaryColor` | Описания разделов, неактивные табы, значения строк | `#9CA3AF` | `#4B5563` |
| `TextMutedColor` | Пояснения под параметрами, хлебные крошки, отключённые пункты | `#6B7280` | `#4B5563` |
| `FavoriteStarActiveColor` | Активная звёздочка избранного | `#FACC15` | `#EAB308` |
| `FavoriteStarInactiveColor` | Еле заметный контур звёздочки | `TextMutedColor @ 36%` | `TextMutedColor @ 36%` |
| `DragHandleInactiveColor` | Еле заметная ручка перетаскивания (3 полоски) | `TextMutedColor @ 35%` | `TextMutedColor @ 35%` |
| `BorderColor` | Границы при необходимости | `#3A4352` | `#CBD5E1` |
| `DangerColor` / `WarningColor` | Опасные действия и предупреждения | `#DC2626` / `#D97706` | `#DC2626` / `#D97706` |

---

## 3. Типографика (масштаб −10%)

| Токен | Размер | Начертание | Применение |
|---|---|---|---|
| `ScreenTitleSize` | `28.sp` | `Bold` | Заголовок окна настроек |
| `SubcategoryTitleSize` | `25.sp` | `Bold` | Заголовок открытого подраздела |
| `SubsectionTitleSize` | `22.sp` | `Bold` | Заголовок тематической подсекции вне карточки (`NewSettingsSubsectionHeader`) |
| `CategoryTitleSize` | `20.sp` | `SemiBold` / `Normal` | Пункт левого меню категорий |
| `ControlLabelSize` | `20.sp` | `Medium` | Основная подпись строки параметра / кнопки действия |
| `ControlValueSize` | `20.sp` | `SemiBold` | Значение справа в строке / слайдере |
| `BannerTitleSize` | `19.sp` | `SemiBold` | Заголовок информационного баннера |
| `GroupTitleSize` | `19.sp` | `SemiBold` | Заголовок группы внутри `NewSettingsSectionCard` |
| `TabTitleSize` | `18.sp` | `SemiBold` / `Medium` | Текст таба подраздела |
| `OptionChipTextSize` | `17.sp` | `Bold` / `Medium` | Текст чипа выбора опции |
| `HeaderVersionSize` | `16.sp` | `Normal` | Версия лаунчера в шапке |
| `BreadcrumbSize` | `16.sp` | `Normal` / `Medium` | Хлебные крошки (`Категория • Подраздел`) |
| `SubcategoryDescriptionSize` | `16.sp` | `Normal` | Описание под заголовком подраздела |
| `HelperTextSize` | `15.sp` | `Normal` | Пояснение под параметром, текст баннера |

---

## 4. Геометрия, сетка и отступы (масштаб −10%)

- **Внешние поля экрана**: `11.dp` по горизонтали, `7.dp` по вертикали; шаг между левой колонкой и правой областью: `11.dp`, отступ от верхней панели до нижней области: `7.dp`.
- **Кнопка закрытия**: `40.dp` (`CircleShape`, фон `SurfaceColor`, иконка `22.dp`) в левом верхнем углу.
- **Левая панель категорий**: ширина `252.dp`, скругление `14.dp`, внутренний отступ `7.dp`, шаг между пунктами `5.dp`; пункт меню — `minHeight = 52.dp`, скругление `11.dp`, иконка `27.dp`, полоса индикатора `4.dp × 27.dp`.
- **Табы подразделов**: размещены в верхнем ряду справа от версии, зазор `7.dp`, скругление `11.dp`, отступы `14.dp × 9.dp`.
- **Область контента**: скругление `14.dp`, внутренний отступ `14.dp`, вертикальный зазор между карточками `13.dp`.
- **Карточка-секция (`NewSettingsSectionCard`)**: скругление `13.dp`, отступ `13.dp` (или `7.dp` для компактного списка строк `compact = true`), зазор внутри `5.dp` (`4.dp` в компактном режиме).
- **Интерактивные строки (`NewSettingsToggleRow`, `NewSettingsValueRow`)**: минимальная высота `54.dp` (безопасный тач-таргет для автомобиля), скругление `11.dp`, внутренние отступы `11.dp × 7.dp`.
- **Звёздочка избранного (`NewSettingsFavoriteStar`)**: ставится сразу после заголовка настройки с зазором `5.dp`, иконка `17.dp`, область нажатия `28.dp` (`CircleShape`). Неактивная — тонкий контур `FavoriteStarInactiveColor`; активная — сплошная жёлтая `FavoriteStarActiveColor`.
- **Ручка сортировки в «Избранном» (`NewSettingsDragHandle`)**: слева от каждого добавленного пункта, три горизонтальные полоски `14.dp × 2.dp` с шагом `3.dp`, область касания `30.dp × 44.dp`. При перетаскивании полоски подсвечиваются `AccentColor`, строка приподнимается (`CardElevatedColor`) и сортируется по вертикали.
- **Переключатель (Switch pill)**: `50.dp × 29.dp`, отступ бегунка `3.5.dp`, бегунок `22.dp`.
- **Чипы выбора и кнопки действий**: `OptionChipMinHeight = 44.dp`, `ActionButtonMinHeight = 46.dp`, скругление `11.dp`.

---

## 5. Библиотека компонентов (`LauncherNewSettingsDesign.kt`)

При переносе настроек из старых экранов (`LauncherHomeSettings.kt`, `LauncherVehicleSettingsOverlay.kt`, `LauncherCamerasSettingsContent.kt`, `LauncherTbmApiSettingsUi.kt`) новые параметры собираются **только из этих компонентов** и обязательно получают уникальный `settingId` для поддержки «Избранного»:

1. **`NewSettingsSectionCard(title, description, compact, content)`**
   Контейнер для одного логического блока или списка строк. Используйте `compact = true` для карточек, состоящих только из строк `ToggleRow` / `ValueRow`.
2. **`NewSettingsToggleRow(label, active, onClick, enabled, description, settingId)`**
   Булев переключатель. Всегда передавайте `description` прямо в компонент (а не отдельным `Text`), чтобы отступы и перенос строк были одинаковыми. При передаче `settingId` (внутри `LocalNewSettingsFavoriteController`) автоматически показывает звёздочку после заголовка.
3. **`NewSettingsValueRow(label, value, onClick, description, accentValue, settingId)`**
   Отображение или выбор значения (при клике открывается пикер/диалог). Для активных/важных статусов передавайте `accentValue = true`.
4. **`NewSettingsSliderRow(label, value, valueText, valueRange, onValueChange, onValueChangeFinished, steps, enabled, description, settingId)`**
   Ползунок с заголовком и форматированным значением справа.
5. **`NewSettingsOptionGroup(options, selectedValue, onSelect, title, description, singleRowSegmented, settingId)`**
   Выбор одного значения из набора `NewSettingsOption<T>`:
   - При `<= 4` коротких вариантах рисуется равноширокий сегментированный ряд (`Row`).
   - При `> 4` вариантах или `singleRowSegmented = false` — переносимая сетка чипов (`FlowRow`).
6. **`NewSettingsActionButton(label, onClick, style, enabled, settingId)`**
   Крупная кнопка действия (`Primary`, `Secondary`, `Danger`).
7. **`NewSettingsInfoBanner(title, message, icon, accentColor)`**
   Информационная/предупреждающая карточка со значком слева.
8. **`NewSettingsSubsectionHeader` / `NewSettingsGroupTitle` / `NewSettingsHelperText` / `NewSettingsFavoriteStar` / `NewSettingsDragHandle`**
   Вспомогательные элементы для подсекций вне карточек, составных блоков, избранного и ручной сортировки.

### Правила переноса
- **Сразу удалять перенесённое из старых настроек**: сразу после переноса раздела, элемента или функциональности в новое меню настроек (`LauncherNewSettingsScreen`) необходимо удалять перенесённое из старых настроек (`LauncherVehicleSettingsScreen`, `LauncherVehicleSettingsOverlay`, `LauncherVehicleSettingsSections`, `LauncherHomeSettings`, `LauncherSettingsScreen` и т. п.), включая неиспользуемые значения `VehicleSettingsSection`, вспомогательные UI-файлы и неиспользуемые строковые ресурсы, чтобы не поддерживать дублирующийся интерфейс.
- Все кликабельные элементы должны использовать `rememberWrappedOnClick` (встроено во все компоненты `NewSettingsDesign`).
- Каждой переносимой настройке назначается стабильный `settingId` и регистрация в общем рендерере `LauncherNewSettingsScreen`, чтобы отмеченный звёздочкой пункт одинаково работал и в своём разделе, и в «Избранном».
- Длинные подписи слева обязаны иметь `Modifier.weight(1f, fill = false)` (внутри `NewSettingsControlTitle`), чтобы звёздочка шла сразу за названием и не сдвигала правый контрол за границу карточки.
- Диалоги подтверждения и выбора внутри настроек должны использовать `LauncherDarkAlertDialog` — он автоматически работает в in-tree режиме внутри системного оверлея `LauncherNewSettingsOverlayWindow`.
- Не смешивать размеры из старого меню (`14.sp`/`16.sp`/`68.dp` из `LauncherVehicleSettingsSections.kt`) с новым меню.
