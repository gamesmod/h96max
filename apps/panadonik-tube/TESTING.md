# Проверка сборки и аппаратная приёмка

## Локальный unsigned ByeDPI candidate `.4` (2026-12-09)

- Исходники кандидата зафиксированы в commit `fc80cf852f50c8629a127aba1840002b74c8daec` ветки `task/tube-byedpi-route-20261209`; SmartTube-CN закреплён на SHA `f8d3c09659ecf66b7a3d52ba533bf5f2c00af2cc`, ByeDPI — `7efde1b1296eaaa187b70e951894dde17527489c` (MIT). Candidate versionName `32.63-cn-20261008-r101-panadonik.4`, versionCode `2557`.
- Из pinned ByeDPI добавлена опциональная SOCKS5 username/password auth; host loopback test прошёл проверки отказа анонимного/неверного клиента, фрагментированных credentials и TCP relay. ARMv7 и ARM64 собраны NDK `21.0.6113669`, API 24; оба checksum сверены скриптом, APK verifier сверил asset payload byte-for-byte с результатом сборки и сохранил license/source SHA. ARM64 APK дополнительно содержит `lib/arm64-v8a/libciadpi.so`.
- Исправлено сохранение живого активного прокси в `ProxyPool`; DPI не вытесняет уже здоровый маршрут и выбирается после его отказа. Ещё четыре JVM suite прошли: ProxyPool, DpiRoute, Gateway/TLS и MediaSample/Range. Python patch tests: 7/7. Полная локальная source build завершилась `BUILD SUCCESSFUL` после исправления найденной compiler error в process readiness.
- Актуальная локальная пересборка кандидата: ARM64 `out/PanadonikTube-arm64-v8a-unsigned.apk`, SHA-256 `884f5d92972e04ec6ef86e878760c9be9209ce429ef0a2bc3fa9192291d04cc5`; ARMv7 `out/PanadonikTube-armeabi-v7a-unsigned.apk`, SHA-256 `b857a2c191aa70f8eb9fbcac5a770205be22433bb5b7cf980377b4465ad400f7`. Сборка не подписывает APK.
- Этот код пока не доказан на H96 Max: APK неподписаны и не установлены; `adb devices -l` не показывает устройство, поэтому приватные журналы устройства и PCAP для этого кандидата не собирались. Не подтверждены запуск ELF из package `nativeLibraryDir`, linker namespace/SELinux, ABI selection на устройстве, процесс после force-stop/reboot, медиадиапазоны через локальный DPI, российская сеть, 720p/1080p playback, failover timing, RSS/CPU/температура и отсутствие регрессий IPTV/TorrServe. Candidate не является образом OTA и не готов к публикации.

## Автоматические проверки

- Из `apps/panadonik-tube` выполните `python3 -B -m unittest -v`. Команды JVM из workflow `panadonik-tube.yml` проверяют пул, ротацию, TTL, cooldown, CONNECT и SOCKS, TLS-рукопожатие HTTPS-прокси с валидным сертификатом, отказ при неверном hostname и отсутствии открытого CONNECT, валидацию URL, принятие корректного диапазона, отбрасывание пустого контейнера и учёт задержки до заголовков в эффективной скорости.
- Выполните `bash build.sh` с JDK 17, SDK 34, Build Tools 30.0.3 и NDK 21.0.6113669. Скрипт проверяет ABI, manifest, package ID и checksum и выдаёт неподписанные APK. `bash sign.sh` — отдельный шаг для прежнего ключа; unsigned candidates не устанавливать.
- Для standalone выполните `apps/smarttube-proxy/test-java.sh` с Android SDK 32 и `python3 -m unittest` из его каталога. `proxy_check.py --sources-only` проверяет загрузку и нормализацию списков, а проверка маршрутов CLI с разрешённым публичным видео измеряет отдельно запросы YouTube и трафик CDN.
- Экспериментальный ARM-код собирается командой `ANDROID_NDK_HOME=/path/to/ndk bash experiments/build-byedpi.sh /path/to/new-output` из каталога Tube. SHA исходников и контрольные суммы записываются рядом с результатом.

## Локальный unsigned кандидат Tube `.3` (2026-12-09)

- Исходники: commit `ebae3cb959b71c91650851cc73c5d0fc2c7b1613`; SmartTube-CN закреплён на `f8d3c09659ecf66b7a3d52ba533bf5f2c00af2cc`.
- Python: 7/7. JVM: ProxyPool, Gateway/TLS, MediaSample и Range-проба с искусственной задержкой заголовков прошли. Отдельный SmartTube Proxy Manager: Java-тесты и Python 10/10 прошли.
- `bash build.sh`: `BUILD SUCCESSFUL`; `aapt` подтвердил package `org.tvbox.panadoniktube`, versionCode `2556`, versionName `32.63-cn-20261008-r101-panadonik.3`, API 34 и отдельные ARMv7/ARM64 APK.
- `PanadonikTube-arm64-v8a-unsigned.apk` — 23 074 944 байта, SHA-256 `71fa6962da8c6eae08537b5f1b37abfb8e7a9d9212d6a45dc632778e70242f03`.
- `PanadonikTube-armeabi-v7a-unsigned.apk` — 21 853 392 байта, SHA-256 `a6257f9b348fa7c10423f8e8a22aa2556196c64a1c705f977c1414a62cf4a25c`.
- APK неподписаны и не устанавливались. На живой H96 Max, в российской сети и через внешние маршруты этот кандидат не проверялся; доступность YouTube и устойчивое видео не подтверждены. Перед выпуском выполнить аппаратный сценарий ниже и отдельный контроль подписи прежним сертификатом.

