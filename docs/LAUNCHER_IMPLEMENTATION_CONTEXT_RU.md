# Контекст реализации TBox Home

Этот файл хранит проверенные детали лаунчера, чтобы следующие доработки не
повторяли разведку OEM API.

## Жизненный цикл HOME и обновление APK

- `LauncherHomeActivity` объявлена как `singleTask`, но при замене пакета
  системный запуск HOME и `PackageReplacedReceiver` могли пересечься.
  `FLAG_ACTIVITY_CLEAR_TASK` в receiver завершал старую задачу и создавал
  новый экземпляр, пока старый ещё не успел уничтожиться.
- Запоздавший `onStop`/`onDestroy` старого экземпляра обнулял глобальные
  `LauncherHomeActivityHolder.isStarted` и `isFirstDrawComplete`. В результате
  у живого экземпляра навсегда останавливались видеообои
  (`Live wallpaper state: paused=true, started=false`) и не запускалась
  Filament-сцена 3D-машины (нет `Car3DRender: FIRST_FRAME`), хотя на экране
  оставался обычный интерфейс HOME.
- Правило: после `MY_PACKAGE_REPLACED` HOME перезапускается без
  `FLAG_ACTIVITY_CLEAR_TASK` (используются `NEW_TASK | SINGLE_TOP` и
  существующий `singleTask`-экземпляр), а общий holder меняет и освобождает
  только экземпляр-владелец. Старый экземпляр при позднем жизненном цикле не
  должен очищать флаги или глобальные оверлеи/VD-ресурсы.
- Проверено на ГУ 17.12.2026: после установки APK создаётся один
  `LauncherHomeActivity`, в логе есть `Car3DRender: FIRST_FRAME`/`MODEL_READY`,
  а видеообои переходят в `paused=false`.
- После перезапуска процесса лаунчера старые VD-задачи могут оказаться на
  display 0 (`visible=false`). Повторный запуск такой задачи на новом VD
  оставлял app-open blur без окна приложения. Лаунчер при первом запуске
  приложения в новом процессе получает список задач через существующий
  `wm.list`, запоминает безопасные пакеты-сироты и перед их повторным
  запуском выполняет `wm.dismiss`/`wm.force_stop`. После этого создаётся
  свежая задача и приложение отображается в VD. Для исправления не требуется
  правка `rootsrv`.
- Если VdAgent присылает `focus_mismatch`, пока запуск ещё не завершён,
  восстановление фокуса host-окна откладывается; преждевременный возврат
  фокуса оставлял лаунчер в blur-состоянии.
- Проверено на ГУ 17.12.2026: при перезапуске процесса лаунчера с открытым
  «Сх Проводник» первое открытие после реального перезапуска создаёт свежую
  задачу, в логе видны `orphanTasksDetected`/`orphanTaskCleanup`, окно
  приложения появляется в VD.
- `LauncherVdPauseActivity` учитывается в `LauncherVdPauseController` до
  фактического `onDestroy` (экземпляр в состоянии pending-finish не считается
  живым для нового pause). При `onResume` активность проверяет фактический
  дисплей и немедленно завершается, если её задача оказалась не на целевом VD
  (например, на display 0 после освобождения VirtualDisplay), чтобы
  pause-экран не перекрыл рабочий стол лаунчера.
- Окно `LauncherVdPauseActivity` выставляет флаги
  `FLAG_FULLSCREEN | FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE`, чтобы на
  Android 9 (где `WindowManagerService.mCurrentFocus` глобален и вторичные
  дисплеи проверяются раньше `DEFAULT_DISPLAY`) скрытые VD не перехватывали
  оконный фокус и не блокировали показ системной клавиатуры (IME) в настройках
  и диалогах на display 0. После скрытия VD (`hideAll` и отложенного pause)
  `LauncherVirtualDisplayFocusController.restoreHostFocusAfterHiddenVdPause`
  дополнительно возвращает AMS-фокус задачи на `LauncherHomeActivity`, если на
  display 0 нет сторонних приложений, AVM или `ScreenOff`. Кроме того,
  `LauncherVdPauseActivity.onResume()` немедленно ставит на главный поток
  `LauncherVirtualDisplayFocusController.releaseFocusAfterVdPause(...)` (с
  отменой в `onPause()`/`onDestroy()`), чтобы после любого сценария `pauseDisplay`
  (`HIDDEN`, `OVERLAY_COVERED`, `DESKTOP_PAGE_HIDDEN`, `MAIN_VD_VISIBLE`,
  `SCREEN_OFF`) глобальный `mFocusedApplicationHandle` в `InputDispatcher` не
  оставался на `FLAG_NOT_FOCUSABLE` окне паузы и не вызывал ANR
  `Input dispatching timed out` на аппаратных клавишах (например,
  `KEYCODE_MEDIA_NEXT`): фокус уходит на `LauncherScreenOffActivity`, на активный
  незапаузенный VD (`reFocusActiveDisplay`) либо на `LauncherHomeActivity` (если
  нет AVM, `LauncherVehicleSettingsActivity` и стороннего приложения на
  display 0). Для диагностики в `DCLlogs` добавлено логирование `WINDOW_FOCUS`
  оверлеев `LauncherNewSettingsOverlayWindow` и `LauncherDarkDialogOverlayWindow`.

## Свободное окно виртуального дисплея

- Режим запуска приложения `LauncherAppLaunchMode.FREE_WINDOW` («Свободное
  окно») — отдельная раскладка VD `VirtualDisplayLayoutMode.FREE_WINDOW`. Она
  использует видимые VD в рабочей зоне справа от ADAS-панели (с учётом
  отступов современного интерфейса); изначально окно занимает всю эту зону.
  Приоритет режима в настройках ярлыка: `FULLSCREEN`, затем `FREE_WINDOW`,
  затем `FULL_WIDTH`, иначе `EMBEDDED`. Старые режимы не меняют поведение.
  В пользовательском меню выбора режима запуска (`LauncherRightPanelAppSettingsDialog`)
  пункт `FREE_WINDOW` временно скрыт через `SHOW_FREE_WINDOW_LAUNCH_MODE_OPTION = false`
  (`visibleAppLaunchModes()`), при этом сама реализация режима и строковые
  ресурсы сохранены в коде.
- Одновременно можно держать до `MAX_FREE_WINDOW_DISPLAYS == 3` свободных
  окон. При запуске нового приложения в этом режиме старое `FREE_WINDOW`
  окно остаётся видимым, только если его текущие `freeWindowBounds` уже
  меньше рабочей зоны. Из таких окон сохраняются не более двух самых свежих
  (`additionalFreeWindows`, от старых к новым); новое приложение становится
  primary. Полноразмерное старое окно не сохраняется. Два сохранённых
  маленьких окна + новое дают три; следующее (четвёртое) вытесняет самое
  старое (его VD-слот скрывается, задача не уничтожается). Если у нового
  приложения ещё нет сохранённой маленькой
  геометрии, он открывается на всю рабочую зону поверх оставшихся маленьких
  окон; после уменьшения нового окна все они снова видны одновременно.
  `selectFreeWindowSlotForLaunch()` переиспользует слот пакета, затем свободный
  слот предпочтительной группы, затем любой слот вне зарезервированных
  (`reservedSlots`) — поэтому три окна одной категории тоже помещаются.
- Геометрия хранится в `VirtualDisplayUiState.freeWindowBounds` как
  `VirtualDisplayWindowBounds` в пикселях относительно рабочей зоны;
  `freeWindowWorkWidth/Height` — её измеренные размеры. `null` означает
  «занимает всю рабочую зону». Размеры ограничены рабочей зоной и минимумом
  `FREE_WINDOW_MIN_WIDTH_DP`/`FREE_WINDOW_MIN_HEIGHT_DP`; изменение размера
  меняет только соответствующую сторону (`LEFT`, `RIGHT`, `BOTTOM`), а
  перемещение сохраняет размер. Геометрия каждого дополнительного окна —
  в `additionalFreeWindows[i].bounds`; общие размеры рабочей зоны одни на
  состояние. `withFreeWindowBounds()` обновляет primary или extra по слоту.
- `LauncherVirtualDisplayOverlay` вне режима `FREE_WINDOW` по-прежнему
  рисует полноэкранную `Row` с весами сплита и поглощающий клик слой. Для
  `FREE_WINDOW` он одним циклом с `key(slot)` рисует `VirtualDisplaySurfaceHost`
  для всех `visibleFreeWindowEntries()` (extra снизу, primary сверху) в
  вычисленных прямоугольниках; остальная часть окна лаунчера не
  перехватывает касания, поэтому открытый рабочий стол снова принимает
  нажатия. Единый call site с ключом слота сохраняет SurfaceView при смене
  primary/extra.
  `shouldHideDesktopContentForVisibleVd()` в современном интерфейсе также
  перестаёт скрывать контент `LauncherRightPanel` (alpha=0), как только окно
  стало меньше рабочей зоны.
- Ручки свободного окна — отдельные `TYPE_APPLICATION_OVERLAY`-окна
  (`LauncherVirtualDisplayFreeWindowHandleOverlay`), потому что `SurfaceView` VD
  выводится с `setZOrderOnTop(true)`: верхние три точки перемещают окно,
  боковые поручни меняют ширину, нижний — высоту. Во время жеста размер
  поверхности откладывается через `visibleSplitResizeInProgressFlow`, а
  `VirtualDisplay.resize()` применяется после отпускания. Ручки создаются
  парой `(slot, kind)` для каждого из до трёх окон; изменение размеров и
  позиции адресуется конкретному слоту. Выбор приложения по краям в этом
  режиме не открывается.
- У каждого свободного окна в верхнем левом углу есть серая круглая кнопка с
  крестиком, а в верхнем правом — такая же кнопка с контурным квадратом
  «Открыть в рабочей области» (`VirtualDisplayWindowControlButton`, 32dp окно,
  круг 26dp, отступ 6dp). Это дополнительные `HandleKind.CLOSE`/`EXPAND` в
  `LauncherVirtualDisplayFreeWindowHandleOverlay`: они показываются и
  скрываются вместе с ручками по тому же 5-секундному таймеру бездействия.
  Пока ручки скрыты, первое касание кнопки только возвращает их. Крестик
  вызывает `closeFreeWindow(slot)`: сначала `wm.dismiss` задачи приложения на
  `displayId` этого слота, затем `releaseSlot(...)`; если закрыт primary,
  самый новый extra становится primary
  (`virtualDisplayStateAfterFreeWindowSlotsEmptied`), остальные окна остаются.
  До завершения закрытия `closingSlots` скрывает ручки этого слота. Квадрат
  вызывает `openFreeWindowInWorkArea(slot)`: состояние переходит в `EMBEDDED`
  с тем же слотом/дисплеем/задачей без перезапуска,
  `persistFreeWindowBounds()` сохраняет геометрию, остальные свободные окна
  уходят из видимой раскладки и приостанавливаются через
  `hideInactiveSurfaces()`.
- Если объединение видимых свободных окон не покрывает всю измеренную рабочую
  зону (`isWorkAreaCoveredByFreeWindows()`),
  `VirtualDisplayUiState.isFreeWindowDesktopExposed == true`:
  `LauncherPanelAnimationPolicy` и видеообои не считают VD полностью
  перекрывающим рабочий стол (и не размывают его), а
  `LauncherVirtualDisplayFocusController` снимает `FLAG_NOT_FOCUSABLE` и
  возвращает фокус окну HOME. Полноразмерное окно (в том числе дополнительное,
  растянутое на всю зону) снова скрывает интерактивный стол. Доступность
  слотов для фокуса, паузы экрана/AVM и `visibleDisplayIdsSnapshot()` теперь
  считается через `visibleVirtualDisplaySlots()`, включая все extra-слоты.
  Оверлеи, настройки и AVM по-прежнему ставят анимации на паузу.
- Геометрия сохраняется по пакету в `LauncherAppConfigStore`
  (`virtual_display_free_window_bounds_<package>`): при завершении drag и
  дополнительно в `hideAll` (кнопка «Домой», все видимые free-окна).
  Следующий
  `launchSingleApp`/`prepareDisplayForExternalLaunch`/`revealHiddenDisplayForPackage`
  с режимом `FREE_WINDOW` загружает её и снова ограничивает текущей рабочей
  зоной. Вне VD `FREE_WINDOW` деградирует до существующего embedded/freeform
  запуска. У виджетов, API запуска и восстановления после настроек/AVM
  прокинут тот же режим; при подмене приложения в слоте его раскладка
  восстанавливается из его собственной настройки. `hideAll` очищает
  `additionalFreeWindows` в рабочем состоянии (после «Домой» окна нужно
  открыть заново; их геометрия сохранена). `stateBeforeSettings` /
  `stateBeforeAvm` сохраняют весь набор и после закрытия настроек/AVM
  возобновляют все слоты через `visibleVirtualDisplaySlots()`.
  `virtualDisplayStateAfterFreeWindowSlotsEmptied()`/`virtualDisplayStateAfterRelease()`
  при закрытии primary повышают самый новый extra до primary, а опустевший
  extra просто убирают; `virtualDisplayStateAfterPackageRemoved()` удаляет
  extra этого пакета.

## Окно программы на рабочем столе

- В меню добавления элемента на рабочий стол (`+` в режиме редактирования,
  память `+ → Окно программы`) появился пункт «Окно программы» над «Виджет».
  Под ним мелким текстом указан лимит «Максимум 4 окна». Выбор открывает
  общий `LauncherAppPickerDialog` со списком установленных приложений.
- Окна добавления элемента, настройки ярлыка/окна-программы и выбора
  приложения используют увеличенную ширину
  `LAUNCHER_ENLARGED_DIALOG_MAX_WIDTH` (520dp × 1.3 = 676dp). У общего
  `LauncherAppPickerDialog` список дополнительно масштабируется через
  `LocalDensity` с коэффициентом `APP_PICKER_LIST_SCALE = 1.3f`, поэтому
  иконки, шрифт, отступы и строки списка тоже на 30% больше. Кнопки закрытия
  этих окон подписаны `action_done` («Готово»/«Done») вместо «Отмена»/«Закрыть»
  (включая подменю выбора назначения, контакта и пользовательского виджета).
  Текст диалогов настройки окна-программы, ярлыка приложения и сплит-пресета
  масштабируется через `textScale = LAUNCHER_DIALOG_TEXT_SCALE` (1.3):
  `LauncherDialogTextScale` подменяет только `LocalDensity.fontScale`
  (отступы/`dp` не меняются), поэтому надписи и подписи кнопок этих
  `LauncherDarkAlertDialog` на 30% больше.
- Новый элемент рабочего стола — `LauncherHomeItem.ProgramWindow(windowId,
  packageName, col, row, spanX = 2, spanY = 3, slotIndex)`. Ключ
  `program_window:<windowId>@<slot>`, JSON-тип `program_window`. Он хранится в
  общем `home_items_json` и 2D-сетке страницы; `homeItemSpanX/Y`,
  `homeItemCol/Row`, `homeItemOccupiedCells2D`, `moveHomeItem2D`,
  `resizeHomeItem2D`, `withSlot` и `withColRow` понимают его наравне с
  `CustomWidget`. Значит, окно переносится и растягивается ручками режима
  редактирования (включая правый/нижний край) с той же проверкой коллизий.
  `LauncherHomeStore.addProgramWindow()` ставит его в первое свободное место
  размером 2×3 (сначала рядом с нажатой пустой ячейкой), а при отсутствии
  места или `MAX_PROGRAM_WINDOWS == 4` возвращает `false`; UI показывает
  соответствующий toast. Предел считается по всем трём страницам.
- В покое виджет по умолчанию рисует по центру название приложения вместо
  значка и плитки. `LauncherProgramWindowPlaceholderTitle` берёт `label` из `LaunchableAppEntry`
  (при пустом label — `packageName`), рисует его по центру жирным
  `FontWeight.Black` шрифтом 24sp, не более двух строк с
  `TextOverflow.Ellipsis`. Прозрачность задаёт
  `resolveProgramWindowPlaceholderTitleAlpha` через `graphicsLayer` всей надписи:
  в современном стиле она использует 40% прозрачности панелей текущей темы по
  той же формуле, что и кнопки (`1 − (1 − floatingSurfaceAlpha) × 0.40`), чтобы
  надпись оставалась менее прозрачной, чем подложки; в классическом стиле — 1.0.
- При включённой настройке «Показывать иконку» вместо надписи рисуется прежняя
  заглушка-плитка `LauncherProgramWindowPlaceholderIcon` 60dp × `iconScale` со
  значком 39dp × `iconScale` (как у иконок рабочего стола), скруглением
  `cornerRadiusDp` и радиальным градиентом к краю.
- По умолчанию фон placeholder прозрачный: в тёмной теме —
  `LauncherColors.CardDark.copy(alpha = 0.06f)`, в светлой — лёгкая белая
  вуаль `Color.White.copy(alpha = 0.18f)`, вместо `0.88f` у окна с запущенным
  приложением (и в edit-режиме, когда показывается та же заглушка).
  Если настройка «Прозрачный фон» выключена, placeholder получает тот же матовый
  фон, что и другие виджеты: `floatingDesktopCardSurface(...)` с frosted-glass
  blur и `floatingSurfaceAlphaState` (общая «Прозрачность панелей») в современном
  стиле, а в классическом — `resolveRightPanelTopWidgetBgColor(...)` со
  стандартной альфой и рамкой. Запущенное окно с `VirtualDisplaySurfaceHost`
  этот фон не меняет.
  Нажатие вызывает
  `LauncherVirtualDisplayManager.openProgramWindow(windowId, packageName,
  pageIndex)`. Пока окно запущено, вместо заглушки показывается
  `VirtualDisplaySurfaceHost` (сделан `internal`) с `floatingUiEnabled=false`;
  тач/жесты уходят в VD, а при входе в режим редактирования SurfaceView
  заменяется заглушкой, чтобы родительские drag/resize-жесты и ручки
  работали без перехвата. Ключ `session.generation` пересоздаёт SurfaceView
  после закрытия/повторного запуска. Для скругления углов этого window-виджета
  хост получает `roundingMode = GLES_SHADER` (тот же существующий
  `VdRoundedGlRenderer`, что и в «GLES2-шейдер (вариант 2)»): SurfaceView с
  `setZOrderOnTop(true)` выводится над Compose и игнорирует `Modifier.clip()`,
  поэтому без GLES-прохода углы содержимого оставались прямоугольными, хотя
  фон/заглушка карточки уже были скруглены. В режиме TextureView этот же
  `cornerRadius` применяется обычным Compose `clip()`; отдельного пользовательского
  переключателя для окон программ не требуется.
- `VirtualDisplaySurfaceHost` окна-программы показывается только при
  `programWindowOverlayAllowed` (страница текущая и основной VD не перекрывает
  рабочий стол). После внешнего полноэкранного запуска из виджета (например,
  обложка Яндекс.Музыки) и его adoption в рабочую зону старая страница могла
  ещё удерживаться в композиции, а её top-z `SurfaceView` оставался поверх
  любой страницы — окна висели на всех страницах и продолжали рендериться.
  Теперь неактивная страница не рисует SurfaceView (только обычный placeholder
  в Compose), пока страница снова не станет текущей. Кроме того, на Android 9
  (API 28) вызов `visibility = GONE` непосредственно перед отсоединением
  `SurfaceView` переносит `mSurfaceControl` в `mDeferredDestroySurfaceControl`,
  который `SurfaceView.onDetachedFromWindow()` на API 28 не уничтожает, оставляя
  «осиротевший» top-z слой в SurfaceFlinger поверх всех страниц. Поэтому
  `VirtualDisplaySurfaceHost` больше не выставляет `GONE` в `DisposableEffect.onDispose`,
  а освобождает хост через `AndroidView.onRelease` (`onHostReleased()`) и
  `VirtualDisplaySurfaceView.onDetachedFromWindow()` (с очисткой GL-поверхности
  до прозрачного кадра в `VdRoundedGlRenderer.detachOutputSurfaceBlocking()`,
  API 28 cleanup для `mDeferredDestroySurfaceControl`/`mSurfaceControl`/`mBackgroundControl`
  и `hostRoot?.postInvalidateOnAnimation()` для сброса отложенных SurfaceControl-транзакций).
