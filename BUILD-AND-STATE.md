# Panadonik: сборка и состояние

Актуальная инструкция для релизного контура eMMC. Версия определяется `ro.tvbox.release` в [build-sd.sh](build-sd.sh) (0.4.13). История прежней сборки доступна в Git; старые команды не являются инструкцией.

## Подготовка и сборка

- Платформа: H96 Max RK3318/RK3328, проверенная синяя плата, вендорский Android 12 / Linux 4.19.232. Происхождение компонентов — [COMPONENTS.md](COMPONENTS.md).
- Использовать Linux-хост с Git LFS, SDK и утилитами из `tools/setup-sdk.sh` и [AGENTS.md](AGENTS.md); CI требует не менее 18 GB свободного места. Дисковая подкачка запрещена. Tube дополнительно требует JDK 17, SDK API 34, Build Tools 30.0.3 и NDK 21.0.6113669 ([инструкция](apps/panadonik-tube/README.md)).
- Входы: очищенные стоковые разделы из Git LFS, firmware Wi-Fi/BT из A9, закреплённые сторонние APK и системные компоненты из `tools/third-party-apps.json`, прежние ключи подписи в `secrets/`, заметки `release/notes/<версия>.md` (для выпусков до 0.4.15 — `.txt`). При необходимости подготовить входы из исходного `update.img` командой `tools/prepare-build-inputs.sh --update /path/to/update.img`.

```bash
 git lfs pull
 tools/build-release.sh
```

Скрипт готовит входы и SDK, собирает восемь базовых APK, отдельно Tube из закреплённых исходников с подписью и два системных JAR, очищает производный каталог build, собирает eMMC через `MEDIA=emmc ./build-sd.sh`, подписывает OTA и формирует комплект чистой установки. Не менять входы во время сборки.

## Выходы

| Артефакт | Путь |
|---|---|
| eMMC OTA | `release/updates/emmc/tvbox-update-<версия>-emmc.zip` |
| Разделы eMMC | `release/<версия>/emmc/` |
| Чистая установка | `release/Panadonik-<версия>-emmc-clean-install.zip` |
| Восемь APK Panadonik | `release/obtainium/` (название каталога историческое; собственные APK не регистрируются в Obtainium) |

Состав ПО — [APPS.MD](APPS.MD), порядок плиток — [README.md](README.md#плитки-главного-экрана). Установка — [docs/install-from-stock.md](docs/install-from-stock.md). Настройка четырёх секретов подписи GitHub Actions — `tools/setup-release-secrets.sh`, см. README. Закрытые ключи и Wi-Fi credentials не публиковать.

## Состояние кандидата

**Состояние на 2026-12-10:** версия исходников — 0.4.13. [dev-v0.4.13](https://github.com/gamesmod/h96max/releases/tag/dev-v0.4.13) опубликован 10 декабря в 08:38 UTC как prerelease, не stable. OTA собран из `6b1d44507340cef4a6e75b5505c31cfc877ac986` (Actions `48354414039`); SHA-256 `a0ee9cfc289955bffee452d7be1afe1860907804229d9ca2697fc35ee0390c3a` совпадает с digest опубликованного OTA. Пользователь сообщил об установке и регрессиях, но состояние не сверено через ADB. Аппаратная приёмка и security review не закрыты. См. [QA 0.4.13](docs/release-qa/0.4.13.md), [регрессии](docs/release-qa/0.4.13-user-regressions-2026-12-10.md) и [требования следующего кандидата](docs/media-player-research-2026-12-10.md). 0.4.14 — предварительный номер, не текущая версия исходников.

Исторические размеры локальной 0.4.12: 987478331 байт упакованных eMMC-регионов против 903146457 у 0.4.11. Цель ≤703146457 байт в том же формате не подтверждена для 0.4.13; размер ZIP Actions artifact с этой метрикой не сравнивать.

Для следующего кандидата — новый неизменяемый commit, отдельная identity/SHA, проверка подписи, credentials, IPTV, аппаратных функций и security gate. Публикация и wipe требуют отдельных подтверждений.
