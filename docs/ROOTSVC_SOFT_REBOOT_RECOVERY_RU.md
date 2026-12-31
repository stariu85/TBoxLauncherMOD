# Восстановление `VdAgent` после мягкой перезагрузки Android (`system_server` / `SurfaceFlinger`)

## Контекст и проблема

На ГУ `TINNOVE/sm6150_au` (Android 9, API 28, `rootsvc 1.1.2`) периодически падает `surfaceflinger` (`SIGSEGV`, `SEGV_MAPERR`, `fault addr 0x4`, `android::Fence::getFdCount()` из `android::Parcel::write` / `android::BnGraphicBufferProducer::onTransact+3420`), из-за чего перезапускаются `zygote`, `system_server` и все приложения (ядро при этом не перезагружается).

Поскольку `rootsvc.daemon` (`ServiceMain`) и `VdAgent` (`uid=1000`) стартуют вне `zygote` (через `supervisor.sh`), оба процесса **переживают** мягкий перезапуск. При этом:
- `rootsvc ping`, `hello` и `wm.list` продолжают отвечать `ok:true`.
- Абстрактный сокет `@dclwm_vd` продолжает отвечать `PING -> OK 16`.
- Но внутри старого `VdAgent` остаются статически закэшированные в `ServiceManager` / `ActivityManager.IActivityManagerSingleton` **мёртвые Binder-ссылки** на старый `system_server`.
- Повторный вызов `ActivityManager.getService()` в том же процессе `VdAgent` навсегда возвращает мёртвый прокси.
- В `/data/local/vad-rootsvc/dclwm_vd.log`:
  - `vdagent setSurface(null) failed: java.lang.RuntimeException: android.os.DeadSystemException`
  - далее бесконечно: `pushBinder exception auth=ras.dashing.tbox.launcher.api: android.os.DeadObjectException` и `auth=vad.dashing.rootsvc.api: android.os.DeadObjectException`
- `vd.ensure_agent` возвращает `{"ok":false,"err":"failed","msg":"DeadObjectException"}` и **не перезапускает** зависший `VdAgent`, потому что `PING -> OK 16` проходит.

## Что нужно добавить в `rootsvc`

### 1. (P0) В `VdAgent`: самозавершение при смерти `system_server`

- Определять смерть системного сервера по цепочке `cause` (`DeadObjectException` / `DeadSystemException`, в API 28 `DeadSystemException extends DeadObjectException`).
- В `serveLoop` для команды `PUSH_BINDER`: сначала записать ответ `ERR DeadObjectException\n` / `ERR DeadSystemException\n` и закрыть сокет, затем выполнить `System.exit(10)`.
- В операциях `attachSurface` (`setSurface` / `resize`), `resizeSlot`, `detachSurfaceLocked` (`setSurface(null)`) и `createVirtualDisplay`: при `DeadObjectException` / `DeadSystemException` логировать причину и вызывать `System.exit(10)`.
- *Важно:* простой `retry` внутри того же процесса `VdAgent` не работает из-за статического кэша `ServiceManager` / `IActivityManagerSingleton` — нужен именно перезапуск процесса.
- Эталонная реализация в репозитории DCL: `tools/dclwm/src/vad/dashing/dclwm/VdAgent.java`.

### 2. (P0) В `vd.ensure_agent` (аналог `VdAgentSupervisor.registerVdAgent`): проверка по `PUSH_BINDER`, а не только по `PING`

- Не считать `VdAgent` здоровым только по `PING -> OK 16`.
- Если `PUSH_BINDER` вернул `ERR DeadObjectException`, `ERR DeadSystemException`, `ERR iam_null` или завершился ошибкой сокета:
  1. принудительно завершить текущий PID `VdAgent` (проверив `/proc/<pid>/cmdline`, что это именно `vad.dashing.dclwm.VdAgent`);
  2. подождать освобождения `@dclwm_vd` и запустить свежий `VdAgent`;
  3. один раз повторить `PUSH_BINDER` и вернуть результат.
- Дополнительно: если `vd.ensure_agent` возвращает ошибку, сохранять точную причину в поле `msg` (как сейчас: `"msg":"DeadObjectException"`).
- Эталонная реализация в репозитории DCL: `tools/dclwm/src/vad/dashing/dclwm/Helper.java` (`VdAgentSupervisor.registerVdAgent`).