- Тот же верхний z-order `SurfaceView` давал непрозрачную `LauncherVdPauseActivity`
  поверх зоны ADAS при перелистывании страниц. `LauncherRightPanel` на каждом
  кадре прокрутки считает левую границу элемента в координатах viewport:
  `programWindowPastViewportLeft = baseXPx + (pageIndex - currentHomePage -
  pagerState.currentPageOffsetFraction) * maxWidthPx < 0f` (плюс fallback по
  измеренным `closeButtonBounds`/`LauncherEmbeddedBoundsState.embeddedZoneBounds.left`).
  Когда левая граница уходит за viewport (или окно на паузе `session.suspended`,
  или в режиме перетаскивания), `VirtualDisplaySurfaceHost` не монтируется —
  вместо чёрного `Box` на карточке поверх матовой подложки (`floatingDesktopCardSurface`)
  отображается последний захваченный реальный кадр из
  `LauncherProgramWindowSnapshotStore` (или `LauncherProgramWindowPlaceholder`
  при холодном запуске до первого кадра). Он участвует в обычном порядке
  отрисовки Compose и плавно уходит под зону ADAS вместе с остальной страницей.
  Захват последнего кадра выполняется в `VdRoundedGlRenderer` через offscreen FBO
  (и в `VirtualDisplayTextureView` через `getBitmap`) строго событийно — один
  раз при первом реальном кадре, синхронно на старте подтверждённого скролла
  (`LauncherProgramWindowSnapshotStore.captureAllNow()` /
  `VdRoundedGlRenderer.captureSnapshotBlocking()` без очистки живой поверхности)
  и перед `detachOutputSurfaceBlocking()` / `onSurfaceTextureDestroyed()`
  (пропуская повторный `glReadPixels`/`getBitmap`, если `snapshotUpToDate`).
  При переходе к снимку (`resolveProgramWindowSurfaceState`) хост `SurfaceView`
  остаётся смонтированным ещё на 2 кадра (`withFrameNanos`), пока под ним не
  отрисуется свежий снимок поверх матовой подложки (`handoffToSnapshot`), чтобы
  очистка top-z слоя в прозрачный не давала моргания до обоев или старого снимка.
  При пересечении левой границы зоны ADAS (`surfaceCrossedAdasZone`) или закрытии
  сессии размонтирование выполняется сразу.
  Пока активно живое непрозрачное окно `SurfaceView` с отрисованным первым
  кадром (`renderBackdropAndSnapshot == false`), внутренняя матовая подложка и
  слой `Image(snapshot)` под ним не рисуются (сохраняются только внешняя тень и
  рамка). До прихода первого реального нечёрного кадра (`holdFirstRealFrame`,
  проверка `isRgbaBufferNonBlack` с защитным таймаутом 2 с) `SurfaceView`
  остаётся прозрачным (а `TextureView` с `alpha = 0f`), поэтому последний снимок
  (или матовая карточка с иконкой) не сменяется чёрным кадром при открытии или
  возврате на страницу. При закрытии/переносе окна снимок очищается. Проверяется
  `LauncherProgramWindowSnapshotStoreTest`. Вычисление по
  `currentPageOffsetFraction` (а не только по `onGloballyPositioned`, который
  не обновляется каждый кадр во время pager-анимации) остаётся защитным
  fallback-условием скрытия до захода в зону ADAS.
- Время жизни окна отдельное от основного `VirtualDisplayUiState`:
  `VirtualDisplayProgramWindowSession(windowId, packageName, slot, pageIndex,
  pageSuspended, coveredByMainApp, coveredByOverlay, generation)` в
  `LauncherVirtualDisplayManager.programWindowSessions`; вычисляемый
  `suspended = pageSuspended || coveredByMainApp || coveredByOverlay`.
  `openProgramWindow()` занимает слот, которого нет ни в
  `visibleVirtualDisplaySlots()` основного режима, ни у других окон программ,
  кладёт пакет в слот как `pendingLaunch`, добавляет in-memory сессию и
  запускает обычный `dispatchLaunchOnDisplay()` после attach SurfaceView.
  Идентификатор сессии не сохраняется между процессами: после перезапуска
  лаунчера виджет снова показывает иконку/название.
- Слоты окон программ зарезервированы от основных аллокаторов:
  `selectVirtualDisplaySlotForGroupSingleLaunch(..., excludedSlots)`,
  `selectVirtualDisplaySlotsForGroupSplit(..., excludedSlots)` и
  `selectFreeWindowSlotForLaunch(reservedSlots)`. `hideInactiveSurfaces()`
  не отцепляет SurfaceView этих окон, `hideAll()` пропускает их слоты (отдельный
  reconcile при перекрытии рабочего стола основным VD паузит их через
  `MAIN_VD_VISIBLE`), а
  `minimizeForeignFreeformTasksViaDclwm()`, `moveForeignFreeformTasksToBackViaDclwm()`
  и `switchForeignFreeformTasksToFullscreenViaDclwmDetailed()` исключают
  дисплеи `isProgramWindowDisplay(displayId)`, иначе фоновая уборка лаунчера
  сдвигала/сворачивала их задачи и окно оставалось пустым. `syncProgramWindowWidgets()`
  по списку windowId из `LauncherHomeStore` закрывает сессию и освобождает
  слот после удаления виджета. Удаление виджета во время работы приложения
  сначала асинхронно находит его задачу на `displayId` и вызывает
  `wm.dismiss`; только после этого освобождается VD-слот — иначе Android
  переносит живую задачу на display 0 и она всплывает поверх рабочего стола.
  `releaseAll()`/смерть VdAgent очищают все сессии. `sendBackToProgramWindow()`
  направляет системную «Назад» в последнее тронутое окно программы.
- Кнопка «Закрыть приложения» в root-ветке `dismissForeignFreeformTasks()`
  после `wm.force_stop`/`wm.dismiss` вызывает
  `releaseDisplaysWithoutForeignTasks()`. Освобождение слота без закрытия
  сессии оставляло `programWindowSessions` с мёртвым `displayId` — виджет
  показывал чёрный SurfaceView вместо заглушки. Теперь после release слоты,
  которым соответствовала сессия окна программы, дополнительно проходят
  `closeProgramWindow()` (без `dismissTask`: задачи уже закрыты), поэтому
  значение `programWindowSessions` очищается и возвращается иконка с названием.
  Это работает и для `suspended`-сессии на другой странице. В конце обеих
  веток `dismissForeignFreeformTasks()` дополнительно вызывается
  `closeProgramWindowSessionsAfterCloseAll()`: оставшиеся (например, если
  release-ветка не выполнялась) сессии закрываются с `dismissTask=true`,
  поэтому Close All не оставляет за заглушкой живую задачу.
- При нажатии «Домой», пока приложение открыто в обычном VD-состоянии
  (`EMBEDDED`, `FULL_WIDTH`, `SPLIT` или `FREE_WINDOW`), `goLauncherHome()`
  до `hideAll()` вызывает `adoptVisibleDisplaysIntoProgramWindows()`.
  Метод читает виджеты `ProgramWindow` со всех страниц (текущая страница в
  приоритете), находит для видимого пакета свободный по `windowId` виджет и
  перепривязывает тот же `slot`/`displayId`/задачу к новой
  `VirtualDisplayProgramWindowSession` без перезапуска приложения. После этого
  `hideAll()` скрывает только остальные VD; его `protectedProgramSlots` теперь
  защищает все текущие слоты окон программ, включая слот, который до этого
  входил в `_uiState` (это важно для текущего кадра передачи). Если виджет
  находится не на активной странице, сессия получает `suspended=true`, а её
  дисплей накрывается `DESKTOP_PAGE_HIDDEN`; на возврате страницы сработает
  обычный `onDesktopPageSettled()` → resume. Если подходящего виджета нет или
  его `windowId` уже занят сессией, поведение кнопки «Домой» остаётся прежним —
  обычный `hideAll()`. Временная оболочка SurfaceView пересоздаётся уже на
  размер виджета (новый attach может временно дать кадр старого размера).
- У окна программы есть маленькая серая круглая кнопка закрытия сверху слева
  (`LauncherVirtualDisplayProgramWindowCloseOverlay`, 32dp окно, круг 26dp,
  белый крестик, отступ 6dp). Она не Compose-ребёнок: VD `SurfaceView` выводится
  с `setZOrderOnTop(true)` поверх обычных Compose-элементов, поэтому кнопка —
  отдельное `TYPE_APPLICATION_OVERLAY`-окно над поверхностью приложения.
  `LauncherRightPanel` передаёт в неё `boundsInWindow` ячейки (через
  `onGloballyPositioned`) и показывает её только для живой, не приостановленной
  сессии на текущей странице, вне edit-режима и когда рабочий стол не скрыт
  полноэкранным VD. `DisposableEffect` и смена `generation` скрывают/пересоздают
  кнопку.
  После каждого касания (общий `LauncherHomeActivity.dispatchTouchEvent` и
  `LauncherVirtualDisplayManager.dispatchTouch`) она появляется снова, а через
  `5_000 мс` без активности скрывается (тот же
  `shouldResetSplitHandleInactivityTimer`, что у ручек split/free-window).
  Тап по кнопке вызывает `closeProgramWindow(windowId, dismissTask=true)`:
  выставляется окно подавления `LauncherExternalFullscreenAdoption.suppressPackage()`
  и признак ручного закрытия `manuallyClosedProgramWindowIds`, затем через общий
  helper `dismissPackageTasksOnDisplayAndWait()` закрываются все задачи пакета
  на `displayId` (`wm.dismiss` с одним повтором и ожиданием исчезновения из
  `listTasks` до `VD_DISMISS_WAIT_TIMEOUT_MS = 700 мс` с записью итога в
  `DclLogRecorder`), после чего сессия и слот освобождаются, а виджет
  возвращает иконку и название. Такой же путь ожидания используется в
  `closeFreeWindow()`.
  При старте перелистывания страниц рабочего стола (`onDesktopPageScrollStarted`)
  обе кнопки (крестик и квадрат) сразу скрываются через
  `setDesktopPageScrolling(true)` и не показываются снова на `ACTION_MOVE`/
  `ACTION_UP`/`updateWindow()`, пока прокрутка не завершится
  (`onDesktopPageSettled` → `setDesktopPageScrolling(false)`).
  На период закрытия `closingGenerations` не даёт SideEffect снова показать
  кнопку до нового `generation`. При screen-off/уничтожении activity/смерти
  VdAgent/fallback оверлей закрывается вместе с остальными окнами ручек.
- Справа сверху у окна программы есть вторая такая же кнопка с контурным
  квадратом «Открыть в рабочей области» (общий `VirtualDisplayWindowControlButton`,
  отдельное `TYPE_APPLICATION_OVERLAY`-окно). Она показывается по тем же
  условиям и таймеру, что и крестик. Тап вызывает
  `openProgramWindowInWorkArea(windowId)`: сессия окна программы снимается, а
  её слот, `displayId` и живая задача переносятся в основной `_uiState` как
  `EMBEDDED` (виджет сразу возвращается к заглушке) без перезапуска
  приложения. После пересоздания поверхности на всю рабочую зону
  `ensureTaskBoundsAfterWorkAreaExpand()` дожидается нового размера слота и
  через `ensureProgramWindowTaskBounds()` возвращает задаче полные bounds.
  Приостановленная (не на текущей странице) сессия для этой кнопки
  недоступна.
- DPI программы окна-виджета настраивается в том же диалоге, который
  открывается по нажатию на окно в режиме редактирования: в него добавлен
  общий блок `LauncherVirtualDisplayDpiSetting` (заголовок «Масштаб
  приложения», слайдер 120/160/200/240 и слово масштаба), использующийся и в
  `LauncherRightPanelAppSettingsDialog` для обычного ярлыка. Значение окна
  хранится отдельным per-window ключом
  `exp_virtual_display_program_window_dpi_<windowId>`
  (`experimentalVirtualDisplayProgramWindowDpi(context, windowId, packageName)` /
  `setExperimentalVirtualDisplayProgramWindowDpi()`) и не меняет per-app DPI
  ярлыка этого же приложения. До первого изменения окно наследует per-app DPI
  приложения, затем общий DPI. Выбор значения вынесен в
  `resolveExperimentalVirtualDisplayProgramWindowDpi()` (проверяется в
  `LauncherVirtualDisplayPolicyTest`); приоритет окна учитывается в
  `VirtualDisplaySurfaceHost` (параметр `programWindowId`),
  `densityDpiForSlot()` и `ensureSlotDensityDpiBeforeLaunch()`, а изменение
  ревизии `experimentalVirtualDisplayProgramWindowDpiRevisionFlow` обновляет
  SurfaceView. Настройка показывается при включённом режиме «одно приложение —
  один экран».
- Сразу под настройкой масштаба в `LauncherRightPanelAppSettingsDialog` и в
  меню окна программы добавлен общий блок
  `LauncherVirtualDisplayResolutionSetting` («Разрешение экрана», слайдер
  «Авто» / `1280×720` / `1600×900` / `1920×1080`, по умолчанию «Авто»).
  Хранится в `exp_virtual_display_app_resolution_<package>` и отдельно для окон
  в `exp_virtual_display_program_window_resolution_<windowId>` (значение
  `"auto"` у окна позволяет явно вернуть честное разрешение окна поверх
  per-app настройки). При выборе фиксированного разрешения
  `VirtualDisplaySurfaceHost` и `VdRoundedGlRenderer` держат размер вывода
  равным размеру окна на экране, а буфер виртуального дисплея задают через
  `resolveVirtualDisplayBufferSize()` (касания в `dispatchTouch()` уже
  масштабируются по `vdWidth/viewWidth` и `vdHeight/viewHeight`). Настройка
  показывается при включённом режиме «одно приложение — один экран».
- В настройке окна программы (контекстное меню в режиме редактирования) над
  ползунком масштаба добавлен тумблер «Запускать приложение автоматически».
  Значение хранится отдельно для каждого `windowId` в
  `exp_virtual_display_program_window_auto_launch_<windowId>`, по умолчанию
  выключено; `experimentalVirtualDisplayProgramWindowAutoLaunchRevisionFlow`
  обновляет UI. `LauncherVirtualDisplayManager` читает его через
  `experimentalVirtualDisplayProgramWindowAutoLaunch` и при
  `shouldAutoLaunchProgramWindow(enabled, launcherFullyLoaded, desktopVisible,
  hasSession, manuallyClosed)` (включено, Stage 3 пройден, рабочий стол не
  перекрыт основным VD, сессии ещё нет и окно не закрыто вручную в текущей
  сессии) вызывает `openProgramWindow()` для виджетов текущей страницы. При
  явном повторном открытии окна пользователем признак `manuallyClosed`
  снимается (а при удалении виджета очищается в `syncProgramWindowWidgets()`).
  Запуск выполняется в `reconcileProgramWindowVisibility()` при
  переходе на страницу и при снятии перекрытия основным VD; при старте
  `LauncherHomeActivity` вызывает `onLauncherStartupStage3()` уже после
  завершения Stage 3, готовности обоев/3D-модели и стартового снимка
  (`waitForDesktopReadyAndCaptureInitialSnapshot()`), после чего выдерживается
  дополнительная пауза `PROGRAM_WINDOW_AUTO_LAUNCH_INITIAL_DELAY_MS = 5 с` до
  запуска первого виджета. Если на странице несколько виджетов с автозапуском,
  они открываются строго последовательно через очередь
  `runSequentialProgramWindowAutoLaunch()`: после вызова `openProgramWindow()`
  ожидается завершение подключения VD и стартового запуска (`pendingLaunch ==
  null`, с таймаутом `10 с`), затем выдерживается пауза
  `PROGRAM_WINDOW_AUTO_LAUNCH_STEP_DELAY_MS = 2 с` (контролируется
  `resolveProgramWindowAutoLaunchDelayMs()`) перед созданием следующего VD.
  При скролле, уходе со страницы, перекрытии основным VD/оверлеем или fallback
  очередь прерывается и возобновляется после возврата на видимый рабочий стол.
  Пока основной VD перекрывает рабочий стол — в том числе если ярлык основного
  приложения автоматически переключил страницу на ту, где есть окно-виджет, —
  автозапуск отложен; после скрытия основной программы он срабатывает для
  текущей страницы. Уже существующая сессия не запускается повторно. Открытый
  `FREE_WINDOW`, не перекрывающий рабочий стол, считается видимым рабочим
  столом.
- Там же добавлены переключатели внешнего вида placeholder:
  «Показывать иконку» (`exp_virtual_display_program_window_show_icon_<windowId>`,
  по умолчанию `false`,
  `experimentalVirtualDisplayProgramWindowShowIconRevisionFlow`) и
  «Прозрачный фон»
  (`exp_virtual_display_program_window_transparent_background_<windowId>`,
  по умолчанию `true`,
  `experimentalVirtualDisplayProgramWindowTransparentBackgroundRevisionFlow`).
  Оба значения читаются в ветке `LauncherHomeItem.ProgramWindow` по `windowId`.
- Повторный запуск приложения с ярлыка, пока оно открыто в окне программы:- Повторный запуск приложения с ярлыка, пока оно открыто в окне программы:
  `launchSingleApp()` сначала вызывает
  `detachProgramWindowSessionForShortcutLaunch(packageName)`. Для живой сессии
  того же пакета (`holder.currentPackage == package` и `displayId > 0`) она
  снимает только привязку `windowId → session`, **не освобождая слот и не
  закрывая задачу**. Полученный `reusedProgramWindowSlot` сразу становится
  `targetSlot` (для FREE_WINDOW сохраняется список остальных free-окон), поэтому
  `launchSingleApp()` использует тот же `displayId` и тот же task: `vd.launch`
  не переносит activity на другой дисплей. Без этого старый код исключал
  program-slot из аллокации, выбирал второй VD и переносил туда уже существующую
  задачу; часть приложений (например, Яндекс Навигатор) падала в
  `ViewGroup.dispatchMovedToDisplay`, после чего task-monitor скрывал пустой VD
  и экран возвращался на рабочий стол — со второго нажатия слот уже был
  свободен, поэтому запуск проходил. После успешного takeover виджет
  показывает заглушку с иконкой/названием, а состояние `EMBEDDED`/`FULL_WIDTH`/
  `FREE_WINDOW` занимает освобождённый от привязки слот. Кнопка «Домой» затем
  снова может вернуть приложение в этот виджет через adopt-путь выше.
- Задача приложения в VD иногда наследует свёрнутые bounds `2000,2000–2200x2200`
  при повторном использовании после `vd.launch`. `ensureProgramWindowTaskBounds()`
  после успешного запуска/возврата находит задачу на нужном `displayId` и
  заполняет экран `Rect(0, 0, width, height)`: сначала `rootsvc wm.resize`, а при
  отказе — `wm.restore_freeform` и `wm.set_windowing_mode(..., 1)`.
  Если `vd.launch` вернул успех, но задача так и не появилась, через ~1 с
  выполняется запасной `getLaunchIntentForPackage()` с
  `ActivityOptions.setLaunchDisplayId(displayId)`.
- `VirtualDisplayUiState`/основные пути его видимости не меняются: окна
  программ не считаются полноэкранным VD и не скрывают рабочий стол. Хуки
  перелистывания стоят в `LauncherRightPanel`:
  `snapshotFlow { pagerState.isScrollInProgress }` плюс явные вызовы в
  кастомном свайпе `LauncherHomePageSwipeTarget`.
  `onDesktopPageScrollStarted()` не ставит VD на паузу, но сразу при
  подтверждённом старте скролла синхронно захватывает свежие снимки всех
  смонтированных окон программ (`captureAllNow()`) и выставляет
  `desktopPageScrolling = true`, чтобы карточки сразу (и при свайпе влево, и при
  свайпе вправо) плавно переключились на свежий скриншот через 2-кадровый
  handoff без резкого размонтирования на середине жеста. После полного
  завершения перелистывания `onDesktopPageSettled(page)` обновляет
  `programWindowPageIndex`, вызывает `reconcileProgramWindowVisibility()` и
  сбрасывает `desktopPageScrolling = false`.
  У сессии три независимых признака скрытия: `pageSuspended` (её `pageIndex`
  не равен текущей странице), `coveredByMainApp` (основной VD видим и
  перекрывает рабочий стол: `hasAnyVisible && !isFreeWindowDesktopExposed`) и
  `coveredByOverlay` (`shouldPauseProgramWindowsForOverlay`: открыт любой
  оверлей лаунчера из `LauncherVirtualDisplayFocusController.isAnyLauncherOverlayOpen()`,
  настройки с сохранённым состоянием VD `hasSavedStateForSettings()`,
  активный системный оверлей/шторка Android через
  `LauncherNavAccessibilityService.isSystemOverlayVisible()`, AVM 360,
  `LauncherScreenOffActivity`, активные камеры Camd кроме угловых поворотников,
  уход `LauncherHomeActivity` в `onStop` или скрытие под внешним приложением).
  Тот же reconcile подписан на `_uiState`, вызывается из
  `LauncherVirtualDisplayFocusController.syncHostWindowFocus()` (мгновенно для
  всех оверлеев лаунчера), из `LauncherNavAccessibilityService`, из
  AVM/ScreenOff-хуков и из  `LauncherProgramWindowOverlaySyncEffect()` (на уровне
  `Lifecycle.State.CREATED`, включая `LauncherTopShadeWindow.isShowingFlow`,
  `LauncherNewSettingsOverlayWindow.isShowingFlow`,
  `LauncherVehicleSettingsOverlayWindow.isShowingFlow` и
  `LauncherVehicleSettingsUiState.open`).
  Для сессий, скрывшихся из-за страницы, добавляется pause-reason
  `DESKTOP_PAGE_HIDDEN`, для скрытых основным VD — `MAIN_VD_VISIBLE`, для
  перекрытых настройками/шторкой/оверлеем — `OVERLAY_COVERED`; новые причины
  добавляются до снятия старых, чтобы накрытие не мигало. Перед показом
  `LauncherTopShadeWindow`, `LauncherNewSettingsOverlayWindow` и
  `LauncherVehicleSettingsOverlayWindow` синхронно вызывается
  `LauncherProgramWindowSnapshotStore.captureAllNow()`, чтобы свежие снимки
  были готовы ещё до `wm.addView()`. Когда живой виджет перекрывается оверлеем
  (`OVERLAY_COVERED`) или большой программой на рабочем столе
  (`MAIN_VD_VISIBLE`), `reconcileProgramWindowVisibility()` синхронно
  запрашивает свежий скриншот (`LauncherProgramWindowSnapshotStore.captureNow()`)
  и откладывает запуск `LauncherVdPauseActivity` до отсоединения поверхности в
  `detachSurfaceIfMatches()` (обобщённый буфер `pendingDeferredPausesBySlot` с
  fallback-таймером 100 мс на случай, если Home уже в `onStop`/скрыт). При
  `hideDesktopContentForFloatingVd == true` (`programWindowHiddenByMainVd`) или
  `session.coveredByOverlay == true` хост `VirtualDisplaySurfaceHost`
  размонтируется сразу (`forceImmediateUnmount`), чтобы верхний `SurfaceView`
  не задерживался поверх открывающейся большой программы, шторки или оверлея
  настроек; при этом реальный кадр сохраняется в
  `LauncherProgramWindowSnapshotStore` и показывается поверх матовой карточки
  до первого реального кадра возобновлённого приложения
  (`holdUntilFirstRealFrame`).
  Когда все причины сняты, сессия снова видима; задачи проверяются через `wm` —
  живая задача переиспользуется
  (`displayId`, пакет и задача на дисплее живы), а пропавшая закрывается и
  запускается заново в этом же виджете.
  После снятия pause-накрытия Android 9 сам не возвращает фокус задаче окна
  программы, поэтому она может остаться невидимой (чёрный виджет) до касания.
  `resumeProgramWindowsOnPage()` затем по очереди запрашивает фокус для каждого
  возобновлённого окна (`program_window_resume:<page>`), дожидаясь
  `focusResult` и давая задаче нарисовать кадр; последним фокусируется окно,
  которое трогали последним на этой странице (иначе первое). Касание окна
  (`dispatchTouch`) или settle другой страницы отменяют серию; свайп,
  вернувшийся на ту же страницу, её не прерывает.
  `LauncherVdPauseActivity` больше не чёрная и не использует Jetpack Compose:
  наследуется напрямую от `android.app.Activity` и рендерит статичную матовую
  подложку через лёгкий нативный `VdPauseMatteView` (однократный снимок
  `fullScreenBlurBitmapState` из `LauncherActiveAmbilightState` в `onCreate` +
  наложение `computeVdPauseTintOverlayArgb()`, без `Recomposer` и подписок на
  Compose-состояния на скрытых дисплеях без `Surface`; при отсутствии blur —
  сплошной цвет базовой карточки).
