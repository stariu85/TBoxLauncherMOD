# Состояние и требования к `wm.*` командам в `vad.dashing.rootsvc` (ветка `preRelease`)

Документ описывает фактический статус команд `wm.*` в репозитории `TBox` (ветка `preRelease`, `rootsvc` `1.1.2`) и контракт клиента DCL (`ras.dashing.tbox.launcher`) в [`RootSvcProtocol.java`](../launcher/src/main/java/vad/dashing/rootsvc/client/RootSvcProtocol.java) и [`RootSvcWmBridge.kt`](../launcher/src/main/java/vad/dashing/tbox/ui/launcher/RootSvcWmBridge.kt).

---

## 1. Что уже реализовано в `TBox/preRelease/rootsvc` (`1.1.2`)

По исходникам `rootsvc/daemon/src/vad/dashing/rootsvc/daemon/`:
- [`RootSvcProtocol.java`](https://github.com/volgunov-ad/TBox/blob/preRelease/shared/rootsvc/java/vad/dashing/rootsvc/client/RootSvcProtocol.java) уже содержит константы `CMD_WM_LIST` (`"wm.list"`), `CMD_WM_DISMISS` (`"wm.dismiss"`), `CMD_WM_MOVE_TO_BACK` (`"wm.move_to_back"`), `CMD_WM_FORCE_STOP` (`"wm.force_stop"`), а также `wm.resize`, `wm.minimize`, `wm.set_windowing_mode`, `wm.restore_freeform` и `vd.*`.
- [`WmCommands.java`](https://github.com/volgunov-ad/TBox/blob/preRelease/rootsvc/daemon/src/vad/dashing/rootsvc/daemon/WmCommands.java) и [`DclwmSessionHost.java`](https://github.com/volgunov-ad/TBox/blob/preRelease/rootsvc/daemon/src/vad/dashing/rootsvc/daemon/DclwmSessionHost.java) уже обрабатывают все четыре команды поверх `DclwmSessionHost` / `Session`:
  - `wm.list` — возвращает `tasks[]` через `DclwmSessionHost.get().listTasks()` (поля: `id`, `stack`, `pkg`, `activity`, `mode`, `left`, `top`, `right`, `bottom`, `stackLeft`, `stackTop`, `stackRight`, `stackBottom`, `visible`, `displayId`).
  - `wm.dismiss` — принимает `{"taskId": <int>}` и транслирует в `Session.handle("DISMISS <taskId>", ...)`.
  - `wm.move_to_back` — принимает `{"taskId": <int>}` (или пустые args) и транслирует в `Session.handle("MOVE_TASK_TO_BACK ...", ...)`.
  - `wm.force_stop` — принимает `{"packageName": "<pkg>"}` и транслирует в `Session.handle("FORCE_STOP <pkg>", ...)`.
- [`SessionJsonBridge.java`](https://github.com/volgunov-ad/TBox/blob/preRelease/rootsvc/daemon/src/vad/dashing/rootsvc/daemon/SessionJsonBridge.java) маппит ответы `Session`: `ERR forbidden` → `forbidden`, `ERR launcher` → `forbidden` с `msg: "launcher"`, `ERR bad_args`/`ERR unknown` → `bad_args`, `ERR not_found` → `not_found`, прочие `ERR ...` → `failed`.

### Что уже включено в профиль `DCL_CAPS` (`ras.dashing.tbox.launcher`)

В [`Allowlist.java`](https://github.com/volgunov-ad/TBox/blob/preRelease/shared/rootsvc/java/vad/dashing/rootsvc/client/Allowlist.java) профиль `DCL_CAPS` для `ras.dashing.tbox.launcher` **уже содержит**:
- `wm.list`
- `wm.dismiss`
- `wm.move_to_back`
- `wm.force_stop` (с `rootsvc` `1.1.2`)
- `wm.resize`, `wm.minimize`, `wm.set_windowing_mode`, `wm.restore_freeform`
- все клиентские `vd.*` (`vd.use`, `vd.launch`, `vd.input`, `vd.ensure_agent`, `vd.launch_split`, `vd.move_package`, `vd.send_key`, `vd.focus`)

---

## 2. `wm.force_stop` в `Allowlist.DCL_CAPS` и защита пакетов

С версии `1.1.2` `wm.force_stop` включён в `DCL_CAPS` для `ras.dashing.tbox.launcher`. Из `DCL_CAPS` по-прежнему исключён только `vd.admin`:

```java
/**
 * DCL profile: full wm.* (incl. {@code wm.force_stop}) + vd.* for virtual displays,
 * USB/helper/script. {@code vd.admin} stays off the DCL profile.
 */
```

Теперь:
1. `hello.caps` для `ras.dashing.tbox.launcher` содержит `"wm.force_stop"`.
2. [`RootSvcWmBridge.kt`](../launcher/src/main/java/vad/dashing/tbox/ui/launcher/RootSvcWmBridge.kt) обнаруживает capability и автоматически использует JSON-канал `rootsvc:wm.force_stop` без legacy `dclwm` fallback.
3. При использовании старого `rootsvc` без этой capability сохраняется fallback через сокет `dclwm` (`DclwmClient.forceStop`).

В `Session.java` защита реализована через [`ForceStopPolicy.java`](https://github.com/volgunov-ad/TBox/blob/preRelease/shared/rootsvc/java/vad/dashing/rootsvc/client/ForceStopPolicy.java). Команда `FORCE_STOP` отклоняет:
- сам `ras.dashing.tbox.launcher`, `vad.dashing.rootsvc`, `com.wt.launcher3`, `com.android.launcher3`;
- критические системные пакеты (`android`, `com.android.systemui`, `com.autopai.system.settings`, `com.google.android.inputmethod.latin`, префикс `com.android.system`).

Для пакета DCL возвращается `ERR launcher`, который JSON-мост преобразует в `{"ok": false, "err": "forbidden", "msg": "launcher"}`; для остальных защищённых пакетов возвращается `ERR forbidden`. Клиент DCL дополнительно отфильтровывает тот же набор пакетов до отправки команды.

Обновления APK лаунчера для перехода на JSON-канал не требуется: выбор backend происходит автоматически по `hello.caps` после обновления и перезапуска `rootsvc`.

---

## 3. Протокольный контракт, с которым синхронизирован DCL

[`RootSvcWmBridge.kt`](../launcher/src/main/java/vad/dashing/tbox/ui/launcher/RootSvcWmBridge.kt) синхронизирован с фактическим кодом `TBox/preRelease/rootsvc`:

| Команда | Аргументы от DCL | Ожидаемый ответ `rootsvc` |
|---|---|---|
| `wm.list` | `null` | `ok: true`, `tasks[]` с полями `id`, `stack` (или `stackId`), `pkg` (или `packageName`/`package`), `activity`, `mode`, `left/top/right/bottom`, `stackLeft/Top/Right/Bottom`, `visible`, `displayId` |
| `wm.dismiss` | `{"taskId": 406}` | `ok: true` или `ok: false` (`err: "not_found"` / `"failed"` / `"forbidden"`) |
| `wm.move_to_back` | `{"taskId": 406}` | `ok: true` или `ok: false` |
| `wm.force_stop` | `{"packageName": "ru.rutube.app"}` | `ok: true` или `ok: false` |

Примечание: `FallbackContract.shouldFallback` делает fallback на `dclwm` только при `UNAVAILABLE`, `ERR_UNKNOWN_CMD`, `ERR_UNSUPPORTED` или `ERR_PROTO` (а `ERR_FORBIDDEN` и `ERR_FAILED` не ретраятся через `dclwm`, как и требует контракт `rootsvc`).

---

## 4. Чек-лист проверки на ГУ (Android 9) с `rootsvc` >= 1.1.2

1. При установленном `rootsvc` `1.1.0+` в логах DCL `wm.list`, `wm.dismiss`, `wm.move_to_back` идут с backend `rootsvc:wm.*`.
2. При возврате Домой в режиме VD сбежавшие на `displayId = 0` окна (включая `SplashActivity`) определяются через `wm.list` (`displayId == 0`) и сворачиваются через `rootsvc:wm.move_to_back`.
3. При включённом экспериментальном переключателе «Работа с приложениями через рут службу» кнопка закрытия приложений в логе `CLOSE_APP_PKG` даёт `forceStopBackend=rootsvc:wm.force_stop ok=true`. При выключенном переключателе используется прежний `am force-stop`; со старым `rootsvc` без capability сохраняется `dclwm:force_stop`.