## Повторная локальная проверка 2026-12-09

- Рабочий исходный коммит: `2efdf796034682b5950f53ffd3d83983df269c4f`; сборка Tube использовала тот же закреплённый SmartTube-CN SHA `f8d3c09659ecf66b7a3d52ba533bf5f2c00af2cc` и submodules из `source.lock.json`.
- `python3 -B -m unittest -v` в Tube: 7/7. JVM-набор из workflow: `ProxyPoolTest`, `GatewayIntegrationTest`, `MediaSampleTest`, `MediaProbeIntegrationTest` — все прошли. Java-тест standalone Proxy Manager прошёл; Python-набор — 10/10.
- `bash build.sh` завершился `BUILD SUCCESSFUL`; встроенная проверка подтвердила package/ABI и checksum. ARM64 unsigned APK: 23 074 944 байта, SHA-256 `9dd30ade1ac38d5fcae01db50c3998a4f2d0459f8981d02a6937e5759f0bd1f9`. ARMv7 unsigned APK: 21 853 392 байта, SHA-256 `59b2fe3872e485bc61f71a69ce86cad004540ceda29e403a8b8ac4c3307de93d`.
- Отдельно собран исходник ByeDPI SHA `7efde1b1296eaaa187b70e951894dde17527489c` с NDK `21.0.6113669` для Android API 24. ARMv7 SHA-256 `a71da4177358e869a49b7c7541328e1b662899ae6995b34822585e56027cc7e9`; ARM64 SHA-256 `7ccff6a36cbee622ac8a30a1c15ab91d8de1366909ccce031d59ab180daa3cbc`. Это отдельный экспериментальный бинарный артефакт в `/tmp`, он не включён в APK/образ и не запускался на Android. Компилятор сообщил предупреждения в исходнике upstream.
- `adb devices -l` не обнаружил подключённых устройств. APK остались неподписанными и не устанавливались. Не проверены российская сеть, live API/CDN и медиабайты через маршруты, 720p/1080p playback, автоматический выбор/failover, задержка восстановления, расход CPU/RAM/температура, IPTV и TorrServe. Результаты означают только локальную компиляцию и тестирование.

## H96 Max в российской сети

1. Запишите версию, исходный коммит, ABI, SHA-256 APK/OTA, состояние подписей и режим установки. Проверьте критерии загрузки и оба режима штатного доступа по корневому AGENTS.md. Снимите приватный снимок журналов до действий.
2. После чистой установки с подтверждённой очисткой запустите Tube с пульта без аккаунта, прокси и VPN. Проверьте D-pad, OK, Back, сетевые настройки и поиск. Запишите время холодного старта и время до первого кадра.
3. На видео с подтверждённым 720p включите воспроизведение минимум на 30 минут. Проверьте фактическое разрешение, аппаратный декодер, число остановок, пропуски кадров, CPU, RSS/PSS и температуру. Повторите с 1080p и перемоткой. Примите 5 и 10 Мбит/с соответственно как стартовые ориентиры.
4. В контролируемой сети ухудшите активный маршрут при доступном резерве, затем полностью отключите соединение и восстановите его. Проверьте момент начала переключения, непрерывность или возобновление со старой позиции, ограничения числа перезапусков и качество. Зафиксируйте начало после 5 с буферизации и восстановление до 15 с как цели измерения. При доступности проверьте два независимых отказывающих маршрута.
5. Смените сеть и повторите тест. Перезагрузите устройство, проверьте автоподключение, поиск и воспроизведение. Проверьте IPTV в обе стороны по списку и загрузку/воспроизведение через TorrServe без деградации при параллельной работе.
6. Сохраните приватный снимок после проверок, захватите трафик в контролируемой сети, проверьте неожиданные узлы, открытый трафик и признаки передачи учётных данных. В протокол соответствующей версии добавьте очищенные результаты и отметьте отдельно каждый непроведённый тест. Полный порядок установки, журналирования и выпуска находится в корневом AGENTS.md.

## Проверка альтернативного инстанса

Для инстанса, разрешающего автоматические запросы, запустите `python3 experiments/instance_check.py invidious --api-origin https://api.example.org --media-origin https://media.example.org --video-id VIDEO_ID --operator-allows-automated-probes`. Для Piped укажите `piped`. Утилита проверяет API, запрос поиска, метаданные и до двух видеодиапазонов на явно разрешённом медиахосте. Она выводит этап отказа и измерения без адресов и медиассылок. Поля наличия DASH/HLS показывают только то, что объявил API. Автоматического запуска из APK нет.