- Опция «Скрывать виджеты когда навигатор на экране»
  (`navHideWidgetsOnScreen`, `hideYandexWidgets` в `LauncherLeftPanel`) теперь
  учитывает и навигатор в окне программы: `isYandexNavigationInProgramWindow()`
  смотрит `programWindowSessions` и считает только не приостановленные
  (`suspended == false`) сессии Яндекса. Поэтому на странице, где в окне-виджете
  работает навигатор, миникарта и остальные виджеты ведения скрыты; при
  перелистывании на другую страницу или открытии основного VD поверх рабочего
  стола сессия получает `pageSuspended`/`coveredByMainApp` (`suspended=true`),
  и миникарта снова показывается; при возврате на страницу с навигатором или
  закрытии основного VD обе причины снимаются, и виджеты снова скрываются.
  Тап по фоновой миникарте (`LauncherNavBgMinimapInteractionOverlay`) учитывает
  источник запуска сессии (`VirtualDisplayProgramWindowSession.openedInProgramWindow`):
  если навигатор запущен в окне-виджете (`openProgramWindow`, `openedInProgramWindow = true`)
  и открыт на другой странице, рабочий стол перелистывается на страницу этого виджета;
  если в рабочей зоне поверх открыто другое приложение, оно скрывается через
  `goLauncherHome()` и показывается страница виджета; если же навигатор запускался
  на всю рабочую зону (в том числе если при нажатии «Домой» он был усыновлён в виджет
  с `openedInProgramWindow = false`), тап открывает его обратно на всю рабочую зону.
- Строки пункта меню, описания лимита, picker-заголовка и ошибок добавлены в
  оба flavor (`home_add_program_window*`, `home_program_window_*`). Общая
  документация: `launcher/README.md`. Новых пользовательских настроек нет.
- Тесты: `LauncherHomeGrid2DTest.programWindowDefaultsTo2x3AndSupportsGridResizeAndMove`,
  `LauncherVirtualDisplayFreeWindowPolicyTest.programWindowSlotsCanBeExcludedFromMainVdAllocation`
  (резервирование слотов), существующие 16 тестов free-window продолжены.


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

## Camd DVR и штатный AVM

- У регистратора только один выключатель (`camdRecorderEnabled`); отдельной
  настройки автоматического включения регистратора нет.
- Регистратор не управляет штатной AVM: при включённом выключателе и штатной
  системе 360 на экране он не отправляет `REC ON` и не выключает AVM сам, а
  ждёт пользователя. В настройках показывается красная подсказка.
- Если включено автоматическое выключение штатной AVM, регистратор ждёт её
  выключения и отправляет `REC ON` через 2 секунды после того, как штатная
  AVM выключена. Пока ожидание активно, показывается зелёная подсказка.
- Если пользователь сам выключает штатную AVM, `REC ON` отправляется сразу,
  без двухсекундной задержки; после старта записи показывается «Запись идет».
- Статус под выключателем регистратора берётся из живого `STATUS` camd:
  «Запись идет» показывается только при `rec_active=1`; включённый, но не
  пишущий регистратор отображается как «Запись не идет», при отсутствии связи
  с camd — соответствующая ошибка.
- Когда автоматическое управление AVM включает штатную систему 360 (скорость
  ниже `onSpeed` / режим `R`), активная запись сначала останавливается
  (`REC OFF`), затем через 1 секунду запрашивается `STATUS` и при необходимости
  повторяется каждые 0,5 секунды (до 10 дополнительных проверок, всего до 6 с),
  пока `camd` явно не подтвердит `rec_active = 0` и `rec_enabled = 0`. Только
  после этого отправляется `AVM OFF`, ещё через 1,5 секунды — контрольный
  `STATUS` (с повторным `AVM OFF` при необходимости). Если запись не остановилась
  до таймаута, `AVM OFF` вслепую не отправляется (после последующего перехода
  `STATUS` в остановленное состояние `autoAvmJob` сам перепроверит и отправит
  `AVM OFF`). Пока выполняется последовательность, монитор скорости не
  отправляет дублирующий `AVM OFF`; если условие низкой скорости исчезает до
  команды, восстановление отменяется.
- Когда штатная AVM при парковке выключена (`camdDisableStockAvm = true`),
  доступны взаимоисключающие опции для передачи `R`: 4 камеры 360
  (`camdReverseCameras`) либо только задняя камера (`camdReverseRearOnlyCamera`).
  Режим «только задняя камера» открывает камеру из пресета виджета задней
  камеры (`camdWidgetUdBottomPreset`, fallback `CAMERA_ID_REAR`) на всю ширину
  экрана между верхней и нижней панелями (`fullWidthBounds`).
- Штатное приложение 360 (`com.mengbo.avm`, `FORCED_FULLSCREEN_PACKAGES`) всегда
  игнорирует сохранённые и запрошенные режимы запуска (`EMBEDDED`, `FULL_WIDTH`,
  `FREE_WINDOW`, сплит, freeform, VirtualDisplay и внешний API) и открывается
  полноэкранно на основном дисплее `Display.DEFAULT_DISPLAY` (`0`). При этом оно
  не скрывает предварительно виртуальные дисплеи через `prepareForDefaultDisplayFullscreen`
  и не регистрируется как внешнее полноэкранное приложение в `LauncherActiveAppTracker`
  (`hiddenForExternalApp = true`), поскольку жизненный цикл AVM и пауза VD
  координируются через `LauncherAvmRepository` по `Settings.Global.avm_state`.
- `CamdCameraRepository` логирует изменения ключевых полей `STATUS` (`avm`,
  `keep_avm`, `rec_enabled`, `rec_active`, `open`) и базовый снимок на старте
  сессии `DclLogRecorder` под тегом `CAMD_STATUS`, сверяет фактический
  `connected.keepAvm` с целевым состоянием штатного AVM (с cooldown и защитой
  активной записи DVR), а в `checkReverseAvmRetry` сначала снимает удержание
  `keep_avm=1` через `AVM OFF` и ограничивает повторные вызовы `com.mengbo.avm`
  backoff-серией (`1.5s`, `3.0s`, `5.0s`) до следующего выхода из `R`.
- При включённом автоматическом управлении штатной AVM (`camdAutoDisableStockAvm = true`,
  в том числе в режиме `onSpeed = 0` / «только R») временное выключение штатной AVM
  (`camdDisableStockAvm = true` на скорости `> offSpeed`) не отключает порог
  `camdStockAvmSideCamerasMinSpeed` для боковых камер и камер по поворотникам
  (`isStockAvmDisabledForSideCameras`), поэтому они закрываются при снижении скорости
  ниже `minSpeed` в `D` и не блокируют возврат AVM. Слайдер `minSpeed` в настройках
  остаётся активным. Для R-камер, PDC и инверсии руля по-прежнему используется
  фактический `camdDisableStockAvm`.
- В `CamdSocketClient.wakeUpService` дополнительно отправляется явный broadcast
  `vad.dashing.camd.WAKE` без signature-разрешения (для клиентов с другой
  подписью, как DCL), сохраняя `startForegroundService` и `vad.dashing.camd.START`.
- Добавлена поддержка команды `SNAP` / `SNAP FREE` (`camd >= 0.9.24`, ожидание
  кадра до `15 с` с `0.9.25`): `CamdSocketClient.snapCamera`, `snapPreset`,
  `freeSnap`, `parseSnapResponse` (`shot`/`partial`/`error`/`ERR bad_command`),
  динамический `readTimeoutMs` без retry на post-write таймаут.
- `CamdCameraRepository.captureDirectionSnapshot` снимает одиночный кадр для
  `FRONT`/`REAR`/`LEFT`/`RIGHT` через настроенный пресет виджета (`dcl_front`,
  `dcl_rear`, `dcl_left_side`, `dcl_right_side`) с fallback на сырой ID
  (`8`/`9`/`4`/`5`) при `unknown_preset`/`stock_cal_missing`, читает JPEG по
  пути из ответа и освобождает tmpfs-файл через `SNAP FREE <req>` в `finally`.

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
  регулировка водительского сиденья (`DriverSeatOverlayWindow`): интерактивное
  изображение из двух векторных слоёв (`ic_seat_base` / `ic_seat_backrest`);
  перетаскивание спинки управляет `173` `DRIVER_SEAT_BACK_FR`, основания по
  горизонтали — `174` `DRIVER_SEAT_FR`, по вертикали — `176`
  `DRIVER_SEAT_REAR_END_UD`; команды `1=вперёд/вверх`, `2=назад/вниз`, `0=стоп`;
  пока палец удерживается, спинка визуально наклоняется, а сиденье слегка
  смещается по направлению движения и возвращается после отпускания),
  штатные настройки сидений и
  зеркал (`launchMirrorAdjustSettingsEmbedded`), регулировка пассажирского
  сиденья (`PassengerSeatOverlayWindow`, properties `179` `PASSENGER_SEAT_BACK_FR`
  и `180` `PASSENGER_SEAT_FR`, высота отсутствует; `SeatAdjustSpec.mirrorSeat`
  отражает изображение и жесты по горизонтали: подушка смотрит вправо,
  «вперёд» — движение вправо). Значки кнопок регулировки в панели ADAS и
  шторке, а также заголовки оверлеев ориентированы одинаково с креслами:
  водительское зеркалится влево, пассажирское показывается вправо.
- В новых настройках (раздел «Автомобиль», вкладка «Сиденья» сразу после
  «Основных») — `NewSettingsVehicleSeatsSection`: два интерактивных сиденья
  `SeatAdjustmentControl` (до 2× размера оверлея, по центру по вертикали),
  слева от сидений — сетка 2×3 кнопок M1–M6, применяющих те же пресеты памяти,
  что и профили DRV1–DRV6 в панели ADAS (`SeatMemoryProfileController` /
  `applySeatMemoryProfile`: `MIRROR_SET_DRIVER_MIRROR_LOCATION` +
  `SEAT_POSITION_CALLOUTREQ`), сверху по центру — широкая кнопка
  «Отрегулировать зеркала и сохранить настройку сиденья», открывающая штатные
  регулировки сидений и зеркал (`launchMirrorAdjustSettingsEmbedded`).
- Раздел новых настроек «Профили» (`LauncherNewSettingsProfilesSection`,
  `LauncherProfilesStore`, preferences `tbox_launcher_profiles`): шесть вкладок
  DRV1–DRV6 с полным именем, коротким именем до 4 символов и выбором одного из
  77 значков, новые иконки приведены к визуальному масштабу старых; значок ставится перед коротким именем на вкладках и кнопках
  панели профилей, название активного профиля на вкладке в настройках выделяется зелёным цветом (`NewSettingsDesign.SuccessColor`), а на вкладке первого (основного) профиля справа от названия отображается звёздочка.
  В каждой вкладке выбирается привязанный пресет памяти
  водительского сиденья M1–M6 или «Нет» (по умолчанию во всех профилях «Нет»,
  не синхронизируется между профилями), кнопка «Применить» в правом верхнем углу
  применяет профиль и сохраняет `active_profile_index`. Активный профиль постоянно
  подсвечивается на кнопках DRV1–DRV6 в панели ADAS (`LauncherSeatMemoryPresetsPage`,
  `LauncherCustomAdasPanelRenderer`), в быстрых действиях (`LauncherQuickControlActions`)
  и может отображаться в верхнем статус-баре через индикатор `active_profile`
  (`LauncherHeaderStatusIcons` / `LauncherTopBarPickerOverlayWindow`), нажатие на
  который открывает оверлей выбора всех 6 профилей с полным именем
  (`LauncherProfilesWelcomeWindow.showPicker`). При холодном старте
  восстанавливается только `active_profile_index` без повторной отправки команд M1–M6
  и без перезаписи prefs. Флаг `showInBootPicker` («Добавить в выбор профилей при
  старте») включает профиль в приветственном окне
  `LauncherProfilesWelcomeWindow` с крупными аватарками и полным именем; если
  отмеченных профилей нет, окно при загрузке не показывается. В «Служебное →
  Экспериментальное» есть кнопка принудительного показа этого окна для проверки.
  Синхронизация параметров (`LauncherProfileSettingsStore`, preferences `tbox_launcher_profile_settings`):
  первый профиль является основным (на его вкладке выводится пояснение без переключателей),
  а у профилей 2–6 отображается раздел «Синхронизировать с основным профилем» с
  переключателями по 9 группам параметров (по умолчанию включены; при однократной
  миграции текущие настройки записываются во все 6 профилей, активным становится
  профиль 1): «Обои» (`wallpaper_*` и файлы в `files/profile_wallpapers/profile_N`,
  включая `.mp4`), «Тема» (стиль интерфейса, радиус скругления углов окон и зоны
  ADAS `floating_ui_corner_radius` в диапазоне `4..30 dp` с общим значением по
  умолчанию `16 dp` для оверлей-маски `LauncherVirtualDisplayCornerMaskOverlay` и
  GLES2-шейдера `VdRoundedGlRenderer`, а также для иконок и встроенных виджетов
  рабочего стола; в современном стиле внутренние подложки/карточки/элементы
  настроек и кнопки панелей в зоне ADAS масштабируются относительно `16 dp`:
  в большую сторону — с шагом `0.5` (`(r - 16) / 2`), в меньшую — `1:1` (`r - 16`,
  не ниже `0 dp`) через `LocalFloatingInnerCornerRadiusOffsetDp`, режимы скругления, прозрачность панелей,
  насыщенность, ambilight и настройки `tbox_launcher_theme` / `current_theme` без
  автопереключений тёмной темы от системы/солнца), «Конфигурация нижней панели»
  (`bottom_bar_*`, `bottom_slots_*`, `dock_*` кроме `dock_packages`, `climate_*`,
  `floating_home_*`, `nav_buttons_visible`), «Конфигурация верхней панели» (`top_bar_*`),
  «Конфигурация шторки» (`launcher_top_shade_prefs`), «Конфигурация левой панели (ADAS)»
  (`adas_*` кроме `adas_custom_panels_json`, `nav_*`, `car_model_*`, `camera_*`, `tire_*`
  кроме `tire_low_temp_alert_enabled`, `media_*`, `pdc_*`, `headlight_beams_*`,
  панели/быстрое меню), «Рабочий стол» (`home_items_json`, `autostart_item_key`, сетка,
  `hidden_packages`, `grid_packages`, `dock_packages`, смещения кнопок и
  `tbox_launcher_split_presets`), «Параметры машины» (настройки раздела «Автомобиль», сохраняемые в лаунчере:
  `launcher_gearbox_type`, `gearbox_type_is_6dct`, `cruise_control_type`,
  `head_unit_android_version`, `head_unit_can_mode`, `ccs_pulse_off_ms`,
  `fuel_price_rub`, `fuel_tank_capacity_liters`, `ignore_idle_fuel`,
  `tire_low_temp_alert_enabled`, `ambient_drive_mode_link`, а также записанные
  пользовательские CAN/системные настройки автомобиля под префиксом `car_profile_*`
  — режим вождения, EPS, `ESC OFF`, ассистенты ADAS/AVH/SLA/LAS/TJA/ACC/HMA/BSD/DOW/FCW,
  замки/свет/атмосферная подсветка/дворники/зеркала/комфорт, HUD/ICM/яркость ГУ,
  подголовники/звук/эквалайзер — управляемые через `LauncherVehicleProfileController`
  с исключением ситуативных и опасных команд вроде HDC, фар, окон/люка,
  обогревов и громкости) и «Настройки» (остальные пользовательские настройки
  `tbox_launcher_app_config`, погоды и `SettingsManager`).
  При переключении профиля по CAN отправляются только те параметры, которые
  отличаются от актуального состояния CAN (или изменились относительно предыдущего
  профиля при отсутствии live-ответа CAN). В каждом профиле есть переключатель
  `applyCarSettingsOnBoot` («Применять настройки машины при старте системы»,
  по умолчанию выключен): когда он выключен, при старте системы сохранённые
  CAN-настройки машины не проверяются и не отправляются; когда включён,
  `scheduleBootReconciliation` дожидается готовности CAN и сверяет поступившие
  из шины значения с активным профилем, отправляя только расходящиеся параметры
  (например, повторное выключение `ESC OFF`, если ЭБУ сбросил его после
  перезагрузки). Переключение профилей координируется
  через `LauncherProfileSwitchCoordinator`: пока предыдущий профиль сохраняется
  или применяется (включая CAN и память сиденья), повторное переключение
  блокируется на уровне контроллера и UI.
  Пользовательские виджеты (`tbox_launcher_custom_widgets`) и кастомные панели ADAS
  (`adas_custom_panels_json`) синхронизируются глобально между всеми профилями, тогда как
  их расположение и отображение на рабочем столе, в шторке и в зоне ADAS хранятся отдельно
  в соответствующих группах профиля.
  Любые изменения в активном первом профиле автоматически сохраняются и распространяются на
  все профили 2–6 с включённой синхронизацией соответствующей группы; изменения в активном
  профиле 2–6 автоматически выключают синхронизацию изменённой группы только для этого профиля;
  повторное включение тумблера перезаписывает группу снимком из профиля 1 и применяет её, если
  профиль активен. Сохранение, синхронизация и применение групп логируются с тегом `PROFILES`
  в logcat и `DclLogRecorder`. Если при применении профиля группа не восстановилась,
  `applySavedGroups` возвращает список ошибок; `SeatMemoryProfileController` и быстрое
  применение показывают предупреждение `LauncherProfilesApplyWarningWindow` — таблицу
  «Параметр / Причина» с именем профиля. Ошибки одной группы не отменяют применение остальных.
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
- Конструктор панелей ADAS (`AdasCustomPanelModels.kt`,
  `LauncherCustomAdasPanelRenderer.kt`, `LauncherNewSettingsAdasBuilderSection.kt`,
  вкладка «Конструктор панелей» в разделе «Зона ADAS»): позволяет собрать до
  `MAX_CUSTOM_ADAS_PANELS = 5` пользовательских панелей из 1–4 существующих
  кнопок панели (`AdasAtomicButtonId`), объединять их в составные панели до 5
  свайп-страниц (`HorizontalPager`) и включать умное автопереключение страниц
  по переходам КПП `P → D → P` (`resolveSmartAdasPanelPage`: стартовый `P`,
  движение `D/M`, возврат `D/M → P`, игнорирование промежуточного `R`, опция
  сохранения ручного свайпа внутри фазы). Конфигурация самих кастомных панелей
  хранится глобально под ключом `adas_custom_panels_json` и разделяется всеми
  профилями, тогда как их включение и расположение (`enabled_adas_panel_ids`,
  `adas_top_panels`, `adas_bottom_panels`, `quick_settings_*`) относятся к группе
  `ADAS_PANEL` и настраиваются по профилям; встраивается в
  `LauncherLeftPanel`, `LauncherAdasQuickSettingsWindow` и селектор панелей.

## App drawer и медиаплеер

- Запуск из app drawer (`LauncherAppDrawerWindow` и встроенный drawer в
  `TeslaLauncherScreen`) идёт через `launchLauncherApp`, поэтому соблюдает
  выбранный для приложения режим запуска, включая `FREE_WINDOW`, а не
  принудительно использует embedded.
- App drawer живёт в focusable `TYPE_APPLICATION_OVERLAY`, поэтому остаётся
  выше freeform-приложений. Перед запуском приложения окно обязательно
  удаляется через `removeViewImmediate`.
- Root `ComposeView` перехватывает `KEYCODE_BACK` на down/up, иначе после
  удаления overlay тот же Back может попасть в HOME и поднять чужую задачу.
- Drag-to-grid в system overlay отключён: координаты overlay и HOME относятся
  к разным окнам. Скрытие, сортировка, edit mode и pin-to-first-slot сохранены.
- Play мини-плеера использует `launchAppIfNeeded=true` и
  `keepPlayerForeground=true`; обложка и название открывают привязанный пакет.
