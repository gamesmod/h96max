# Единое дерево настроек Android TV (issue #59) — 2026-12-11

Инвентарь на уровне исходников (ветка от master). Аппаратная проверка всех пунктов — blocker без ADB.

## Действующие точки входа

1. **Системные настройки Android** (`Settings`, стоковое приложение) — Wi-Fi/Bluetooth, звук, дисплей,Apps.
2. **Приложение «Питание»** (`org.tvbox.power`, apps/power) — перезагрузка, recovery, разовый boot с eMMC через tvboxd `REBOOT_EMMC`.
3. **«Производительность и диагностика»** (`org.tvbox.clean`, apps/clean) — подробный журнал диагностики (`PERF_SYSLOG_ON/OFF`); zRAM в UI удалён по требованию, команда включения отклоняется.
4. **firstboot** (`overlay/vendor/bin/tvbox-firstboot.sh`) — единоразовые `settings put global/secure`: `device_provisioned`, `user_setup_complete`, `adb_enabled`, `wifi_connected_mac_randomization_enabled=0`, `window_animation_scale`/`transition_animation_scale`/`animator_duration_scale=0`, `captive_portal_mode`/`captive_portal_detection_enabled=0`, а также `appops`/`pm grant` для приложений образа и миграции. Регуляторный регион Wi-Fi принудительно не выставляется.
5. **Встроенные настройки сторонних приложений** — Obtainium, TorrServer, VLC (субтитры off, network caching 3000 ms — один раз в firstboot).

## Что уже единообразно

- Все служебные разрешения выдаются в одной точке (firstboot), а не размазаны по приложениям.
- zRAM: настройка удалена из интерфейса, `PERF_ZRAM_SET` отклоняет включение.

## Рекомендации по объединению (требуют проверки на устройстве)

- **HDMI-CEC / громкость**: отдельного приложения нет. Предлагается единый экран «Звук и HDMI-CEC» в системных настройках или плитке: Volume+/−/Mute сначала через CEC (Samsung Anynet+ и др.), fallback — локальная громкость; единая индикация, без двойного изменения. Не менять регуляторный регион Wi-Fi ради совместимости.
- **D-pad/возврат**: навигация во всех own-приложениях уже единая (OK — действие, MENU/long OK — меню, BACK — назад); закрепить это в tests.
- **Анимации и captive portal** уже выключены глобально в firstboot — не дублировать в приложениях.

## Непроверенное

Anynet+ и направления CEC, Volume/Mute по CEC, Bluetooth-громкость, локальный fallback — только на живой приставке с подключённым ТВ. Regression checklist и аппаратный тест — после появления ADB.