### 3. (P1) Watchdog смены `system_server` в `supervisor.sh` / `rootsvc.daemon`

- При запуске `VdAgent` запоминать текущий PID `system_server` (или `zygote64`).
- Периодически (например, раз в 2–5 с) сверять PID. Если PID изменился (произошёл soft reboot) — заранее перезапускать `VdAgent` (а если `rootsvc.daemon` кэширует системные Binder-прокси, то и переинициализировать/перезапускать его), не дожидаясь первого упавшего запроса от лаунчера.
- Дополнительно (если возможно): сбрасывать/проверять `ServiceManager` кэш для `wm.*` команд на случай, если сам `rootsvc.daemon` начнёт ловить `DeadObjectException` после soft reboot.

### 4. (P1) Диагностика и сокеты

- Убедиться, что `rootsvc.daemon` переподписывается / повторно публикует Binder в `vad.dashing.rootsvc.api` сразу после перезапуска пакета `vad.dashing.rootsvc` (когда новый framework поднялся).
- В `dclwm_vd.log` желательно писать timestamp (сейчас строки без времени) и факт перезапуска `VdAgent` с указанием причины (`dead_system_binder` / `system_server_pid_changed`).
- *Примечание для совместимости:* пока старый `rootsvc 1.1.2` не обновлён, лаунчер при `DeadObjectException` / `DeadSystemException` от `vd.ensure_agent` пытается перезапустить `VdAgent` через `script.run`. Просьба сохранить `script.run` в `DCL_CAPS` (или не блокировать `kill -9` для процесса `app_process ... vad.dashing.dclwm.VdAgent`) до выхода обновления `rootsvc`.

### 5. Как проверить (без ожидания ночного краша)

1. Запустить ГУ, убедиться, что `vd.ensure_agent` → `ok:true`, виджет окна программы в лаунчере работает.
2. Зафиксировать PID `VdAgent` и `system_server`.
3. Выполнить мягкий перезапуск framework (например, `adb shell stop && adb shell start` или `kill -9 $(pidof system_server)` на тестовом ГУ).
4. После поднятия Android (~20–30 с) проверить:
   - PID `VdAgent` обновился (старый завершился сам или был убит `supervisor` / `vd.ensure_agent`);
   - `rootsvc vd.ensure_agent` возвращает `{"ok":true,...}`;
   - `content call --uri content://vad.dashing.rootsvc.api --method getVdAgent` возвращает `status=ok` и живой `vd_binder`;
   - в `dclwm_vd.log` нет повторяющихся `pushBinder dcl=ERR DeadObjectException rootsvc=ERR DeadObjectException`;
   - окно программы в лаунчере (например, Навигатор) снова открывается в VD.

## Данные для вендора прошивки (причина soft reboot)

- Build fingerprint: `TINNOVE/sm6150_au/sm6150_au:9/PQ3B.190801.002/272:user/test-keys`
- Сигнал: `SIGSEGV`, `SEGV_MAPERR`, `fault addr 0x4`, `x0 = 0x0`, `x23 = 0x15` (21 — `IGraphicBufferProducer::GET_LAST_QUEUED_BUFFER`, платформенная гонка `BufferQueueProducer::queueBuffer` в Android 9, исправленная в Android 10 проверкой `fence == nullptr`; со стороны лаунчера все вызовы `PixelCopy` на API ≤ 28 отключены)
- Стек:
  - `#00 /system/lib64/libui.so (android::Fence::getFdCount() const)`
  - `#01 /system/lib64/libbinder.so (android::Parcel::write(android::Parcel::FlattenableHelperInterface const&)+84)`
  - `#02 /system/lib64/libgui.so (android::BnGraphicBufferProducer::onTransact(unsigned int, android::Parcel const&, android::Parcel*, unsigned int)+3420)`
- BuildId:
  - `/system/bin/surfaceflinger`: `03d2829feb239bb1157bf8459c9df718`
  - `/system/lib64/libsurfaceflinger.so`: `83464060aedc2de9f4873813fd73c1a3`