- Для штатного радио (`mbcan.stock.radio` на Android 9 mbCAN) при включении
  `eAUDIO_SOURCE_RADIO` мини-плеер разворачивается в плеерный вид с иконкой
  радио вместо обложки, стрелками `canRadioSet(SEEK_DOWN/SEEK_UP, 1)` и кнопкой
  паузы/запуска по центру, переключающей источник между `eAUDIO_SOURCE_RADIO`
  и `eAUDIO_SOURCE_MEDIA`. При запуске воспроизведения в другом плеере поток
  радио автоматически останавливается (`eAUDIO_SOURCE_MEDIA`). В настройках
  панели плеера доступна опция «Переключать волну при старте»
  (`media_radio_switch_station_on_start`, по умолчанию выключена), которая после
  переключения источника на радио отправляет `SEEK_UP` для настройки активной
  волны вместо шипения на неинициализированном тюнере. Дополнительно
  `BackgroundService.onHardKeyEvent` отслеживает кнопки правого джойстика руля
  A9 mbCAN (`WHEEL_RIGHT_JOY_LEFT = 163` → `SEEK_DOWN`,
  `WHEEL_RIGHT_JOY_RIGHT = 165` → `SEEK_UP`, `keyAction = 0`): перед отправкой
  команды выполняется live-чтение `MbCanKnownAudioPropertyId.SOURCE`, и
  переключение срабатывает только когда активен аудиоисточник
  `eAUDIO_SOURCE_RADIO` (это позволяет переключать станции с руля сразу после
  автозапуска радио до открытия `com.wt.multimedia.local`).

## Сторонние AppWidget-виджеты

- Рендеринг сторонних `AppWidget` на рабочем столе и в предпросмотре
  (`LauncherAppWidgetHostView` / `LauncherAppWidgetManager`) поддерживает ручное
  масштабирование содержимого `appWidgetScale` (`0.70f..2.00f`) и регулировку
  целевого DPI `appWidgetDpi` (`0` = авто/системный или `120..480 dpi`) с
  пересчётом логического размера `dp` и центрированного layout-контейнера
  `AppWidgetScaleContainer` в настройках конструктора и меню виджета на рабочем столе.
- Клики сторонних `AppWidget` не перехватываются и не отслеживаются:
  `LauncherAppWidgetManager.createHostView` создаёт `AppWidgetHostView`
  со штатным `Context`, без `AppWidgetInterceptContextWrapper`. Нажатия на
  кнопки (`Play/Pause/Next` Яндекс.Музыки и т.п.) и запуск `Activity`
  (`Яндекс.Навигатор`, обложка альбома и т.п.) обрабатывает сам виджет и
  система. Лаунчер не подменяет `startActivity`/`startIntentSender`, не
  запускает пост-клик watcher'ы, не переносит задачи из виджетов в VD или
  freeform и не применяет к ним `LauncherAppConfigStore.appLaunchMode`.

## Внешние полноэкранные приложения на дисплее 0 и пробуждение скрытых VD

- `LauncherExternalFullscreenAdoption` отслеживает пользовательские приложения,
  которые открылись в обход лаунчера (например, из стороннего `AppWidget` или
  уведомления) в двух случаях:
  1. задача открылась на дисплее 0 в полноэкранном режиме → переносится в
     рабочую VD-зону через
     `LauncherVirtualDisplayManager.adoptPackageFromDefaultDisplay()`;
  2. задача уже живёт на скрытом не-`ProgramWindow` VD-дисплее (`displayId > 0`)
     и поднялась над `LauncherVdPauseActivity` (`visible == true` на этом
     скрытом дисплее) → лаунчер снимает паузу и показывает существующий слот
     через `LauncherVirtualDisplayManager.revealHiddenDisplayForPackage()`.
     Это предотвращает ситуацию на Android 9, когда повторный запуск из виджета
     поднимает `Activity` на скрытом VD без `Surface` (`setSurface(null)`),
     уводит `mFocusedStack` на скрытый дисплей и запускает зацикливание
     `WTL_ActivityStackPlugs` в `system_server`.
- Точка входа — `LauncherNavAccessibilityService.onAccessibilityEvent()` для
  `TYPE_WINDOW_STATE_CHANGED` (без перехвата кликов `AppWidget`, неиспользуемый
  `LauncherHiddenVdRevealGate` удалён). При подключении/переподключении сервиса
  `onAccessibilityServiceConnected()` один раз читает `RootSvcWmBridge.listTasks()`
  и подхватывает как открытое полноэкранное приложение на дисплее 0, так и уже
  проснувшееся приложение на скрытом VD. Дополнительно как страховка работает
  регулярный poll `LauncherVirtualDisplayManager.reconcileClosedDisplaysLocked()`
  (если на Android 9 не пришло accessibility-событие со скрытого дисплея без
  `Surface`).
- Для дисплея 0 кандидат берётся из `RootSvcWmBridge.listTasks()` только при
  `displayId == 0`, `visible == true` и `mode == "fullscreen"`. Для скрытого VD
  `isHiddenVirtualDisplayTaskAwake()` требует `visible == true` у задачи пакета
  на его скрытом `displayId > 0` поверх `LauncherVdPauseActivity` (либо после
  окна стабилизации `HIDDEN_VD_PAUSE_ABSENT_GRACE_MS = 3000 мс`, считая от
  фактического вызова `pauseDisplay()` для отложенной паузы, если pause-задача
  отсутствует), поэтому кнопки управления воспроизведением на виджете
  (`Play/Pause/Next`), не поднимающие `Activity`, и свежий `hideAll` никогда не
  открывают приложение ложно. Слоты `ProgramWindow` и дисплеи на паузе `AVM`/
  `SCREEN_OFF` исключены. Системные пакеты (`FLAG_SYSTEM`,
  `FLAG_UPDATED_SYSTEM_APP`, системный UID, `SYSTEM_PROTECTED_PACKAGES`,
  собственный/root/dclwm-пакеты), приложения с режимом запуска `FULLSCREEN` и
  полноэкранный запуск самого лаунчера через `LauncherActiveAppTracker`
  (`activeAppPackage == packageName` и `launchMode == FULLSCREEN`) не трогаются.
- Целевая раскладка выбирается по `LauncherAppConfigStore.appLaunchMode`:
  `EMBEDDED` → обычная рабочая зона, `FULL_WIDTH` → `fullWidth`,
  `FREE_WINDOW` → `freeWindow`, `FULLSCREEN` — пропуск. Работает только при
  активном VD-режиме (`isVirtualDisplayModeEffective`), не в safe mode, не при
  активном AVM и не при экране выключения (`LauncherScreenOffActivity`). После
  нескольких задержек-повторов (150/350/700/1200 мс) выполняется
  `adoptPackageFromDefaultDisplay()` или `revealHiddenDisplayForPackage()`;
  одновременные попытки сериализованы `Mutex`, а повторные события для уже
  обрабатываемого пакета дедуплицируются. При ручном закрытии окна-виджета или
  свободного окна пакет подавляется на `MANUAL_CLOSE_ADOPTION_SUPPRESSION_MS`
  (`5_000 мс`) через `suppressPackage()` (и снимается при явном запуске
  пользователем через `clearSuppression()`), чтобы задача, временно переехавшая
  на дисплей 0 при уничтожении VD, не захватывалась обратно в `EMBEDDED` VD (при
  появлении такой «убежавшей» полноэкранной задачи на дисплее 0 она дополнительно
  закрывается через `dismissTask`). Если `adoptPackageFromDefaultDisplay()` не
  дождался `displayId` или `movePackageToDisplay` вернул ошибку, свежеподготовленный
  VD откатывается через `hideAll(source = "adopt_rollback:...")`; для успешно
  захваченной задачи используется сокращённый grace
  `VD_VISIBLE_EMPTY_ADOPTED_GRACE_MS` (`1_200 мс`) и быстрый burst-reconcile
  `VD_POST_ADOPT_RECONCILE_DELAYS_MS` при `focus_mismatch` или отсутствии задачи
  сразу после переноса. Проверяется `LauncherExternalFullscreenAdoptionTest`
  (отбор задачи на дисплее 0, пробуждение скрытого VD, системные пакеты,
  полноэкранный режим лаунчера, окно подавления после закрытия, выбор раскладки).
- Для защиты UI-потока и дескрипторов `/dev/ashmem/Parcel` от штормов обновлений
  сторонних `AppWidget` (например, 10–20 `updateAppWidget/с` у виджета Яндекс.Музыки
  с тяжёлыми `Bitmap` после серии нажатий Next/Play/Pause) в
  `MonitoringAppWidgetHostView` (`LauncherAppWidgetManager.kt`) добавлено
  latest-wins объединение обновлений (`AppWidgetUpdateThrottlePolicy`: 250 мс в
  обычном режиме, 600 мс при шторме `>= 8` обновлений/сек, отложенное применение
  при `!isAttachedToWindow` до `onAttachedToWindow`), освобождение `Bitmap`
  отброшенных промежуточных `RemoteViews` (`DroppedRemoteViewsCleaner`:
  `mBitmapCache.mBitmaps` best-effort на API <= 29 + фоновый rate-limited GC-hint
  при `>= 20` отброшенных обновлений без прямой утилизации) и кэширование
  `lastReportedSizeByWidgetId` в `updateHostViewSize()`, чтобы перелистывание
  страниц не рассылало повторные `ACTION_APPWIDGET_OPTIONS_CHANGED`.
  Проверяется `LauncherAppWidgetThrottleTest`.
- Для диагностики редких всплесков Binder/ashmem-нагрузки добавлен тихий по
  умолчанию монитор `LauncherBinderStormMonitor` (`BurstRateTracker`, порог
  `>= 10` событий за 1000 мс, вехи 100/500/1000+ и итог окна, тег logcat
  `BinderStorm`, запись в `DclLogRecorder` как `BINDER_STORM`), подключённый к
  `MonitoringAppWidgetHostView.updateAppWidget` (без обёртки `Context` и без
  перехвата кликов виджетов), `SharedMediaControlService`
  (`onMetadataChanged`/`onPlaybackStateChanged`),
  `MediaControlNotificationListenerService.onNotificationPosted`,
  `LauncherNavAccessibilityService.onAccessibilityEvent` и
  `LauncherVdPauseActivity` (`onCreate`/`onResume`). Проверяется
  `LauncherBinderStormMonitorTest`.
- В `SharedMediaControlService` (`MediaControlService.kt`) снижена
  Binder/ashmem-нагрузка при частых коллбэках `onPlaybackStateChanged` (в частности
  от `ru.yandex.mobile.fmradio`): лёгкие снимки метаданных (`CachedMediaMetadata`:
  `track`/`artist`/`durationMs`/`isLiked` без удержания `MediaMetadata`/`Bitmap`) и
  состояния воспроизведения (`CachedPlaybackState`) кэшируются по пакету и не
  запрашиваются повторно через `controller.metadata`/`controller.playbackState`
  в `publishPlayerStatesLocked()`; `onMetadataChanged` переиспользует переданный
  объект `MediaMetadata`; `onPlaybackStateChanged` обновляет кэш из переданного
  `PlaybackState`, немедленно публикует переходы (`isPlaying`, `supportsLike`,
  `playbackSpeed`), пропускает идентичные снимки и объединяет остальные обновления
  (latest-wins, окно `250` мс). Проверяется `LauncherNewSettingsPolicyTest`.
- Автоостановка штатного радио (`eAUDIO_SOURCE_RADIO`) в `SharedMediaControlService`
  теперь отслеживает все активные non-stock-radio `MediaSession`, даже если пакет не
  входит в `requestedPackages` или ни один виджет мини-плеера не смонтирован:
  `activeSessionsListener` остаётся активным при выданном доступе к уведомлениям,
  а для пакетов вне `requestedPackages` регистрируется лёгкий
  `radioMonitorControllers`-коллбэк только на `onPlaybackStateChanged` и
  `onSessionDestroyed` (без метаданных, обложек и публикаций в UI). «Тихие» вызовы
  `syncControllersLocked(..., notifyOnStart = false)` после первого снимка используют
  `advancePreviousPlayingSnapshot` и больше не «проглатывают» новые переходы
  `false -> true`; `refreshActiveSessions` уведомляет об обнаруженных запусках
  сразу после первого снимка; добавлено диагностическое логирование переходов в
  `DclLogRecorder` с тегом `MEDIA_RADIO`. `AudioManager.AudioPlaybackCallback`
  намеренно не подключён: на API 28 нет публичного `clientPackageName`, поэтому он
  рисковал бы глушить FM-радио по навигационным подсказкам и системным звукам.
  Проверяется `LauncherNewSettingsPolicyTest`.

## Кастомные виджеты и управление сиденьями

- В конструкторе виджетов (`CustomWidgetModels.kt`, `LauncherCustomWidgetView.kt`)
  блоки `ACTION` с ключами `seat_adjust` и `passenger_seat_adjust` рендерятся
  непосредственно как интерактивные перетаскиваемые элементы
  `SeatAdjustmentControl` вместо кнопок открытия оверлеев; в режиме
  редактирования/перетаскивания и предпросмотра (`enabled = false`) жесты
  сидений отключаются, а в шторке при активном перетаскивании сиденья
  `isSeatAdjustDragActive` блокирует случайное срабатывание `shadeSwipeUpDismiss`.
- Готовый шаблон `seat_control` (`CustomWidgetTemplates.all`) создаёт виджет с
  сеткой `6×2`: в верхнем ряду две карточки сидений (`seat_adjust` слева и
  `passenger_seat_adjust` справа, по `colSpan = 3`, с увеличенным весом строки
  `3.2f` против `1.0f`), а под ними — ряд из 6 кнопок памяти `M1`–`M6`
  (`seat_memory_1`..`seat_memory_6`, по `colSpan = 1`).
- Встроенный виджет медиаплеера (`BUILTIN_MEDIA_PLAYER_WIDGET_ID`,
  `CustomWidgetKind.MEDIA_PLAYER`) всегда присутствует в библиотеке виджетов
  (`LauncherCustomWidgetStore.loadWidgets`), добавляется на рабочий стол и в
  верхнюю шторку с размером по умолчанию `3×2`. Он не поддерживает дублирование
  и удаление из библиотеки конструктора (`isBuiltIn()`, `isDeletable()`,
  `isDuplicatable()`), но доступен для редактирования (`isEditable() == true`):
  редактор показывает два ползунка — размер текста (`fontScale`) и
  размер элементов управления (`iconScale`) в диапазоне `0%..100%`, где `0%`
  соответствует текущему базовому размеру (`1.0f`), а `100%` — увеличению в
  2 раза (`2.0f`), — и тумблер **«Автоматически включать музыку после старта»**
  (`media_widget_autoplay_on_start`, по умолчанию выключен) в
  `LauncherAppConfigStore.mediaWidgetAutoPlayOnStart`, под ним (показывается
  только при включённом автовоспроизведении) — тумблер
  **«Включать музыку после старта двигателя»**
  (`media_widget_autoplay_after_engine_start`, по умолчанию выключен; в панели
  ADAS — `media_autoplay_after_engine_start` под `media_autoplay_on_start`), а
  также тумблер **«Переключать волну при старте»**
  (`media_widget_radio_switch_station_on_start`, по умолчанию выключен) в
  `LauncherAppConfigStore.mediaWidgetRadioSwitchStationOnStart`. Масштабы сохраняются в
  `tbox_launcher_custom_widgets` под ключами `builtin_media_player_text_scale` и
  `builtin_media_player_controls_scale` через
  `LauncherCustomWidgetStore.updateBuiltinMediaPlayerScales` (также
  вызывается из `upsertWidget`).
  Если включён тумблер ADAS-панели (`media_autoplay_on_start` при видимой
  `media_mini_player_visible`) или тумблер стандартного виджета,
  `scheduleStartupMediaAutoplay` после полной загрузки лаунчера через 3 с
  запускает выбранный плеер; `isStartupAutoplayEligible` учитывает оба
  независимых источника, поэтому виджет работает и при скрытой панели плеера
  ADAS. При включённом `shouldAutoplayAfterEngineStartOnStartup` у любого из
  активных источников `StartupAutoplayEngineGate` проверяет обороты двигателя
  (`CanDataRepository.engineRPM` / `UniversalCanRepository.engineRpmState`,
  сигнал `MbCanSignal.EngineRpm`): если при загрузке лаунчера двигатель уже
  работает (`rpm > 100`), музыка запускается через 3 с после полной загрузки;
  если двигатель заглушен (`rpm <= 100`), запуск откладывается до появления
  `rpm > 100` (подписка на `EngineRpm` снимается в `finally` с
  `NonCancellable`). Для штатного радио на Android 9 `shouldSwitchRadioStationOnStartup`
  проверяет флаг переключения волны только для активного источника автозапуска
  (`media_radio_switch_station_on_start` для ADAS и
  `media_widget_radio_switch_station_on_start` для виджета) и после
  переключения источника на радио отправляет `SEEK_UP`; при ручном запуске
  радио `shouldSwitchRadioStationOnStart` учитывает оба флага. Для Bluetooth
  ожидание подключения телефона — до 2 минут (при ожидании старта двигателя
  таймаут отсчитывается с момента запуска двигателя); на Android 10 автозапуск не
  выполняется (как и для настройки ADAS). Safe-mode сброс выключает оба
  тумблера автовоспроизведения.
- В `LauncherCustomWidgetView` виджет рендерит `LauncherMediaMiniPlayer` с
  `adaptiveLayout = true`, `textScale = spec.fontScale` и
  `controlsScale = spec.iconScale`: в стандартной горизонтальной форме повторяет
  плеер зоны ADAS, при квадратной форме (`aspectRatio` в `[0.88, 1.32]`)
  растягивает обложку альбома на весь виджет с названием/исполнителем сверху и
  кнопками управления снизу, а при вертикальной (`aspectRatio < 0.88`) размещает
  обложку сверху во всю ширину с отступами `8.dp`, название/исполнителя под
  обложкой и кнопки управления внизу. Источники аудио для зоны ADAS и
  встроенного виджета рабочего стола хранятся независимо через
  `MediaPlayerConfigScope.ADAS` (`default_media_package`,
  `selected_media_packages`) и `MediaPlayerConfigScope.DESKTOP_WIDGET`
  (`media_widget_default_package`, `media_widget_selected_packages`, с
  автоматическим снапшотом текущих значений ADAS при первой записи, чтобы
  изменение одного виджета не сбрасывало второй). Переключение активного плеера
  свайпом и меню выбора плеера (отдельные заголовки
  `launcher_media_bind_player_adas` и `launcher_media_bind_player_widget`)
  синхронизируются только между экземплярами своей области через
  `LauncherAppConfigStore.defaultMediaPackageRevisionFlow(scope)` и
  `selectedMediaPackagesRevisionFlow(scope)`. Автозапуск при старте
  (`resolveStartupAutoplayPlan`) учитывает плеер именно активного источника
  (при обоих включённых приоритет у ADAS; флаг переключения радиоволны от
  виджета применяется, если автозапуск направлен на тот же источник радио).
  На рабочем столе
  (`CustomWidgetRenderSurface.DESKTOP`) подложка виджета использует общую
  матовую поверхность `floatingDesktopCardSurface` с `useExternalCardSurface = true`
  и управляется настройками прозрачности панелей
  (`floatingUiPanelTransparency`), а также флагом рамки карточек
  (`showBorder = true` в `buildBuiltinMediaPlayerWidgetSpec`). Для снижения
  нагрузки на CPU/GPU на рабочем столе `DesktopMediaPlayerWidgetHost` изолирует
  подписки `rememberRightPanelAnimationSnapshot()` и учитывает активность
  страницы (`isPageActive`), при `useExternalCardSurface = true` пропускаются
  внутренние `Palette`/альфа-подписки, повторный `clip(RoundedCornerShape)` и
  прозрачный `background`, градиентное затемнение в `SQUARE` рисуется одним
  `MEDIA_SQUARE_SCRIM_BRUSH` в `drawWithContent`, вспышка нажатия уведена в
  draw-фазу, `albumArtBitmap` кешируется по ссылке на `Bitmap`, `audioSourceState`
  собирается только при выбранном штатном радио, бегущая строка
  `SyncedMarqueeText` работает на 15 FPS (`MEDIA_MARQUEE_TICK_DIVISOR = 2` на
  общем `LauncherSynced30FpsClock`), а тяжёлые иконки `mediaPickerApps`
  загружаются лениво при открытии пикера.
- Высокочастотные CAN-блоки в кастомных виджетах (`speed`, `speed_accurate`,
  `rpm`, `steer_angle`, `brake_force`, `instant_fuel`) в
  `LauncherCustomWidgetView.resolveMetricValue` обновляются с частотой 1 FPS
  (`CUSTOM_WIDGET_HIGH_FREQ_CAN_INTERVAL_MS = 1_000L`) через
  `collectAsStateThrottled1FpsWithLifecycle()` / `throttlePhaseLockedLatest()`:
  первое изменение после простоя отображается сразу, частые всплески
  объединяются с фазовым выравниванием по общим 1-секундным границам (чтобы
  несколько CAN-блоков обновлялись за один кадр Compose) и гарантированной
  доставкой последнего значения, а при неизменных данных не держат таймеров
  (0 FPS). Проверяется `LauncherCustomWidgetCanThrottleTest`.
