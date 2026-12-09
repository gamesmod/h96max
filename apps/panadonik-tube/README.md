# Panadonik Tube — сборка из исходников

База: SmartTube-CN 32.63-cn-20261008-r101, точный Git SHA и вариант в `source.lock.json`. Используется F-Droid release flavor; готовые APK SmartTube не скачиваются. Исходники и submodules берутся из зафиксированного дерева Git. Патчи применяются только при совпадении контекста, без best-effort. Два APK: ARMv7 и ARM64.

## Профиль H96 Max
- Собственный package ID org.tvbox.panadoniktube и search provider; не перезаписывать SmartTube.
- Не строить stable/beta, x86, universal; локализации RU/EN и базовые ресурсы.
- Исключить Google Services и Crashlytics Gradle plugins; выбранный F-Droid flavor не включает beta/stable Crashlytics dependencies. Дополнительная проверка APK обязательна; это не полный аудит телеметрии.
- Отключить встроенный механизм обновлений, автопрокрутку названий карточек по умолчанию; upstream уже отключает previews и UI-анимацию по умолчанию.
- В автоматическом режиме OkHttp выбирает транспорт для каждого нового запроса плеера. Android network settings сохраняются.
- Не удалять MediaCodec, DASH, SABR, HLS, нативные декодеры, leanback/voice/субтитры до теста зависимостей. R8 и дальнейшее удаление библиотек — отдельная измеряемая оптимизация; не обещать размер или ускорение без теста.

## Сборка
JDK 17, SDK API 34, Build Tools 30.0.3, NDK 21.0.6113669, Git, Python 3.
`python3 -m unittest -v` затем `bash build.sh` (из этого каталога). Release-контур после source build выполняет `bash sign.sh`; ключи используются только локальным шагом подписи и не передаются upstream Gradle.
Выход: `out/PanadonikTube-*-unsigned.apk`, checksums, submodule revisions, основной и SharedModules patch, лицензия и source lock. Не устанавливать неподписанный кандидат.

## Исследование форков
SmartTube-CN: https://github.com/jinran3/SmartTube-CN/commit/f8d3c09659ecf66b7a3d52ba533bf5f2c00af2cc — идея выделенного OkHttp media route, не переносить чужой updater и Workers.
SuperTube: https://github.com/jgestal/SuperTube — лёгкие настройки UI.
Electric Eel: https://github.com/cygnusx-1-org/electriceel — исправления SABR требуют согласованных изменений MediaServiceCore; пока не переносим.
SmarterTube: https://github.com/joaotapparo/smarter-tube/commit/f6f19352501227cde3edcae9b91865c8e81f91dd — recovery; upstream уже инвалидирует кеш форматов при long buffering, не копировать без регрессионных тестов.
Yandex VOT: https://github.com/Adrena1ine-ai/SmartTube-Yandex-VOT — отдельная опциональная функция, не включена в минимальную сборку (внешний сервис, зависимости).

## Подключение

Panadonik Tube сначала открывает поток напрямую. В фоне он проверяет локальный ByeDPI и HTTP CONNECT/SOCKS по действительной HTTPS-ссылке видео, полученной плеером. Маршрут попадает в резерв после двух проб с HTTP 206, согласованным Range, медиаконтейнером с полезной нагрузкой и эффективной скоростью от 5 Мбит/с в каждой пробе. Скорость включает подключение, TLS, ожидание первого байта и чтение всего диапазона; короткая проба не заменяет проверку непрерывного воспроизведения. При буферизации плеер пытается восстановить видео через резерв. Отдельный APK SmartTube Proxy Manager для этого не требуется.

Это резерв только для анонимных медиазапросов после получения ссылки. Поиск, API и запросы SABR POST остаются прямыми; если они недоступны, медиарезерв не может запустить воспроизведение. Списки публичных прокси не подтверждают разрешение владельца, независимость узлов или доступность из российской сети. Поэтому текущее поведение ещё не является универсальным автоматическим Route Manager и не подтверждает цель «работает в РФ без настройки».

В сетевых настройках доступны автоматическое подключение, ротация, повторная диагностика и строка с маршрутом и измерениями. Отключение автоматики возвращает штатный режим клиента. Ручной HTTP/SOCKS рассчитан на доверенный пользователем прокси.

Локальный unsigned APK-кандидат `panadonik.4` / versionCode `2557` включает собранный из pinned ByeDPI ARM payload и rootless SOCKS fallback для анонимной ссылки текущего видео. Listener привязан к loopback, требует временную SOCKS5-аутентификацию и ограничивает обработку `googlevideo.com`. Кандидат не установлен на H96 Max: запуск ELF из `nativeLibraryDir` под Android 12/SELinux, доступность из российской сети, 720p/1080p, восстановление и ресурсы не проверены. Этот APK ещё не является проверенным интегрированным OTA-образом. Invidious, Piped и внешний VPN не включены; условия допуска описаны в [архитектуре](ARCHITECTURE.md).

- [Архитектура](ARCHITECTURE.md)
- [Источники прокси](../smarttube-proxy/PROXY_SOURCES.md)
- [Безопасность](SECURITY.md)
- [Приёмка](TESTING.md)
- [Диагностика](TROUBLESHOOTING.md)
- [Сравнение проектов](ROUTE_COMPARISON.md)
