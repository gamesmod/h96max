# Передача контекста следующей сессии

Канонический checkout: `/home/dsadm/h96max`, remote `git@github.com:gamesmod/h96max.git`, ветка по умолчанию `master`.
Не продолжать в соседнем `/home/dsadm/rk3318-android` и не использовать родительский `/home/dsadm/.git`.

## Куда смотреть

| Вопрос | Файл |
|---|---|
| Правила и процедуры | [`AGENTS.md`](AGENTS.md) |
| Версия сборки | `ro.tvbox.release` в [`build-sd.sh`](build-sd.sh) (сейчас 0.4.13) |
| Незакрытые цели | [`REMAINING-GOALS.md`](REMAINING-GOALS.md) |
| История базовых целей | [`GOALS.md`](GOALS.md) |
| Состав приложений | [`APPS.MD`](APPS.MD), [`apps-sources.md`](apps-sources.md) |
| Gate и доказательства | [`docs/release-quality-gate.md`](docs/release-quality-gate.md), [`docs/release-qa/`](docs/release-qa/) |
| Маршрут сборки/проверки | [`docs/LUNA-WORKFLOW.md`](docs/LUNA-WORKFLOW.md) |
| Архивный снимок сборки | [`BUILD-AND-STATE.md`](BUILD-AND-STATE.md) — не инструкция для текущего SD |

## Снимок 2026-12-10

**Состояние на 2026-12-10:** версия исходников — 0.4.13. [dev-v0.4.13](https://github.com/gamesmod/h96max/releases/tag/dev-v0.4.13) опубликован 10 декабря в 08:38 UTC как prerelease, не stable. OTA собран из `6b1d44507340cef4a6e75b5505c31cfc877ac986` (Actions `48354414039`); SHA-256 `a0ee9cfc289955bffee452d7be1afe1860907804229d9ca2697fc35ee0390c3a` совпадает с digest опубликованного OTA. Пользователь сообщил об установке и регрессиях, но состояние не сверено через ADB. Аппаратная приёмка и security review не закрыты. См. [QA 0.4.13](docs/release-qa/0.4.13.md), [регрессии](docs/release-qa/0.4.13-user-regressions-2026-12-10.md) и [требования следующего кандидата](docs/media-player-research-2026-12-10.md). 0.4.14 — предварительный номер, не текущая версия исходников.

Работать по актуальному [списку целей](REMAINING-GOALS.md), начинать с проверки HEAD и незавершённых изменений. В первую очередь Tube, Obtainium, фоновая диагностика и отчёт о проблеме; встроенный медиадвижок и единый файловый менеджер — отдельные задачи. Исторический локальный кандидат 0.4.12 — в [QA](docs/release-qa/0.4.12.md). Сырые журналы и PCAP не коммитить; публикация и wipe требуют отдельных подтверждений.