- Живой Ambilight видеообоев и анимированных GIF/WebP не аллоцирует пиксельные
  массивы и `Bitmap` на каждый кадр: `LiveAmbilightWorkspace` переиспользует
  рабочие `IntArray` и 3-слотовые кольца изображений (полный blur и три полосы),
  а `hasSignificantAmbilightFrameDelta` пропускает расчёт и публикацию для
  визуально одинаковых соседних кадров. В современном floating-режиме
  `floatingUiOnly` ограничивает расчёт левым краем/горизонтом и полным
  blur-фоном, без верхних/нижних цветов и полос; ключи кэша и
  `LiveWallpaperAmbilightBridge` включают отдельный `floating`-суффикс, чтобы
  не смешивать данные классического и современного режимов. Живые кадры
  помечаются `isLiveFrame` и применяются без 320-мс цветового твина
  (`resolveLiveAmbilightColorDurationMs`), а `blurRevisionState` инвалидирует
  только draw-фазу панелей вместо рекомпозиции. Угловая маска VD больше не читает
  покадровый `fullScreenBlurBitmapState` и использует собственный
  `loadCornerMaskWallpaperBitmap`. Предтонированная матовая подложка
  (`LauncherFloatingUi`) кешируется по размерам/тону с проверкой `generationId`
  и таким же кольцом без выделения объектов на кадр.
- Защита от краша `SurfaceFlinger` на Android 9 (API ≤ 28): в AOSP API 28
  Binder-транзакция `IGraphicBufferProducer::GET_LAST_QUEUED_BUFFER` (`0x15`),
  вызываемая из `PixelCopy.request(...)`, подвержена гонке в
  `BufferQueueProducer::queueBuffer()` (разыменование `nullptr` в
  `Fence::getFdCount()`, исправлено в API 29). Поэтому в
  `LauncherLiveWallpaper` введён общий guard
  `isPixelCopySafeOnApiLevel()` (`>= Build.VERSION_CODES.Q`):
  - `captureSurfaceViewBitmap()` на API ≤ 28 не вызывает `PixelCopy` и сразу
    возвращает `null`;
  - `resolveLiveVideoUseSurfaceView()` на API ≤ 28 при включённой живой
    анимации (`wallpaper_ambilight_animate_live == true` и
    `ambilightMode != OFF`) принудительно переводит видеообои на `TextureView`
    (`TextureView.getBitmap()` вместо `PixelCopy`), а при выключенной живой
    анимации сохраняет `SurfaceView`, но в статической ветке не вызывает
    `PixelCopy` и сразу берёт кадр из `posterBitmap` или
    `extractSmallVideoFrame(File(filePath))`;
  - в `LauncherAvmBlankActivity` (`LauncherHomeSnapshotHolder.captureViaPixelCopy`)
    на API ≤ 28 вместо `PixelCopy.request(window, ...)` выполняется
    `captureViaSoftwareDraw` (`decorView.draw(Canvas)` поверх кэшированного
    постера видеообоев из `LiveWallpaperPosterCache`), с сохранением
    `screencap` как fallback при ошибке и `PixelCopy` на API 29+.
  Покрыто тестами `LauncherLiveWallpaperTest`.
- Виджет-список (`CustomWidgetKind.LIST`) создаётся кнопкой «+ Список» с
  размером по умолчанию `3×2` и одной колонкой. В него можно добавлять только
  блоки данных: `METRIC` и `CLOCK_DATE` (`CustomWidgetBlockType.isAllowedInListWidget()`);
  кнопки (`ACTION`), макросы (`MACRO`) и `TPMS_QUAD` недоступны в пикере и
  отфильтровываются в `normalizeCustomWidgetSpec` (там же `colSpan` сбрасывается
  в 1, а стиль блока — в `AUTO`). В инспекторе блоков для списка скрыты выбор
  стиля и ширины блока. Каждый блок рендерится строкой: название слева, значение
  справа (для `CLOCK_DATE` — дата слева, время справа). Блоки распределяются
  сверху вниз по колонкам `internalCols` (не больше числа блоков) функцией
  `distributeListWidgetBlocks`; между колонками рисуется вертикальная
  полупрозрачная полоса `2.dp`. В редакторе для списка скрыт ползунок «Строк
  ориентир», а «Колонок внутри» подписан как «Колонок списка».
- Пять стандартных верхних карточек рабочего стола (состояние авто
  `BUILTIN_VEHICLE_STATUS_WIDGET_ID`, пробег `BUILTIN_ODOMETER_WIDGET_ID`,
  бензин/запас хода `BUILTIN_FUEL_WIDGET_ID`, температура
  `BUILTIN_TEMPERATURE_WIDGET_ID`, настройки `BUILTIN_SETTINGS_WIDGET_ID`)
  переведены в переносимые, масштабируемые и удаляемые встроенные виджеты
  сетки рабочего стола (`CustomWidgetKind.VEHICLE_STATUS/ODOMETER/FUEL/TEMPERATURE/SETTINGS`).
  По умолчанию они размещаются в верхнем ряду `row = 0` сетки `13×8`
  (`1 + 3 + 3 + 3 + 3 = 13` слотов), а для существующих установок выполняется
  однократная миграция (`applyDesktopTopWidgetsGridMigration` в
  `LauncherFirstInstallDefaults.kt`), добавляющая по 1 столбцу и 1 строке и
  сдвигающая прежние элементы на 1 ряд вниз. Ограничения размеров
  (`CustomWidgetSpec.sizeConstraint()` / `resolveConstrainedWidgetResizeSpan`):
  - состояние авто — `1×1` (только иконка) или `2×1` (иконка + подпись статуса
    `Good`/`Warning`/`Error` с пульсацией ошибки как в статус-баре);
  - пробег, бензин, температура — `3×1` по умолчанию, допускают уменьшение до
    `2×1` и растягивание по горизонтали до `6×1`;
  - настройки — свободно масштабируемый в обоих измерениях (`3×1` по умолчанию);
    автоматически переключается между рядом из 4 кнопок, сеткой `2×2` и
    вертикальным столбцом из 4 кнопок в зависимости от пропорций карточки, с
    пропорциональным масштабированием кнопок.
  В конструкторе виджетов библиотека разделена на две колонки: слева «Мои
  виджеты» (только созданные вручную и добавленные Android-виджеты), справа
  «Стандартные виджеты» (встроенный медиаплеер и 5 стандартных виджетов стола).
  Для всех 5 стандартных виджетов доступен редактор с единым ползунком масштаба
  текста (`60%..200%`, ключи `builtin_*_text_scale` в
  `tbox_launcher_custom_widgets`), при этом удаление и дублирование из
  библиотеки отключены.
  У стандартных карточек «Пробег», «Бензин» и «Температура»
  (`LauncherStandardTwoMetricCard`) подпись и значение в каждой колонке
  распределены по высоте весами 3:4:3 — 30% свободной высоты над подписью,
  40% между подписью и значением и 30% под значением.
- Шаблон конструктора `trip_report` («Отчёт по поездке») собирает
  `CustomWidgetKind.LIST`: `4×6` по умолчанию, `internalCols = 1`,
  `showHeader = false`, 21 METRIC-блок в порядке картинки (начало/окончание,
  одометр на старте, пробег, времена движения/простоя/двигателя/парковки/общее,
  запуски, макс. скорость и t° двигателя, мин./макс. t° улицы, средние скорости,
  расход/израсходовано топлива, заправлено/стоимость заправленного/число
  заправок). Для него добавлена категория пикера `CustomWidgetMetricCategory.
  TRIP_REPORT` и 21 метрика `trip_report_*` с заголовками из существующих
  строк `trips_*`; форматирование и ключи собраны в
  `LauncherTripReportMetrics.kt`.
- Значения отчёта публикуются `CanDataRepository.tripReportData:
  StateFlow<TripReportData>` в `publishTripStatsLocked()`. В `TripStatsTracker`
  добавлены и сохраняются в `tbox_can_data_persistence` окончание поездки
  (`tripEndTimeMs` после глушения двигателя), время работы двигателя, число
  запусков, мин./макс. температура улицы и литры/число заправок. Хуки:
  переходы `updateEngineRPM` (`onEngineStarted`/`onEngineStopped`),
  `applyOutsideTemperatureFromCan`/`updateOutsideTemperature` →
  `onOutsideTemperatureSample`, результат `AverageFuelAccumulator.onFuelSample`
  (теперь возвращает литры шага заправки) → `onRefuel`. «Время парковки» =
  общее время (до окончания, иначе до now) минус время работы двигателя;
  одометр на старте = текущий одометр минус пробег поездки; стоимость
  заправленного = литры × текущая цена топлива; при сбросе автопоездки
  (`resetLocalTripDistance`) учитывается, что двигатель уже запущен.
- При глушении двигателя `LauncherTripReportExport.onEngineStopped()` проверяет,
  что отчётный виджет реально стоит на одной из страниц рабочего стола или в
  верхней шторке (`LauncherHomeStore.loadAllPagesItems`,
  `LauncherTopShadeConfigStore.getTiles`), и на IO-потоке пишет текстовый файл
  `PeterCockroaches_yyyyMMdd_HHmmss.txt` в `Download/DCLlogs` (через новый
  `DclLogRecorder.getLogsDirectory()`, с существующими fallback-каталогами).
  Содержимое повторяет строки виджета: первая строка — дата/время начала,
  далее «подпись значение» для блоков в их порядке; при совпадении имени
  файла добавляется суффикс `_2` и т. д. Если ни один такой виджет не
  используется, экспорт не выполняется.
- Для каждого виджета отчёта по поездке (`LauncherTripReportExport.isTripReportWidget`)
  добавлен независимый режим сброса `CustomWidgetSpec.tripReportResetMode:
  TripReportResetMode` (`MANUAL`, `END_OF_DAY`, `END_OF_MONTH`) с сохранением в
  `LauncherCustomWidgetStore` (по умолчанию `MANUAL` для совместимости со
  старыми виджетами). Во вкладке «Блоки» конструктора виджетов
  (`WidgetBuilderBlocksInspector`) показываются два взаимоисключающих
  переключателя: «Сброс данных виджета в конце дня» и «Сброс данных виджета в
  конце месяца». Независимые данные каждого экземпляра (`TripStatsTracker`,
  пробег, `lastPeriodKey`, `lastCheckedBootId`) хранятся в
  `TripReportWidgetsRepository` (`tbox_trip_report_widgets`) и получают события
  из `CanDataRepository` вне `tripFuelLock`; глобальный
  `CanDataRepository.tripReportData` и экспорт `LauncherTripReportExport`
  продолжают работать без изменений. Политика сброса вынесена в
  `TripReportResetPolicy`: сброс выполняется при старте системы (или при
  получении валидного времени `>= 2024` после старта, через
  `ACTION_TIME_CHANGED`/`TIME_SET`/`ACTION_TIMEZONE_CHANGED`), таймеров на
  полночь нет — ночная поездка в процессе не сбрасывается. На свежей загрузке
  (сменился `boot_id`) дневной/месячный виджет сбрасывается сразу при наступлении
  нового календарного дня/месяца (даже если двигатель уже успел запуститься во
  время загрузки ГУ); внутри той же загрузки при активной поездке сброс
  откладывается. Если оба переключателя выключены (`MANUAL`), данные конкретного
  виджета сбрасываются по двойному тапу на нём (`LauncherCustomWidgetView`),
  кроме режима превью и перетаскивания. При создании или дублировании нового
  отчётного виджета ему выделяется отдельное чистое состояние; при удалении —
  очищается.
- Встроенный стандартный виджет «Трек» (`BUILTIN_TRIP_TRACK_WIDGET_ID`,
  `CustomWidgetKind.TRIP_TRACK`, `TripTrackRepository.kt`,
  `LauncherTripTrackWidget.kt`): присутствует в секции «Стандартные виджеты»
  конструктора (не входит в `STANDARD_DESKTOP_BUILTIN_WIDGET_IDS`, чтобы не
  затрагивать миграцию верхней строки из 5 виджетов). Во время активной поездки
  (при наличии размещённого виджета на столе или в шторке) каждые 30 с
  (`TRIP_TRACK_SAMPLE_INTERVAL_MS`) снимает координаты через
  `resolveLiveGpsCoordinates` (TBox UDP с fallback на `LocationManager`) и
  текущую скорость из `CanDataRepository`. Отрисовка выполняется на `Canvas` с
  ориентацией «север всегда сверху» (`projectTripTrackPoints`): старт в центре
  холста, начальный масштаб `30 dp = 1 км`, при приближении маршрута на `6 dp`
  к краю стартовая точка сдвигается, а при превышении доступной области с
  отступом `6 dp` масштаб пропорционально уменьшается, чтобы маршрут целиком
  помещался на холсте. Цвет линии плавно интерполируется по скорости
  (`resolveTrackSpeedColorArgb`, `Brush.linearGradient` вдоль каждого отрезка):
  красный `0–20 км/ч`, плавный переход красный → жёлтый на `20–40 км/ч`,
  жёлтый → зелёный на `40–60 км/ч`, зелёный `≥ 60 км/ч`. В углах виджета
  отображаются: сверху слева `Vmin=`/`Vmax=` (в столбик), сверху справа таймер
  поездки (`CanDataRepository.localTripDurationSeconds` с fallback на длительность
  по точкам трека), снизу слева дистанция, снизу справа перепад высот `HΔ=`
  (разница между максимальной и минимальной высотой, получаемой через
  `resolveLiveGpsFix`). В конструкторе виджетов доступна
  опция «Сохранять трек в конце поездки» (`saveTrackOnTripEnd`, хранится в
  `tbox_launcher_custom_widgets` под ключом `builtin_trip_track_save_on_end`):
  при остановке двигателя (`CanDataRepository.updateEngineRPM`) маршрут при
  наличии не менее 2 точек сохраняется в формате GPX (`dcl_track_yyyyMMdd_HHmmss.gpx`,
  с `<ele>` при наличии высоты)
  в `Download/DCLtracks` (`MediaStore.Downloads` на API 29+, прямая запись +
  `MediaScannerConnection.scanFile` на API 28).
- Шаблон кастомного виджета «Камера (camd)» (`camd_camera`,
  `CustomWidgetKind.CAMD_CAMERA`, `CamdCameraWidgetController.kt`,
  `LauncherCamdCameraWidget.kt`): добавляется из списка шаблонов конструктора
  виджетов (удаляемый/дублируемый). В инспекторе доступны выбор пресета `camd`
  (`camdPreset`, с сырыми камерами `#8/#9/#4/#5/#40..#45` и живыми пресетами из
  `CamdCameraRepository.status`), переключатель кнопки записи видео
  (`camdShowVideoButton`) и переключатель кнопки фото (`camdShowPhotoButton`).
  При включённых кнопках снизу выделяется панель `52 dp`, не перекрывающая
  изображение камеры и наследующая общую прозрачность виджета из
  `surfaceModifier` (`LauncherCustomWidgetView` / `floatingDesktopCardSurface` /
  `CustomWidgetBgMode`). Кнопки разнесены по краям панели (видео слева с
  таймером обратного отсчёта при активной записи, фото справа), а название
  пресета выводится строго по центру панели. Видеообласть `camd` занимает всё
  пространство над панелью (центрировано посередине); для сырых входов
  (`OPEN <id>`) вычисляется центрированная вырезка `crop=`
  (`computeCenteredFillCrop`) под пропорции видеообласти с автообновлением
  разрешения кадра из `SNAP` (`CAMD_DEFAULT_FRAME_ASPECT = 16:9`), чтобы
  изображение полностью заполняло её без искажений и полос; для именованных
  пресетов `OPEN preset=` передаётся без `crop=` (ограничение API `camd`).
  Вывод видео строго синхронизирован с
  `LauncherAvmRepository.isAvmActive`, другими камерами `camd` (рабочий стол,
  задний ход, поворотники), активностью страницы, видимостью шторки
  (`LauncherTopShadeWindow.isShowingFlow`: при скрытии шторки или выходе
  прямоугольника виджета за границы экрана во время анимации вывод сразу
  останавливается, а при открытой шторке экземпляр на рабочем столе ставится
  на паузу), `Lifecycle.State.RESUMED` и режимом превью/перетаскивания. При
  активной штатной AVM в области камеры выводится «Работает штатная AVM». Кнопка видео управляет штатным `REC ON`/`REC OFF` в `camd` с настраиваемой
  длительностью (`camdVideoDurationMinutes`: от `1` до `30` минут, значение `31` —
  бесконечная запись `∞`, по умолчанию `5` минут). При записи круг становится
  красным с обратным отсчётом (или символом `∞`); запись автоматически
  останавливается при активации штатной AVM (`LauncherAvmRepository.isAvmActive`)
  или когда по настройкам включения штатной AVM требуется её возврат
  (`camdAutoDisableStockAvm` и `resolveAutoAvmHoldOff(...) == false`). Кнопка
  фото делает снимок через `SNAP` + `SNAP FREE`,
  сохраняет JPEG в `Download/DCLPhoto` (`MediaStore.Downloads` на API 29+ и
  прямая запись + `MediaScannerConnection.scanFile` на API 28). Ротация по
  последним 20 файлам (`CAMD_MEDIA_MAX_FILES = 20`) выполняется для `DCLPhoto`
  и `DCLVideo`.
- Сетка рабочего стола (`LauncherRightPanel.kt`, `LauncherAppConfigStore.kt`):
  размер по умолчанию `13×8`, допустимые границы — столбцы `6..16`, строки
  `4..14`. Крайние верхний/нижний ряды и крайние левый/правый столбцы ячеек
  всегда привязаны к краям рабочего стола (`computeDesktopGridGeometry`), а
  промежуточные ряды и столбцы распределяются с равным пропорциональным шагом;
  иконки и плитки выровнены по центру своих ячеек (`Alignment.Center`). Прежняя
  раздельная настройка межстрочного интервала убрана из UI, вместо неё добавлен
  общий ползунок «Расстояние между ячейками» (`home_grid_cell_spacing`, `8..60 dp`,
  по умолчанию `20 dp`) для вертикали и горизонтали, а ползунок масштаба
  переименован в «Размер иконок» (`launcher_grid_scale_label`, по умолчанию
  `180%`). Скругление иконок, плиток, встроенных виджетов стола (медиаплеер,
  включая скругление обложки альбома, и 5 стандартных), пользовательских
  виджетов конструктора и рамок/ячеек режима редактирования подчиняется общей
  настройке скругления окон `floating_ui_corner_radius` из вкладки «Тема»
  (`4..30 dp`, по умолчанию `16 dp`). `LauncherRightPanel` и превью
  конструктора передают этот радиус как `cornerRadiusOverrideDp` и для
  пользовательских виджетов; отдельный ползунок радиуса в стиле конструктора
  убран. Внутренние элементы пользовательского виджета (ячейки, карточки
  метрик/кнопок/макросов/часов, TPMS-ячейки, строки списка) получают радиус
  через `resolveCustomWidgetCornerRadii()` от фактического внешнего радиуса:
  база `12dp`/`8dp` плюс смещение по тому же правилу, что кнопки ADAS
  (`resolveFloatingInnerCornerRadiusOffsetDp`: сверх `16dp` — половина
  прибавки, ниже — 1:1, не ниже `0dp`). Круги остаются круглыми. Поле
  `cornerRadiusDp` в `CustomWidgetSpec` оставлено только для совместимости
  сохранённых данных.
  Для защиты текста и угловых элементов от выхода за дугу скругления используется
  `resolveCornerSafeHorizontalPaddingDp`. В режиме
  редактирования рабочего стола панель настроек сетки (`LauncherDesktopEditPanel`)
  отображается вертикально в зоне ADAS (`TeslaLauncherScreen.kt`), скрывая
  3D-машину без уничтожения `TextureView`, с кнопками «Обои» и «Готово» сверху,
  переключателем активной страницы (`1 / 2 / 3`)
  и четырьмя ползунками (столбцы, строки, расстояние между ячейками, размер иконок)
  для текущей страницы. Дополнительные ряды за пределами заданного числа строк
  снизу никогда не добавляются, а вертикальный скролл сетки отключён:
  `computeDesktopGridGeometry` всегда возвращает `totalRows = gridRows` и
  `canvasHeightPx = availHeightPx`, а добавление, перетаскивание и изменение
  размера ограничены `0 until gridRows`. При уменьшении числа строк окна
  программ (`ProgramWindow`), которые перестают помещаться по вертикали
  (`row < 0 || row + spanY > gridRows`), автоматически удаляются со страницы
  (`LauncherHomeStore.removeProgramWindowsOutsideRows`) с закрытием их VD-сессий;
  при рендере и автозапуске (`programWindowFitsVertically`,
  `programWindowPastViewportVertical` и проверка `top`/`bottom` против
  `embeddedZoneBounds`) выход `SurfaceView` окна программы за вертикальные
  границы рабочей зоны также блокируется. При добавлении пользовательских и
  стандартных виджетов `findWidgetPlacement2D` / `buildWidgetPlacementCandidates`
  сначала пытаются разместить желаемый размер в пределах рабочей сетки, затем
  минимально сжимают виджет с учётом `CustomWidgetSizeConstraint` (убывание
  площади, минимум шагов сжатия, близость пропорций). Если даже минимальный
  допустимый размер не помещается, элемент не добавляется и показывается
  предупреждение `widget_builder_desktop_full_toast` (аналогично для
  иконок, сплитов, пунктов назначения, контактов, автоматизаций и дублирования
  виджета, при котором неразмещённая копия удаляется).
- Рабочий стол состоит из **3 страниц** (`HOME_PAGE_COUNT = 3`) на базе
  `HorizontalPager` с переключением только по длинному горизонтальному свайпу
  (`maxOf(160.dp, pageWidth * 0.22f)`, `resolveHomePageSwipeTarget`) или кликом
  по индикатору страниц снизу / кнопкам `1..3` в режиме редактирования.
  Индикатор страниц снизу по центру показывается при старте и появляется
  (или остаётся видимым) после каждого переключения страницы — свайпом,
  кликом по индикатору, автопереключением или из редактора, — а через 5 секунд
  без нового переключения плавно скрывается.
  Последняя активная страница сохраняется синхронно (`commit()`) в
  `home_current_page`, поэтому после выключения и повторной загрузки система
  открывается на той же странице. Ключ `home_current_page` исключён из
  синхронизации профилей (`GLOBAL_EXCLUDED_APP_CONFIG_KEYS`), чтобы перелистывание
  рабочих столов не вызывало пересохранение снимков в остальные профили; при
  применении группы `HOME` профиля открывается первая страница (`HOME_PAGE_DEFAULT = 0`).
  Страница 1 (`index = 0`) сохраняет прежние ключи (`home_items_json`,
  `home_grid_columns`, `home_grid_rows`, `home_grid_cell_spacing`,
  `home_icon_scale`), а страницы 2 и 3 используют независимые суффиксы `_page_1`
  и `_page_2` (включены в профили `LauncherProfileSettingsStore` и резервные
  копии `LauncherBackupManager`).
- В меню редактирования рабочего стола (`LauncherDesktopEditPanel`) добавлен
  выключатель **«Автоматическое переключение страниц»**
  (`home_auto_page_switch_enabled`, по умолчанию выключен). При включении
  показывается выбор целевой страницы (`1..3`) для трёх фаз по аналогии с
  умными панелями ADAS: `P` (`home_auto_page_park_start`), `P→D`
  (`home_auto_page_drive`) и `D→P` (`home_auto_page_park_return`). В рантайме
  `LauncherRightPanel` переиспользует машину состояний
  `resolveSmartAdasPanelPage` (с учётом симуляции КПП
  `LauncherDevVehicleState.gearSlotOverride`), не переключает страницы в режиме
  редактирования и сохраняет ручной свайп до следующей смены фазы КПП. Ключи
  включены в `LauncherFirstInstallDefaults`, группу `HOME` в
  `LauncherProfileSettingsStore` и резервные копии `LauncherBackupManager`.
- В самом низу меню редактирования рабочего стола (`LauncherDesktopEditPanel`)
  добавлен выключатель **«Переключать рабочие столы по нажатию левого колесика
  на руле»** (`home_wheel_page_switch_enabled`, по умолчанию выключен). При
  включении `BackgroundService` через `MbCanEngineFacade.setHardKeyCallback`
  реагирует на нажатие (`keyAction = 0`, антидребезг 120 мс) левого джойстика
  руля A9 mbCAN (`keyCode = 33`, `WHEEL_LEFT_JOY_PRESS`) и циклически
  переключает страницы рабочего стола по выбранному набору
  (`home_wheel_page_switch_pages`, по умолчанию `1-2-3`; варианты в UI под
  тумблером: `1 - 2 - 3`, `1 - 2`, `1 - 3`, `2 - 3`, при нахождении на странице
  вне выбранного набора переходит на первую страницу набора) через
  `LauncherAppConfigStore.cycleHomeCurrentPage`. Ключи включены в
  `LauncherFirstInstallDefaults`, группу `HOME` в
  `LauncherProfileSettingsStore` и резервные копии `LauncherBackupManager`.

## Контакты, адреса навигатора и быстрый набор (HFP)

- Глобальные общие пресеты (не привязанные к профилям водителей) хранятся в
  `LauncherDestinationPresetStore` (`tbox_launcher_destination_presets`, ключи
  `dest_preset:<id>`) и `LauncherPhonePresetStore` (`tbox_launcher_phone_presets`,
  ключи `phone_dial:<id>`, включая флаг `showNumber`; набор иконок
  `LAUNCHER_PHONE_ICONS` объединяет базовые иконки и все 77 значков профилей
  `profile_01`..`profile_77`) в `LauncherContactPresets.kt`
  и включены в резервное копирование `LauncherBackupManager`.
- Раздел «Контакты» (`NEW_SETTINGS_CATEGORY_CONTACTS_ID` в
  `LauncherNewSettingsScreen.kt` / `LauncherNewSettingsContactsSection.kt`)
  предоставляет вкладки «Навигатор» и «Быстрый набор» для создания, изменения,
  тестового запуска/звонка и удаления пресетов с каскадной очисткой ссылок из
  виджетов, верхней шторки и рабочего стола (`deleteDestinationPresetAndCleanup`,
  `deletePhonePresetAndCleanup`).
- Сохранённые адреса и контакты доступны в конструкторе виджетов и макросах
  (`LauncherNewSettingsWidgetBuilderSection.kt`, `LauncherQuickControlActions.kt`,
  `LauncherCustomWidgetView.kt`), на рабочем столе (`LauncherHomeItem.Destination`
  с `presetId` и `LauncherHomeItem.PhoneContact` в `LauncherHomeStore.kt`,
  `LauncherRightPanel.kt`, `LauncherAutostart.kt`, `LauncherEdgeGestureOverlay.kt`)
  и на вкладке «Контакты» верхней шторки (`LauncherTopShadeContent.kt`,
  `LauncherTopShadeConfigStore.kt`), а также в конструкторе панелей ADAS-зоны
  (`AdasButtonCategory.CONTACTS`, `AdasCustomPanelModels.kt`,
  `LauncherNewSettingsAdasBuilderSection.kt`, `LauncherCustomAdasPanelRenderer.kt`).
- В настройках каждой карточки адреса (`LauncherDestinationShortcutDialog`) есть
  переключатель «Отправлять адрес в окно виджет» (`openInProgramWindow` в
  `LauncherDestinationPreset` и `LauncherHomeItem.Destination`, по умолчанию
  `false`, JSON-ключ `open_in_program_window`). Когда он включён и активен режим
  Virtual Display, `launchDestinationShortcut()` вызывает
  `LauncherVirtualDisplayManager.launchDestinationInProgramWindow()`:
  при открытом рабочем столе и наличии окна-виджета `ProgramWindow` с
  Яндекс Навигатором/Картами на **текущей** странице маршрут отправляется прямо
  в него (через `ACTION_VIEW` с `setLaunchDisplayId` для живой сессии или через
  `openProgramWindow(..., viewUri)` для ещё не запущенного виджета); если
  виджет находится на другой странице или рабочий стол перекрыт основным
  приложением, выполняется обычный фолбэк в `EMBEDDED` на текущей странице.
- В разделе «Сервис → Старые настройки → Виджеты Яндекс Навигатора»
  (`YandexNavSettingsContent`: `nav_bg_maneuver_visible`,
  `nav_bg_traffic_light_visible`, `nav_bg_next_turn_visible`,
  `nav_bg_lanes_visible`) все четыре пункта выключены по умолчанию в
  `LauncherFirstInstallDefaults`; одноразовая миграция
  `legacy_yandex_nav_widgets_disable_v1`
  (`applyDisableLegacyYandexNavWidgetsMigration`) выключает их и при обновлении
  со старой версии, сохраняя последующие ручные изменения пользователя.
- Исходящий быстрый набор реализован в пакете `vad.dashing.tbox.phone`
  (`PhoneCallStateRepository`, `LauncherPhoneDialer`, `PhoneDialCallActivity`):
  использует немедленный `Intent.ACTION_CALL` (`tel:`) через Telecom и
  `HfpClientConnectionService` с проверкой подключённого Bluetooth HFP Client
  (`BLUETOOTH_PROFILE_HEADSET_CLIENT = 16` + мониторинг `HeadsetClient` proxy и
  broadcast-состояния) и bridge-активностью `PhoneDialCallActivity` для запроса
  `CALL_PHONE`/`ANSWER_PHONE_CALLS` из сервисных `ComposeView`-оверлеев;
  `CALL_PHONE` также проверяется в `LauncherStartupPermissionsDialog`.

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
  автоматический режимы записываются в `night_mode_auto`; для режима нужен
  `WRITE_SECURE_SETTINGS`. Запись `DAY_NIGHT_STATUS` из непривилегированного
  с targetSdk 36 блокируется SettingsProvider, поэтому при совместимой
  `rootsvc` используется `script.run` (`settings put system`); если пакет
  установлен, но handshake ещё не завершился, запись ждёт следующую синхронизацию
  без исключения, а без пакета выполняется best-effort запись с однократным
  логированием ошибки.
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

## Автоматизации

- В новых настройках добавлен отдельный верхнеуровневый раздел
  `NEW_SETTINGS_CATEGORY_AUTOMATIONS_ID = "automations"` («Автоматизации»,
  краткое описание в `descriptionRes`), без подкатегорий: заголовок и описание
  рисует общий заголовок раздела, содержимое —
  `NewSettingsAutomationsSection` в
  `LauncherNewSettingsAutomationsSection.kt`. Категория добавлена в
  `NEW_SETTINGS_CATEGORIES` и в `when (categoryId)` экрана настроек; иконка —
  `ic_widget_hvac_auto`. Каждая автоматизация — `NewSettingsSectionCard` с
  `NewSettingsToggleRow`; её параметры показываются внутри той же карточки
  только при включённом переключателе.
- Первая автоматизация — «Автоматическое выключение рециркуляции воздуха».
  Ключи `LauncherAppConfigStore`: `automation_recirc_auto_off_enabled`
  (по умолчанию `false`) и `automation_recirc_auto_off_delay_seconds`
  (`1..10`, по умолчанию `3`), общая ревизия
  `automationsRevisionFlow`. Включённый переключатель показывает
  `NewSettingsSliderRow` задержки (шаг 1 с, значение сохраняется по
  `onValueChangeFinished`).
- Рантайм `LauncherRecirculationAutomation.start()` вызывается из
  `LauncherApplication.onCreate()`. Он полностью событийный (без периодического
  опроса): при включённой автоматизации регистрирует source-interest
  `UniversalCanRepository.setSourceSignals("automation_recirc_auto_off", setOf(MbCanSignal.HvacAirRecirculation))`,
  подписывается на `UniversalCanRepository.hvacAirRecirculationState` и при
  выключении отписывается и снимает интерес. При переходе `Off -> On` запускает
  одноразовый таймер на заданную задержку и по истечении отправляет
  `SetProperty(HVAC_AIR_RECIRCULATION, HVAC_AIR_RECIRCULATION_VALUE_OFF)` (без
  резервного опроса в простое; при изменении задержки на лету ожидающий дедлайн
  пересчитывается).
  Каждый UI-путь ручного переключения рециркуляции
  (`sendToggleHvacAirRecirculation` из нижнего дока, шторки, быстрых кнопок и
  оверлея, а также `toggleProp(HVAC_AIR_RECIRCULATION)` в настройках авто)
  перед CAN-командой вызывает
  `LauncherRecirculationAutomation.onManualToggleRequested()`:
  `RecirculationAutoOffStateMachine` помечает такое включение как
  пользовательское (`userOwnedOn`) и не выключает его. После перехода
  рециркуляции в `Off` пометка снимается, и следующее автоматическое
  включение снова обрабатывается. Ручное выключение отменяет ожидающий
  таймер; если состояние стало `Off`, отслеживание автоматического
  включения возобновляется. `Unknown`/`Unavailable` сбрасывают таймер, не
  меняя последнее известное `On/Off`. Физическая кнопка ГУ вне лаунчера
  источник команды не сообщает и трактуется как автоматическое включение.
  Логика покрыта `LauncherRecirculationAutomationTest` (авто-включение и
  задержка, пользовательское включение и последующее ручное выключение,
  автоматическое включение сразу после ручного выключения, выключенная
  автоматизация и смена задержки).
- Вторая автоматизация раздела — «Автоматическое переключение режимов езды»
  (`automation_drive_mode_speed_enabled`, по умолчанию `false`). Под ней два
  `NewSettingsSliderRow`: NOR при скорости выше
  (`automation_drive_mode_nor_speed_kmh`, диапазон `5..100`, по умолчанию `20`)
  и ECO при скорости ниже (`automation_drive_mode_eco_speed_kmh`, диапазон
  `0..100`, по умолчанию `5`). `normalizeAutomationDriveModeSpeeds()`
  нормализует пару и всегда держит NOR строго выше ECO: UI при движении
  ползунка NOR ограничивает его снизу `eco + 1`, ползунок ECO — сверху
  `nor - 1`, а `setAutomationDriveModeSpeedThresholds()` дополнительно
  нормализует и сохраняет пару (ревизия — общий `automationsRevisionFlow`).
  В блоке есть переключатель «Переключать режимы только если включён ECO или
  NOR» (`automation_drive_mode_only_eco_nor`, по умолчанию `true`). При нём
  `isDriveModeSwitchAllowedByMode()` разрешает автоматическую смену только
  пока текущий режим — ECO или NOR; при ручном SPT, SNOW, MUD, SAND, SMART
  (или неизвестном режиме) команды не отправляются. При выключенном
  переключателе автоматизация может сменить любой режим по скорости.
  Рантайм `LauncherDriveModeAutomation.start()` (из
  `LauncherApplication.onCreate()`) полностью событийный (без периодического
  опроса): при включённой автоматизации регистрирует source-interest
  `UniversalCanRepository.setSourceSignals("automation_drive_mode_speed", setOf(MbCanSignal.CarSpeed, MbCanSignal.CarSettingsVehicleParams))`,
  подписывается на `combine` потоков скорости
  (`carSpeedAccurate ?: carSpeed ?: UniversalCanRepository.carSpeedState`) с
  `distinctUntilChanged()` и также переоценивает текущую скорость при изменении
  порогов. При выключении отписывается, снимает интерес и вызывает `reset()`.
  Полученная скорость передаётся в `SpeedDriveModeStateMachine.evaluate()` — обёртку над
  `resolveSpeedDriveModeTarget()`: строго выше NOR-порога → NOR, строго ниже
  ECO-порога → ECO, между порогами и на самих порогах — без действия. Цель
  выдаётся только при смене полосы скорости: первое валидное значение после
  включения применяется один раз, затем — однократно при пересечении границы
  (вход в NOR-полосу сверху или в ECO-полосу снизу). Пока скорость остаётся в
  той же полосе, повторных команд нет — в том числе если режим после этого
  сменён вручную или другой автоматизацией. Невалидная скорость сохраняет
  последнюю известную полосу; при выключенной автоматизации `reset()`
  сбрасывает состояние.
  Текущий режим определяется `resolveDriveModeDisplayLabel()` по std/wet
  свойствам и типу КПП; если он уже равен целевому, команда не отправляется.
  Иначе выставляются `VEHICLE_DRIVEMODE` (NOR=0, ECO=2) и, для не-ручной КПП,
  `VEHICLE_DRIVEMODE_6DCT_WET` (NOR=2, ECO=1) — как в существующем
  `LauncherDriveModeBar`. Кулдауна повтора нет: каждая новая граница даёт
  ровно одну попытку команды.
  Проверяется `LauncherDriveModeAutomationTest` (пороги и гистерезисная зона,
  нормализация пар, значения команд, ограничение ECO/NOR, однократность
  переключения при пересечении границ и отсутствие повтора в той же полосе).
- Третья автоматизация — «Спорт по педали газа»
  (`automation_gas_pedal_sport_enabled`, по умолчанию `false`). Внутри две
  процентные настройки порога педали (`0..100%`):
  `automation_gas_pedal_sport_threshold_percent` (по умолчанию `70`, выше —
  SPORT) и `automation_gas_pedal_nor_threshold_percent` (по умолчанию `20`,
  ниже — NOR), задержка
  `automation_gas_pedal_nor_delay_seconds` (`0..10` с, по умолчанию `5` с) и
  переключатель только ECO/NOR `automation_gas_pedal_only_eco_nor` (по
  умолчанию `true`). `normalizeAutomationGasPedalThresholds()` и UI-ограничение
  аналогично скоростной автоматизации держат порог SPORT строго выше NOR:
  SPORT нельзя опустить до `nor + 1` и ниже, NOR нельзя поднять выше
  `sport - 1`. Все ключи используют общую `automationsRevisionFlow`.
  Процент педали приходит из mbCAN `MBCanVehicleGaspedStatus`
  (`getfGasPedalPosition`, `getnGasPedalPositionInvalidData == 0`, clamp
  `0..100`) через уже существующий `IMBCanVehicleGaspedStatusCallback` в
  `MbCanEngineFacade`; значение публикуется как
  `CanDataRepository.gasPedalPositionPercent`. На Android 10 VHAL-пути такого
  сигнала нет — автоматизация в этом режиме ничего не делает.
  `LauncherGasPedalSportAutomation.start()` (из `LauncherApplication.onCreate()`)
  полностью событийный (без цикла опроса): при включённой автоматизации
  регистрирует source-interest
  `UniversalCanRepository.setSourceSignals("automation_gas_pedal_sport", setOf(MbCanSignal.CarSettingsVehicleParams))`,
  подписывается на `combine` доступности mbCAN,
  `CanDataRepository.gasPedalPositionPercent` и текущего режима езды
  (`distinctUntilChanged()`), а при выключении отписывается, снимает интерес,
  отменяет таймер и сбрасывает машину состояний. При изменении входов или
  настроек вызывается `GasPedalSportStateMachine.evaluate()`: педаль строго
  выше SPORT-порога → `SPT` (std=1, 6DCT wet=0), строго ниже NOR-порога в
  течение задержки → `NOR` (std=0, wet=2) через одноразовый таймер дедлайна,
  между порогами и на самих порогах — без действия; рост педали/переход в другую
  полосу или ручной выбор режима сбрасывает ожидающий таймер. Если вручную
  выбран SPT, автоматизация его в NOR не возвращает; если SPT включила она сама,
  то понижение педали обрабатывается штатно.
  Переход в NOR — однократный триггер по отпусканию педали: он срабатывает
  только при пересечении NOR-порога сверху вниз (предыдущее значение было
  не ниже порога) и расходуется отправкой команды NOR или ручным выбором
  режима. Пока педаль остаётся ниже порога, в том числе после ручного
  возврата на ECO или смены режима скоростной автоматизацией, повторного
  переключения в NOR нет. Наблюдённый фронт отпускания сохраняется, пока
  CAN ещё не показал включённый автоматизацией SPT, чтобы не потерять
  возврат в NOR из-за задержки обновления состояния.
  Ручной выбор любого режима (`onManualDriveModeSelection()`) сбрасывает
  автоматическое владение SPT и даёт 2 с на обновление CAN-состояния; хуки
  стоят в `sendSetMbCanProperty` (шторка/быстрые кнопки), `LauncherDriveModeBar`,
  `LauncherCustomAdasPanelRenderer`, `setProp` настроек авто и в применении
  профиля, если план действий содержит смену drive mode. Переключатель
  ECO/NOR проверяет только вход в SPORT (через
  `isDriveModeSwitchAllowedByMode()`); автоматически включённый SPORT всё равно
  может вернуться в NOR по задержке. Проверяется
  `LauncherGasPedalSportAutomationTest` (вход/выход по педали, отмена
  задержки, ручной SPT, grace-период, ECO/NOR guard, нулевая задержка,
  одноразовый фронт отпускания и отсутствие повторного NOR в ECO,
  нормализация и значения команд). Переключение режима физической кнопкой вне
  лаунчера через перечисленные хуки не проходит: если такой кнопкой заново
  выбрать SPT, пока автоматизация владеет SPT, это намерение неотличимо от
  текущего состояния.
- Четвёртая автоматизация — «Автоматическое выключение парктроников при
  остановке» (`automation_parking_radar_stop_enabled`, по умолчанию `false`).
  Она не имеет дополнительных полей: карточка содержит только общий
  переключатель.  `LauncherParkingRadarStopAutomation.start()` (из
  `LauncherApplication.onCreate()`) полностью событийный (без периодического
  опроса): при включённой автоматизации регистрирует source-interest
  `UniversalCanRepository.setSourceSignals("automation_parking_radar_stop", setOf(MbCanSignal.CarSpeed, MbCanSignal.ParkingRadar))`,
  подписывается на `combine` доступности активного CAN-бэкенда (Android 9 mbCAN
  или Android 10 VHAL), скорости (`carSpeedAccurate ?: carSpeed ?: UniversalCanRepository.carSpeedState`)
  и `UniversalCanRepository.parkingRadarState` с `distinctUntilChanged()`. При
  выключении отписывается, снимает интерес и сбрасывает состояние кулдауна.
  Управление построено на событийном конечном автомате переходов
  (`ParkingRadarStopController`, `resolveParkingRadarStopAction`) с гистерезисом
  и верхней отсечкой скорости: переход в `STOPPED` фиксируется при
  `|speed| <= 0.5 км/ч` (`TURN_OFF`), переход в `MOVING` — при
  `|speed| >= 1.5 км/ч` (`TURN_ON`, только в диапазоне `<= 20.0 км/ч`, выше
  которого штатный ЭБУ парктроников игнорирует включение). В каждой новой фазе
  автоматика отправляет не более `2` попыток с кулдауном `3 с`, а если состояние
  уже подтверждено в `UniversalCanRepository.parkingRadarState` (или скорость
  превысила `20 км/ч` при движении), ретраи прекращаются до следующего
  перехода фазы. При запуске на трассовой скорости (`> 20 км/ч`) команды не
  шлются. Команда — `sendSetMbCanProperty(PARKING_RADAR_SWITCH, ...)`: значения
  `PARKING_RADAR_SWITCH_VALUE_ON = 2` и `PARKING_RADAR_SWITCH_VALUE_OFF = 1`
  (они же используются в `ToggleBinary`-политике). Сигнал
  `MbCanSignal.ParkingRadar` относится к категории `MbCanSignalCategory.SLOW`
  (обновляется по push-коллбэку и редкому фоновому опросу без 30 Гц пуллинга).
  Проверяется `LauncherParkingRadarStopAutomationTest` (пороги 0,5 / 1,5 / 20 км/ч,
  ограничение повторов на переход, старт на трассовой скорости, категория `SLOW`).
- Пятая автоматизация — «Автоматическое снижение обогревов сидений»
  (`automation_seat_heat_step_down_enabled`, по умолчанию `false`). При
  включении внутри карточки появляются три слайдера задержек (`1..30` мин, по
  умолчанию `10`): `automation_seat_heat_step_down_to_2_minutes` («Сбавить на 2
  через»), `automation_seat_heat_step_down_to_1_minutes` («Сбавить на 1 через»,
  отсчёт от сбавления на 2 мощность) и
  `automation_seat_heat_step_down_to_off_minutes` («Выключить через»). Все ключи
  обновляют общий `automationsRevisionFlow`.
  Рантайм `LauncherSeatHeatStepDownAutomation.start()` (из
  `LauncherApplication.onCreate()`) полностью событийный и не содержит цикла
  опроса: при выключенной автоматизации он не регистрирует source-interest и не
  подписывается на потоки сидений. При включении регистрирует
  `UniversalCanRepository.setSourceSignals("automation_seat_heat_step_down", ...)`
  и слушает `frontLeftSeatModeState`, `frontRightSeatModeState`,
  `rearLeftSeatModeState`, `rearRightSeatModeState` независимо по каждому
  сиденью. `SeatHeatStepDownStateMachine` запускает одноразовый таймер строго
  по переходу в `MbCanSeatModeState.Heat(3)` и далее последовательно выполняет
  `3 → 2 → 1 → Off` через `sendSetMbCanProperty(slot.propertyId, raw)` (raw
  `3`/`2`/`1`). Окно ожидания эха (5 с) не даёт запоздавшему повтору `Heat(3)`
  перезапустить цикл, а пришедшее эхо целевого уровня не отменяет таймер
  следующей ступени. Повторы одинакового состояния и `Unknown`/`Unavailable`
  игнорируются; ручное переключение на любой другой режим отменяет таймер
  сиденья (а повторное включение `Heat(3)` запускает новую последовательность).
  Отключение автоматизации снимает подписки, `setSourceSignals` и отменяет все
  активные таймеры; от гонки старых `Job` защищает счётчик `generation` на
  каждое сиденье. Проверяется `LauncherSeatHeatStepDownAutomationTest`.
- Шестая автоматизация — «Включение обогревов при старте»
  (`automation_startup_heat_enabled`, по умолчанию `false`). Внутри отдельные
  переключатели для переднего стекла (электрообогрев), обдува лобового стекла
  (`automation_startup_heat_windscreen_defrost_enabled`), зеркал и заднего стекла,
  обогрева руля (`automation_startup_heat_steering_wheel_enabled`), а также
  четырёх сидений (водительское, пассажирское, заднее левое, заднее правое).
  Ползунки температур показываются только когда включён хотя бы один элемент
  соответствующей группы: пороги наружной и внутренней температуры для сидений
  и руля (`0..20 °C`, по умолчанию `10` и `15`) и порог наружной температуры
  для стёкол и зеркал (`-10..+10 °C`, по умолчанию `3`). Учёт температуры в
  салоне для сидений и руля сделан опциональным через переключатель
  `automation_startup_heat_seat_use_inside_temp` (по умолчанию `true`); при
  выключении ползунок внутренней температуры скрывается, а группа оценивается
  сразу по наружной температуре без ожидания и учёта `insideTemperature`. Все
  ключи обновляют `automationsRevisionFlow`.
  Рантайм `LauncherStartupHeatAutomation.start()` (из
  `LauncherApplication.onCreate()`) полностью событийный: слушает
  `LauncherHomeActivityHolder.firstDrawFlow`, `CanDataRepository.engineRPM`,
  `UniversalCanRepository.engineRpmState`, `CanDataRepository.outsideTemperature`
  и `CanDataRepository.insideTemperature` только пока автоматизация включена и
  не завершила запуск для текущей сессии (`COMPLETED`). Пока активен, держит
  `UniversalCanRepository.setSourceSignals("automation_startup_heat", ...)` для
  `EngineRpm` и включённых элементов обогрева.
  `StartupHeatStateMachine` реализует оба сценария: если после полной загрузки
  лаунчера двигатель уже работает (`rpm > 100`), группы включаются сразу по
  мере прихода нужных температур; если лаунчер загрузился до старта (`rpm <=
  100`), автоматизация ждёт `rpm > 100`, выдерживает одноразовую задержку 5 с
  и затем включает элементы после получения температур. Условие строгое (`<`),
  для сидений и обогрева руля требуются наружная температура ниже порога и
  (если включён `automation_startup_heat_seat_use_inside_temp`) внутренняя
  температура ниже порога, для стёкол/зеркал — только наружная; каждая группа
  оценивается однократно за запуск. Команды: `FRONT_WINDSCREEN_HEAT_SWITCH = 2`,
  `HVAC_FAN_DIRECTION = 4` (`HVAC_FAN_DIRECTION_DEFROST`, сигнал
  `MbCanSignal.HvacDefrosterFront`), `HVAC_DEFROSTER_SWITCH = 2`,
  `STEERING_WHEEL_HEAT_SWITCH = 2`, сиденья — raw
  `4` (`Heat(3)`), если элемент ещё не включён в нужное состояние. Если
  включается несколько элементов, команды отправляются последовательно с паузой
  `1 с` (`STARTUP_HEAT_ENABLE_STAGGER_MS`, отсчитывается только от реально
  отправленных команд через `resolveStartupHeatStaggerDelayMs`). После
  завершения очереди и оценки или выключения автоматизации подписки и
  `setSourceSignals` снимаются. Проверяется `LauncherStartupHeatAutomationTest`.
- Седьмая автоматизация — «Открытие шторки при D»
  (`automation_sunshade_open_on_drive_enabled`, по умолчанию `false`). При
  включении рантайм `LauncherSunshadeOnDriveAutomation.start()` (из
  `LauncherApplication.onCreate()`) подписывается на
  `CanDataRepository.gearBoxMode`, `CanDataRepository.gearBoxCurrentGear` и
  `LauncherDevVehicleState.gearSlotOverrideFlow`, а также регистрирует
  `MbCanSignal.BodyComfort` через
  `UniversalCanRepository.setSourceSignals("automation_sunshade_on_drive", ...)`.
  `SunshadeOnDriveStateMachine` срабатывает строго на переход `P`/`R`/`N` →
  `D` (начальное значение, дубликаты `D`, `null` и `M → D` игнорируются).
  Если шторка ещё не открыта на 100% (`bodyComfortRaw.sunshade != 100`),
  отправляется `sendSetMbCanProperty(SUNSHADE_POS, BodyComfortDomain.percentToWrite(100))`
  (raw `11`). При выключении автоматизации подписки и `setSourceSignals`
  снимаются. Проверяется `LauncherSunshadeOnDriveAutomationTest`.
- Восьмая автоматизация — «Яркий экран при камерах»
  (`automation_bright_screen_on_camera_enabled`, по умолчанию `false`). При
  включении событийный рантайм `LauncherBrightScreenOnCameraAutomation.start()`
  (из `LauncherApplication.onCreate()`) вызывает
  `LauncherAvmRepository.startObserving()` и подписывается на
  `combine(LauncherAvmRepository.isAvmActive, CamdCameraRepository.isReverseCamerasOpen)`
  (`avmActive || camdReverseOpen` с `distinctUntilChanged()`). Камеры по
  повороту руля и поворотникам не влияют на `isReverseCamerasOpen` и яркость не
  меняют. При переходе `false → true` включается задняя ПТФ
  (`sendSetMbCanProperty(REAR_FOG_LIGHT, 2)`; на Android 10 VHAL значение
  переводится через `encodeVhalSetValue`), а также (если доступно
  `HeadUnitBrightnessRepository.canWrite()`) запоминается текущее состояние
  через `readAutoBrightness()` / `readBrightnessUiLevel()` (если включена
  автояркость — выключается и запоминается `Auto`; иначе запоминается ручной
  уровень `< 10`), затем выставляется максимум
  `HeadUnitBrightnessDomain.UI_MAX` (`10`) с `recordInProfile = false`. При
  переходе `true → false` или выключении автоматизации во время активной сессии
  сохранённое состояние восстанавливается (`writeAutoBrightness(true)` для `Auto`
  или `writeBrightnessUiLevel(level)` для ручного уровня, также с
  `recordInProfile = false`) и задняя ПТФ выключается
  (`sendSetMbCanProperty(REAR_FOG_LIGHT, 1)`). Перекрывающиеся сессии штатного
  360 и camd не перезаписывают снимок и не дублируют команды. Проверяется
  `LauncherBrightScreenOnCameraAutomationTest`.
- Девятая автоматизация — «Включать фильтр PM2.5 автоматически»
  (`automation_pm25_filter_enabled`, по умолчанию `false`). При включении
  раскрываются два ползунка по внутреннему датчику качества воздуха
  `CanDataRepository.insideAirQuality` (шкала `1..200`): **«Включение»**
  (`automation_pm25_filter_on_threshold`, по умолчанию `50`, выше — включить) и
  **«Выключение»** (`automation_pm25_filter_off_threshold`, по умолчанию `25`,
  ниже — выключить). `normalizeAutomationPm25FilterThresholds()` удерживает
  порог включения строго выше выключения. Событийный рантайм
  `LauncherPm25FilterAutomation.start()` (из `LauncherApplication.onCreate()`)
  при включении регистрирует source-interest `automation_pm25_filter` на
  `MbCanSignal.HvacPm25` и управляет `MbCanKnownVehiclePropertyId.HVAC_AQS`
  (`2` — включить, `1` — выключить) только при пересечении порога или смене
  настроек (зона между порогами — гистерезис). Проверяется
  `LauncherPm25FilterAutomationTest`.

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

## Локальный голосовой ассистент

- Пайплайн: `Silero VAD` + `GigaAM-v4 CTC int8` (`sherpa-onnx:2.0.1`) →
  быстрый детерминированный роутер `AssistantFastPathRouter` → дообученная
  `Qwen3-0.6B-Dashing Q4_K_M` (`net.ladenthin:llama-android:6.0.0`, prebuilt
  `llama.cpp` server-core AAR для `arm64-v8a` с `minSdk = 28`, модульными
  CPU-бэкендами `armv8.0`–`armv9` включая `armv8.2` `dotprod` для
  SM6150/`arm64-v8a`, без NDK/CMake на хосте; все нативные `.so` библиотеки
  `llama-android` и `sherpa-onnx`/`libonnxruntime.so` исключены из базового APK
  в `launcher/build.gradle.kts` и докачиваются отдельным архивом
  `assistant_libs_arm64.zip` ~22 МиБ, собираемым
  `tools/build_assistant_libs_bundle.py`). Пайплайн дообучения находится в
  `tools/voice_sft/`.
- Пакет `vad.dashing.tbox.assistant`:
  - `AssistantNativeLoader` — распаковка `assistant_libs_arm64.zip` в
    `filesDir/assistant_libs/arm64-v8a` с проверкой `manifest.json`
    (`bundleId == BuildConfig.ASSISTANT_LIBS_BUNDLE_ID`), размеров, SHA-256 и
    защитой от Zip Slip; переводит файлы в read-only (`0444`). Для `llama.cpp`
    предзагружает зависимости (`libggml-base`, `libggml`, `libllama`,
    `libmtmd`) через `System.load`, задаёт `net.ladenthin.llama.lib.path` и
    выбирает совместимый CPU-бэкенд `libggml-cpu-android_*.so` по пересечению
    `Features` из `/proc/cpuinfo` (fallback — `armv8.0_1.so`), передавая полный
    путь через `Os.setenv("GGML_BACKEND_PATH", ...)` для
    `ggml_backend_load_all()` (поскольку `libjllama.so` в `JNI_OnLoad` ищет
    бэкенды только по bare soname в `nativeLibraryDir` APK).
    Для `sherpa-onnx` задача `patchSherpaOnnxJar` в `launcher/build.gradle.kts`
    через ASM перенаправляет все вызовы `System.loadLibrary("sherpa-onnx-jni")`
    в `AssistantNativeLoader.loadSherpaLibrary`.
  - `AssistantConfig` — хранение URL папки Облака Mail.ru, автовыгрузки, пути к
    файлам моделей (`filesDir/assistant_models`), параметров LLM (`threads=2`,
    `threadsBatch=4`, `ctx=1024`, `batch=256`, `ubatch=256`,
    `maxOutputTokens=96`, `tMaxPredictMs=15000`, `minFreeSpace=1000 МБ`) и
    спецификаций 5 файлов: `assistant_libs_arm64.zip` (~22 МиБ),
    `silero_vad.onnx`, `model.int8.onnx`, `tokens.txt`,
    `Qwen3-0.6B-Dashing-Q4_K_M.gguf` (~379 МБ).
  - `AssistantModelStore` — загрузка недостающих файлов через существующий
    `YandexDiskClient` (поддерживает публичные ссылки Облака Mail.ru), проверка
    свободного места, прогресс, отмена и удаление (для `NATIVE_LIBS` после
    установки временный архив удаляется).
  - `AssistantAudioEngine` — запись 16 кГц через `AudioRecord`, `Silero VAD` и
    оффлайн-распознавание `GigaAM-v4` (greedy CTC). Вместо
    `AudioManager.requestAudioFocus(...)` (который на ГУ ставит музыку на паузу
    и игнорируется навигацией) на время слушания вызывается
    `AssistantAudioDucker`: он напрямую приглушает громкость медиа (включая
    CAN-громкость штатного радио на A9 через
    `MbCanKnownAudioPropertyId.VOLUME`, с сохранением минимума `1`), навигации
    (включая подсказки Яндекс Навигатора через `STREAM_NAVIGATION` на A9 /
    поток 7 на A10) и системных оповещений (`NOTIFICATION`, `SYSTEM`, `ALARM`,
    `RING`, с `minWhenAudible = 0`), не трогая `STREAM_VOICE_CALL` и поток
    ассистента (`9`), и восстанавливает сохранённые уровни в `finally`. Открытие микрофона выполняет
    проверку `STATE_INITIALIZED` и `RECORDSTATE_RECORDING` с fallback по
    источникам (`VOICE_RECOGNITION` → `VOICE_COMMUNICATION` → `MIC` → `DEFAULT`,
    до 3 попыток с паузой 80 мс) и безопасно подключает доступные системные
    эффекты `NoiseSuppressor` / `AcousticEchoCanceler` / `AutomaticGainControl`
    (API 28+). Для `Silero VAD` (`minSpeechDuration = 0.15 с`, порог по
    умолчанию `0.35`) входной поток предварительно проходит через программный
    high-pass фильтр `VadHighPassFilter` (Butterworth 2-го порядка, 300 Гц), а в
    `GigaAM-v4` передаётся соответствующий нефильтрованный PCM-фрагмент
    (`extractRawSegmentOrFallback`) вместе с pre-roll до 300 мс
    (`prependPreRollSamples`). Приглушение и старт `AudioRecord` выполняются ДО
    проигрывания сигнала активации (`onRecorderReady` →
    `AssistantSoundPlayer.playActivate`, защитное окно
    `ACTIVATE_PLAYBACK_GUARD_MS = 420 мс`); в лог `Capture done` записываются
    `preRoll`, `postCue`, `source`, `recState`, `minRms`/`avgRms`/`maxRms`,
    `zeroChunks`, `speechDetected`, `vadThresh`, `ns`/`aec`/`agc` и `readErr`.
  - `AssistantFastPathRouter` — нулевая задержка для однозначных частых команд
    (окна/люк/шторка, громкость/медиа включая «включи/выключи музыку», камеры
    360, подогревы/вентиляция, базовый климат, багажник/зеркала, дисплей, режим
    движения, подтверждённый `open_app` и базовый smalltalk `reply_only`:
    приветствия, «как дела», «кто ты», «что ты умеешь», «спасибо», «отмена» и т.
    п., включая фразы со знаком `?`). Поддерживаются составные команды через
    `и`, `а также`, `затем`, `потом` и запятые (`routeAll` /
    `splitAndExpandCompoundClauses`, до 4 клауз с наследованием глагола и
    существительного окна/сиденья; комбинированный обдув «лицо и ноги» не
    делится). В `AssistantOrchestrator` составные фразы, частично совпавшие с
    FastPath, выполняются последовательно (FastPath + Qwen3 только для
    нераспознанной части, пауза 300 мс между вызовами — общая константа
    `AssistantTools.SEQUENTIAL_CAN_DELAY_MS`); общие вопросы и
    свободные фразы уходят в Qwen3. В `AssistantOrchestrator.runTextCommand`
    роутер проверяется ещё до загрузки моделей.
  - `AssistantLlmEngine` — обёртка над `net.ladenthin.llama.LlamaModel`
    (`LoadMode.MMAP`, `offline=true`, `fit=false`, `cacheRamMib=0`,
    `clearIdle=false`, `cache_prompt=true` на слоте
    0, `setThreads(2)` / `setThreadsBatch(4)` для SM6150 `6×little + 2×big` и
    корректной буферизацией многобайтового UTF-8 для кириллицы), логирует
    `nativeHeap` до/после загрузки (как и `AssistantAudioEngine` и
    `AssistantTtsEngine`), короткий
    `SYSTEM_PROMPT` 1:1 с `tools/voice_sft` (`data/system_prompt.txt`, 254
    символа), прогрев постоянного system-префикса в KV-кэше при `load()`
    (`nPredict=0`), stateless single-turn инференс (без `vehicleStateSnapshot` и
    накопления прошлых ответов, чтобы не ломать KV-кэш и не отравлять следующие
    команды неудачным JSON), `Qwen3NoThinkChatTemplate` (отключает reasoning
    `<think>`), каноническая GBNF-грамматика `TOOL_CALL_GBNF`, кооперативная
    отмена через `CancellationToken`, проброс диагностики `llama.cpp`
    (`setLogVerbosity(4)`) и буферизация стартовых строк (`load_backend`,
    `system_info`, `cpu_type`, `dotprod`) с однократным воспроизведением при
    включённой записи `DclLogRecorder`.
  - `AssistantTools` — 12 сгруппированных инструментов (`set_climate`,
    `set_heating`, `set_drive_mode`, `set_adas`, `set_body`, `set_audio`,
    `set_display`, `open_camera`, `open_app`, `navigate_to`, `call_contact`,
    `delegate_to_cloud` + `reply_only`), управление окнами
    (`window_fl`/`window_fr`/`window_rl`/`window_rr`/`windows`/`windows_front`/`windows_rear`),
    люком (`sunroof`) и шторкой (`sunshade`) для режимов `Android9MbCan` и
    `Android10Vhal`, безопасный fallback `seat="fl"` при подогреве/вентиляции
    без указания сиденья, формирование короткого русского ответа на стороне
    Kotlin при пустом `"reply":""` (SFT-модель возвращает пустой `reply` для
    вызовов инструментов, ускоряя генерацию), нормализованный/алиасный поиск
    приложений `AssistantAppMatcher` (пунктуация, `ё` → `е`, токены, алиасы
    вроде `ru.yandex.yandexnavi` для «Яндекс.Навигатор»), компактный снимок
    состояния авто (только для облачного фоллбэка) и проверки безопасности
    (ограничение температуры/скорости для багажника и режима мойки).
    Медиакоманды `pause`/`play`/`next`/`prev` используют явные
    `SharedMediaControlService.pauseActive`/`resumeActive`/`skipToNextActive`/`skipToPreviousActive`
    с привязкой к последнему поставленному на паузу/игравшему плееру (приоритет
    `selectPreferredMediaPackageForResume`, чтобы «включи музыку» не запускало
    Bluetooth вместо поставленной на паузу Яндекс Музыки) и логированием целевого
    пакета. Групповые CAN-команды внутри одного вызова (все 4 окна
    `WINDOW_FL/FR/RL/RR_POS`, передние/задние окна, несколько сидений,
    `set_drive_mode`, несколько полей `set_climate`) отправляются последовательно
    через `CanCommandPacer` с задержкой `300 мс`
    (`SEQUENTIAL_CAN_DELAY_MS`).
    Расширенное покрытие команд внутри существующих 13 инструментов (с сохранением
    `SYSTEM_PROMPT`/`TOOL_CALL_GBNF` для `Qwen3-0.6B-Dashing-Q4_K_M.gguf`):
    климат (`ac_max`, `custom_mode`, `auto_ventilation`, `aqs`/`anion`,
    `first_blowing`, `bt_reduce_fan`), кузов/свет/замки/дворники
    (`light_control` 135: 1=auto/2=park/3=low/4=off, `low_beam_height`,
    `follow_me_home`, `turn_flashes`, `door_autounlock` с инверсией 1=on/2=off,
    `unlock_mode`, `lock_feedback`, `wiper_maintenance`, `wiper_sensitivity`,
    `rear_wiper`, `mirror_autofold`), HUD/ICM и дисплей (`auto_brightness`,
    `theme=auto`, `hud_*`, `icm_*`), ADAS (`ngp`, `aeb`, `distance_warning`,
    `fcw_sensitivity` через `CarSettingsAdasDomain`, `ldw_sensitivity`,
    `cruise`/`acc` и `smart_cruise`/`smart_acc` через
    `LauncherCruisePresetController.launchEngageCruiseOrNgp` /
    `launchSmartCruiseWithSpeedLimit` с идемпотентным включением NGP при
    доступности и отложенной на `2 с` установкой скорости по знаку +
    превышению),
    руль (`eps_mode`, `steering_mode`), аудио/радио (`action=like` через
    `SharedMediaControlService.toggleLikeActive`, `headrest`, `eq_mode`/полосы/
    `balance`/`fader`/`volume_speed`/`key_tone`/`radar_volume` через
    `UniversalCanRepository.execute(MbCanCommand.SetAudioProperty(...))`,
    `radio_band`), `camd` (`close_all`, `rec_on`/`rec_off`/`rec_sos`,
    `avm_hold`/`avm_release`). Исправлены маппинги `front_defrost` (40 вместо 41),
    `mirrors` (1=fold, 2=unfold), `las_mode` (1=LDW, 2=LKA, 3=OFF) и добавлен
    сброс импульса багажника `VEHICLE_PLG_CONTROL` (1 → 0 через 300 мс).
    Добавлен 14-й инструмент `get_status` (обновлены `ALLOWED_TOOLS`,
    `SYSTEM_PROMPT` и `TOOL_CALL_GBNF`) для чтения датчиков `CanDataRepository`
    и активных предупреждений `LauncherVehicleAlertsRepository`: `summary`
    (включая фразы «как дела?», «как у нас дела?», «как дела у машины?»),
    `alerts`, `outside_temp`, `inside_temp`, `engine_temp`, `gearbox_temp`,
    `temperatures`, `tire_pressure`, `tire_temp`, `tires`, `fuel`, `range`,
    `consumption`, `current_consumption`, `trip_consumption`,
    `overall_consumption`, `battery`, `odometer`, `total_stats`,
    `maintenance`, `air_quality`, `trip_time`, `trip`.
    В `get_status` разделены данные текущей поездки и общие счётчики за всё
    время: текущая поездка берётся из `TbmRepository.activeTrip*` или
    размещённого виджета «Отчёт по поездке»
    (`TripReportWidgetsRepository.preferredReportSnapshot`, с приоритетом
    `END_OF_DAY` → `MANUAL` → `END_OF_MONTH`, fallback —
    `CanDataRepository.tripReportData`; время поездки — `activeTripDurationSeconds`,
    иначе `movingDurationSeconds` / `engineRunningDurationSeconds` /
    `totalDurationSeconds`), текущий расход — напрямую из
    `CanDataRepository.currentFuelConsumption` (как `instant_fuel` в статус-баре),
    а общие данные за всё время — из `CanDataRepository.odometer`,
    `CanDataRepository.averageFuelConsumption` (как `avg_fuel` в статус-баре) и
    `TbmRepository.motorHours`.
    `AssistantFastPathRouter.routeStatusQuery` обрабатывает запросы (в том числе
    со знаком `?`) до LLM, различая текущий расход, расход/время/пробег за
    текущую поездку и общие данные за всё время; `AssistantStatusOverlayWindow` и
    `AssistantOrchestrator` поддерживают многострочную сводку (до 12 строк,
    автоскрытие `12 с`).
    Неизвестные метрики `get_status` (которые Qwen3-0.6B может вернуть на
    общие вопросы) больше не подменяются сводкой авто — они делегируются в
    `DeepSeekCloudFallback` (кроме `city`/`location` и `weather`/`forecast`,
    которые обрабатываются напрямую).
  - `AssistantLocationWeatherProvider` — определение города по GPS автомобиля
    (`resolveLastKnownGpsCoordinates` без подстановки координат Москвы по
    умолчанию; `Geocoder` с fallback на OpenStreetMap Nominatim для ГУ без
    Google Play Services) и live-погода через Open-Meteo (без API-ключа, с
    кэшированием и fallback на `CanDataRepository.outsideTemperature`).
    `AssistantFastPathRouter` маршрутизирует вопросы о городе и погоде (кроме
    «погода за бортом», остающейся датчиком авто) напрямую, а явные общие
    вопросы не про автомобиль — сразу в `delegate_to_cloud`.
    `AssistantOrchestrator.resolveCloudDelegation` обогащает контекст DeepSeek
    текущей датой/временем, городом и погодой.
  - `AssistantCloudFallback` — интерфейс и заглушка
    `UnconfiguredAssistantCloudFallback`; по умолчанию в `AssistantOrchestrator`
    лениво подключается `DeepSeekCloudFallback` (`deepseek-chat`, OpenAI-совместимый
    endpoint через `SharedHttpClient`).
  - `AssistantCloudKeys` — приоритетное использование вручную введённых ключей
    пользователя (поля в настройках ассистента с кнопкой вставки из буфера слева)
    и загрузка тестовых API-ключей (1-я строка DeepSeek, 2-я строка Yandex
    SpeechKit) из `keys.txt` в публичной папке Облака Mail.ru как запасного
    варианта; приватное кэширование в `tbox_assistant_cloud_keys` (исключено из
    резервных копий `LauncherBackupManager`, значения ключей не логируются).
  - `AssistantOrchestrator`, `AssistantStatusOverlayWindow` (увеличенная в 2×
    плашка статуса в верхней части экрана по центру, на `16dp` ниже нижней
    границы статус-бара через `LauncherEmbeddedBoundsState.topHeaderBottomPx` с
    fallback на `LauncherAppConfigStore.topBarHeightDp`; матовый frosted-glass
    фон через `drawFloatingFrostedGlassBackground` с учётом
    `LauncherThemeState.darkTheme`, `LauncherColors.LeftPanelBg` и системной
    прозрачности панелей `LauncherAppConfigStore.floatingUiPanelTransparency`,
    анимированная обводка `SweepGradient` в системных цветах
    бирюзовый/синий/зелёный на `LauncherSynced30FpsClock`; бабл не скрывается,
    пока активна озвучка ответа `AssistantTtsEngine.isAssistantSpeechActive()`,
    плюс пауза `1.2 с` после окончания речи; нажатие на бабл вне режима обучения
    закрывает его и останавливает озвучку через `AssistantOrchestrator.cancel()`) и
    `AssistantPermissionActivity` (запрос `RECORD_AUDIO` из overlay/дока).
- UI:
  - Категория **«Ассистент»** (`NEW_SETTINGS_CATEGORY_ASSISTANT_ID = "assistant"`)
    в `LauncherNewSettingsScreen` / `LauncherNewSettingsAssistantSection`. Под
    кнопкой активации расположены выключатели «Автоматически загружать ассистент
    в оперативную память при старте системы»
    (`assistant_auto_load_on_startup_enabled` в `AssistantConfig`, по умолчанию
    `false`; при включении `LauncherHomeActivity` после готовности рабочего
    стола вызывает `AssistantOrchestrator.scheduleStartupAutoLoadIfEnabled`,
    модульно загружает в ОЗУ только базовый контур VAD + STT с задержкой `2 с`
    и показывает в бабле «Голосовой ассистент готов к работе». Тот же модульный
    порядок действует и при выключенной автозагрузке: при первом голосовом
    вызове загружаются только VAD + STT, а для текстовых команд локальные модели
    заранее не грузятся. Запросы вне fast-path и обученных команд сначала
    роутятся через `DeepSeekCloudFallback.routeToolCall` (`response_format = json_object`,
    валидация `AssistantToolParser.parse`, короткие таймауты `4/10/6 с`);
    локальная LLM (`Qwen3`) не грузится, пока DeepSeek доступен, и подгружается
    только при его недоступности (нет сети, ключа, таймаут, ошибка HTTP или
    невалидный JSON). Локальный TTS остаётся ленивым и не загружается/выгружается
    при восстановлении Yandex SpeechKit) и «Вызов ассистента кнопкой на руле»
    (`assistant_wheel_button_enabled` в `AssistantConfig`, по умолчанию `false`):
    при включении `BackgroundService` обрабатывает нажатие правой нижней кнопки
    руля A9 mbCAN (`HARDKEY_WHEEL_RIGHT_BTN_BOTTOM = 582`,
    `WHEEL_RIGHT_BTN_BOTTOM`, `keyStatus = 0`, debounce `120 мс`) и вызывает
    `AssistantOrchestrator.toggleListening` на главном потоке.
  - Команды «Посмотри вперёд/назад/влево/вправо <вопрос>» (и EN `look front/back/left/right ...`)
    перехватываются в `AssistantFastPathRouter.routeLookCamera` (и описаны в
    `DeepSeekCloudFallback.buildToolRouteSystemPrompt` через `open_camera` с
    `action="snap"`, `direction`, `question`, без изменения `ALLOWED_TOOLS`),
    делают снимок через `CamdCameraRepository.captureDirectionSnapshot`,
    сохраняют полученный JPEG в `Download/DCLPhoto`
    (`dcl_<direction>_yyyyMMdd_HHmmss.jpg`, через `MediaStore.Downloads` на
    API 29+ с fallback и прямую запись на API 28), сразу
    показывают миниатюру полученного фото в бабле `AssistantStatusOverlayWindow`
    (`AssistantUiState.previewImage`) и отправляют JPEG с вопросом в
    `DeepSeekCloudFallback.analyzeImage` (модель `deepseek-flash`,
    `image_url` data URL). Ответ выводится рядом с миниатюрой и озвучивается;
    при ошибке анализа миниатюра сохраняется в бабле.
  - Из бабла `AssistantStatusOverlayWindow` и карточки статуса в настройках
    убрана нижняя строка с технической информацией (`tool`, `STT ms`, `LLM ms`;
    в логах `DclLogRecorder` она сохраняется).
  - Кнопка активации `"assistant"` в `ALL_CLIMATE_DOCK_BUTTONS`
    (`LauncherBottomBar.kt`).
- Разрешение `android.permission.RECORD_AUDIO` добавлено в `AndroidManifest.xml`
  и запрашивается лениво из настроек ассистента или при нажатии кнопки в доке
  (без принудительного показа в стартовом диалоге прав).
- В `proguard-rules.pro` сохранены правила `-keep` для
  `com.k2fsa.sherpa.onnx.**` и
  `AssistantNativeLoader.loadSherpaLibrary(String)`; для
  `net.ladenthin:llama-android` используются встроенные consumer-правила
  R8/ProGuard из самого AAR.
- **Опциональная офлайн-озвучка ответов (TTS)**:
  - В разделе настроек **«Ассистент»** вкладки разделены на **«Локальный»** (`general`),
    **«Онлайн»** (`online`), **«Уведомления»** (`notifications`) и **«Обучение»** (`training`).
    Во вкладке **«Локальный»** находится карточка **«Озвучка ответов (TTS)»** с общим
    выключателем **«Озвучивать ответы»** (`assistant_tts_enabled`, по умолчанию `false`),
    настройкой озвучки входящих звонков и сворачиваемым блоком выбора локальной модели/голосов `Supertonic 3`.
    Блок **«Файлы моделей»** также свёрнут по умолчанию и отображает статус загрузки в заголовке.
    Во вкладку **«Онлайн»** вынесены переключатель **«Yandex SpeechKit (онлайн)»**
    (`assistant_yandex_tts_enabled`, по умолчанию `false`), список голосов Yandex SpeechKit,
    статус/обновление ключей, поля ручного ввода API-ключей DeepSeek и Yandex и баннер
    состояния облачной модели DeepSeek.
    Во вкладке **«Уведомления»** добавлен глобальный переключатель **«Озвучивать уведомления системы»**
    (`assistant_system_notifications_enabled`, по умолчанию `false`), при включении которого
    появляется список групп уведомлений; первая группа — **«Системные предупреждения»**
    (`assistant_system_warnings_notify_enabled`, по умолчанию `false`).
    Второй группой добавлен пункт **«Озвучивать ограничения скорости»**
    (`assistant_speed_limit_notify_enabled`, по умолчанию `false`) с раскрывающимися
    подпунктами **«При смене ограничения»** (`assistant_speed_limit_notify_on_change`,
    по умолчанию `true`), **«При превышении»** (`assistant_speed_limit_notify_on_exceed`,
    по умолчанию `true`) и ползунком оффсета превышения скорости `0–30 км/ч`
    (`assistant_speed_limit_exceed_offset_kmh`, по умолчанию `20`).
    `AssistantSystemAlertsCoordinator` (запускается в `BackgroundService`) отслеживает те же
    источники предупреждений и ошибок, что и меню `LauncherVehicleStatusDialog`
    (исключая `isBodyOpenAlert`, с дедупликацией общих и поколёсных алертов шин); непристёгнутые
    ремни безопасности озвучиваются только при переходе автомобиля к движению (`>= 2.0 км/ч`)
    и сбрасываются после остановки (`<= 0.5 км/ч`).
    Для ограничений скорости (`SpeedLimitAnnouncementTracker`) источник берётся из виджета
    навигатора (`YandexNavRepository.state` при открытом окне `YandexNavWindowTracker`) или
    с камер автомобиля (`LauncherAdasRepository.state`: `speedLimitKmh` / `tsr.speedLimitKmh`).
    Смена ограничения озвучивается только если предыдущее ограничение существовало и отличалось
    от текущего (краткие `null`-пропуски не сбрасывают предыдущее значение), а превышение —
    при `speed > limit + offset` с гистерезисом `2 км/ч` и cooldown `30 с`.
    При всех уведомлениях (системных предупреждениях и ограничениях скорости)
    также показывается бабл `AssistantStatusOverlayWindow.showExternal`
    (автоскрытие `5 с`): при уровне `ERROR` (`LauncherAlertSeverity.Critical` и
    превышение скорости) фон бабла красный (`#DC2626`, белый текст), при `WARNING`
    (`LauncherAlertSeverity.Warning`) — жёлтый (`#EAB308`, тёмный текст), при смене
    знака без превышения — обычный фон темы; для ограничений скорости слева
    выводится знак из зоны ADAS (`drawSpeedLimitSign` из `LauncherVirtualRoad.kt`).
    Также добавлен пункт **«Забытый телефон на зарядке»**
    (`assistant_forgotten_phone_enabled`, по умолчанию `false`): при включении
    `AssistantSystemAlertsCoordinator.syncWpcSubscription` подписывается на
    `MbCanSignal.WirelessChargingStatus` (`eMBCAN_WPC_STATUS`, доступно только на
    Android 9 MbCan), а при остановке двигателя (`onEngineStopped`) проверяет
    `isPhoneOnWirelessCharger(UniversalCanRepository.wpcStatus.value)`
    (`isWirelessChargingActive` или `phoneDetectionStatus > 0`). Если телефон
    лежит на зарядке, напоминание «Не забудьте телефон на зарядке» показывается в
    бабле (`WARNING`) и озвучивается **строго перед** сводкой поездки (в едином
    сообщении, если включены оба пункта, либо отдельно — с cooldown `10 с`, даже
    если сводка выключена или поездка без дистанции/времени).
    Третьей группой добавлен пункт **«Сводка в конце поездки»**
    (`assistant_trip_end_summary_enabled`, по умолчанию `false`): при переходе
    двигателя в остановленное состояние (`CanDataRepository.updateEngineRPM` →
    `AssistantSystemAlertsCoordinator.onEngineStopped`) с cooldown `10 с`
    показывается многострочный бабл (`12 с`) и озвучивается краткая сводка из
    единого источника без смешивания с виджетами дня/месяца: при наличии данных
    активной поездки `TbmRepository.activeTrip*` расстояние, время, средний расход
    (`activeTripAvgFuelL100km`, fallback на `CanDataRepository.averageFuelConsumption`),
    литры/стоимость (`fuelPriceRub`) и средняя скорость берутся/считаются из TBM;
    иначе — целиком из `CanDataRepository.tripReportData`. В сводку входят:
    расстояние, израсходованное топливо и его стоимость (`fuelPriceRub`), время,
    средняя скорость, температура на улице и пожелание по времени суток (`6..11`
    утро, `12..17` день, `18..22` вечер, `23..5` ночь).
    Когда онлайн-режим включён
    и есть интернет, `AssistantTtsEngine` синтезирует речь через
    `YandexSpeechKitTtsClient` (REST API v1, `lpcm` 16 кГц, очистка markdown), а при
    отсутствии сети или ошибке автоматически переключается на локальный TTS.
  - В `AssistantTtsModel` используется `Supertonic 3 (mobile)` (`tts_supertonic3_mobile.zip`,
    ~127 МиБ, 24 кГц, 10 голосов `F1–F5` / `M1–M5`). Модель не входит в
    `AssistantConfig.REQUIRED_MODELS`, скачивается опционально из той же публичной папки
    Облака Mail.ru и работает через уже встроенный API `sherpa-onnx`
    (`OfflineTtsSupertonicModelConfig`). Ранее сохранённое значение `teratts_v2` через
    `AssistantTtsModel.fromId(...)` автоматически сбрасывается на `SUPERTONIC_3`.
  - `AssistantTtsStore` — безопасная распаковка zip (защита от Zip-Slip, снятие одной
    корневой папки-обёртки, проверка `requiredFiles`), `AssistantTtsEngine` — ленивая
    загрузка бэкенда с выгрузкой по требованию и предпрослушиванием любого голоса
    кнопкой Play/Stop, `AssistantTtsPlayer` — вывод PCM через `AudioTrack` с
    `USAGE_ASSISTANT` / `CONTENT_TYPE_SPEECH` (не приглушается `AssistantAudioDucker`,
    при этом музыка и навигация приглушаются на время озвучки ответа).
  - `AssistantSpeechNormalizer` — нормализатор речи перед синтезом: расшифровывает все
    системные единицы измерения RU/EN со склонением по числительному (`км/ч`, `л/100 км`,
    `°C`/`°F`/`°`, `бар`/`кПа`/`МПа`/`psi`, `об/мин`/`rpm`, `км`/`м`/`см`/`мм`,
    `ч`/`мин`/`сек`/`с`/`мс`, `В`/`А`/`Вт`/`кВт`/`кВт·ч`/`А·ч`, `Гц`/`кГц`/`МГц`/`дБ`,
    `л`/`мл`/`кг`/`г`, `%`, `руб.`/`₽`, `КБ`/`МБ`/`ГБ`/`Б`, `FPS`) и автомобильные
    сокращения из ответов (`ПЛ`/`ПП`/`ЗЛ`/`ЗП`/`ЗЦ`, `АКБ`, `КПП`, `ТО`, `Темп.`,
    `двиг.`, `ср.`, `вкл`/`выкл`, `PM2.5`, пары давления/температуры шин `2.3/25°`),
    не меняя компактный текст в UI-бабле.
  - `AssistantOrchestrator` останавливает TTS перед началом записи с микрофона и при отмене,
    озвучивает финальные ответы при включённом `ttsEnabled`, ждёт завершения озвучки перед
    автовыгрузкой моделей и освобождает TTS в `unloadModels()`. При включённой автовыгрузке
    (`autoUnload`) модели выгружаются после голосовой сессии, `runTextCommand`,
    `queryLlmExternally` (если LLM была загружена этим вызовом), входящего звонка
    (VAD/STT и TTS при незагруженной LLM) и по завершении воспроизведения в
    `AssistantTtsEngine`. Кроме того, `LauncherHomeActivity.onTrimMemory` передаёт уровень в
    `AssistantOrchestrator.onTrimMemory`, который выгружает все загруженные модели при
    критической нехватке памяти (`TRIM_MEMORY_RUNNING_CRITICAL`, `TRIM_MEMORY_MODERATE`,
    `TRIM_MEMORY_COMPLETE`), если ассистент не занят.
  - Для входящего звонка (`announceIncomingCallAndListen` + `IncomingCallCoordinator`)
    поддерживаются оба ответа — «Да» (`answerCall`) и «Нет» (`rejectCall`), а список фраз
    отклонения в `CallerIdResolver` расширен разговорными вариантами. VAD/STT загружается
    параллельно с озвучкой вопроса, `AssistantAudioDucker` удерживается непрерывно до конца
    прослушивания, для коротких односложных ответов снижен порог `minUtteranceSamples`
    (`SHORT_REPLY_MIN_UTTERANCE_SAMPLES = 0.125 s`) и предусмотрена повторная попытка в окне
    10 с; результат захвата, транскрипт, классификация и итог `answerCall`/`rejectCall`
    логируются в `DclLogRecorder`. При включённом Yandex TTS локальная TTS-модель больше не
    требуется для запуска озвучки входящего звонка.

## Задний ход на МКПП и экспериментальный индикатор передачи в статус-баре

- `vad.dashing.tbox.mbcan.VehicleGearDomain` реализует декодирование PRND-битовой маски
  (`1 -> N`, `2 -> R`, `4 -> P`, `8 -> D`), `reverseGearSwitch` с обратной полярностью
  между A9 mbCAN (`0, 2 -> true`, `1 -> false`) и A10 VHAL `289412135` (`1, 2 -> true`,
  `0 -> false`), и приоритетную схему `isReverseEngaged(...)`:
  1. HU PRND == `"R"` → `true`;
  2. HU PRND известен и не `"R"` → `false` (переключатель и TBox игнорируются);
  3. HU PRND отсутствует → `reverseGearSwitch == true`;
  4. иначе TBox PRND == `"R"`.
- Сырые значения при изменении пишутся в `DiagFileLog` с тегом `GearRaw`:
  - A9 mbCAN: `MBCanVehicleBcmStatus.getReverseGearSwitch()` (`bcm_cb`/`poll`) и
    `MBCanVehicleSpeed.getGear()`/`getGearValidSts()` (type `20`, fallback `1`; `vehicle_cb`/`poll`).
  - A10 VHAL: `289412135` (`R_0400_CEM_2_ReverseGearSwitch`), `289408000` (`GEAR_SELECTION`)
    и `289408001` (`CURRENT_GEAR`) при push-обновлениях и опросе из `LauncherVehicleBodyRepository`.
- Единые `StateFlow` опубликованы в `UniversalCanRepository`: `huGearModeState`,
  `huGearRawState`, `reverseGearSwitchState`, `reverseGearSwitchRawState`.
- `resolveActiveGearSlot(...)` использует `VehicleGearDomain.isReverseEngaged(...)` **только**
  при `isManualGearbox == true` (`GearboxType.MANUAL`), не меняя поведение для `DCT_6`/`DCT_7`.
- В пикер и рендер верхнего статус-бара добавлен экспериментальный индикатор `manual_gear`
  (виден только при выбранной МКПП): показывает `R` (выделен красным) при активном заднем ходе,
  HU PRND при его наличии или `—`. По нажатию выводится диагностический Toast с сырыми значениями.



