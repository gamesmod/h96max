# Проверка сборки и аппаратная приёмка

## Локальный unsigned ByeDPI candidate `.4` (2026-12-09)

- Исходники кандидата зафиксированы в commit `fc80cf852f50c8629a127aba1840002b74c8daec` ветки `task/tube-byedpi-route-20261209`; SmartTube-CN закреплён на SHA `f8d3c09659ecf66b7a3d52ba533bf5f2c00af2cc`, ByeDPI — `7efde1b1296eaaa187b70e951894dde17527489c` (MIT). Candidate versionName `32.63-cn-20261008-r101-panadonik.4`, versionCode `2557`.
- Добавлена опциональная SOCKS5 username/password auth; host loopback test прошёл проверки отказа анонимного/неверного клиента, фрагментированных credentials и TCP relay. ARMv7 и ARM64 собраны NDK `21.0.6113669`, API 24; checksum проверены, APK verifier сверил native payload byte-for-byte, лицензию и source SHA. ARM64 APK содержит `lib/arm64-v8a/libciadpi.so`.
- `ProxyPool` сохраняет живой активный маршрут; локальный DPI не вытесняет уже здоровый путь. Python tests 7/7, JVM suites ProxyPool, DpiRoute, Gateway/TLS и MediaSample/Range прошли. Полная локальная source build завершилась `BUILD SUCCESSFUL`.
- ARM64 unsigned APK `out/PanadonikTube-arm64-v8a-unsigned.apk`, SHA-256 `884f5d92972e04ec6ef86e878760c9be9209ce429ef0a2bc3fa9192291d04cc5`; ARMv7 `out/PanadonikTube-armeabi-v7a-unsigned.apk`, SHA-256 `b857a2c191aa70f8eb9fbcac5a770205be22433bb5b7cf980377b4465ad400f7`.
- Кандидат не проверен на H96 Max: APK неподписаны и не установлены; ADB-устройство не обнаружено, журналы устройства и PCAP не собирались. Не проверены запуск ELF из `nativeLibraryDir`, linker/SELinux, процесс после force-stop/reboot, живые медиабайты, сеть РФ, 720p/1080p, failover timing, ресурсы, IPTV и TorrServe. Это не OTA-образ и не выпускной артефакт.

## Аудит маршрутизации 9 декабря 2026 года

- Проверен исходный код candidate ветки `task/tube-route-manager-20261209` на HEAD `d3cdf6b93c3708163819494ecfb1b1fd5565b1e6`. Она содержит изменения поверх `master`; их нельзя считать частью ранее собранного APK или OTA из `docs/release-qa/0.4.13.md`.
- Локально `python3 -B -m unittest -v` прошёл: Tube 7/7, SmartTube Proxy Manager 10/10. JVM-тесты из workflow прошли: ProxyPool, Gateway CONNECT/SOCKS/TLS, MediaSample и Range-проба с искусственной задержкой заголовков. Это локальные тесты фикстур; публичные прокси и Google API/CDN ими не проверялись.
- Код использует прямое соединение для API/поиска и управляет только новыми анонимными media GET/Range к разрешённым доменам. Proxy Manager отдельный APK; встроенный Tube переносит часть общего media validator, но имеет собственные SourceManager, Gateway, checker, pool и lifecycle. Это подтверждённое дублирование реализации, а не единый runtime.
- Конфигурация содержит 16 идентификаторов поставщиков proxy-list, с зеркалами и пересекающимися upstream-списками; число записей не доказывает независимых источников или доступность из РФ. На момент аудита проверка принимала две видеодиапазонные пробы не медленнее 5 Мбит/с и держала пул из двух маршрутов. Автоматический fallback для поиска/API, Invidious/Piped и VPN отсутствовал; ByeDPI был только экспериментальной сборкой.
- Для Panadonik OS 0.4.12 документированы короткие медиапробы ByeDPI на H96 Max: 720p прошёл порог короткого диапазона, 1080p остался ниже цели эффективной скорости 10 Мбит/с. Это не 30-минутное воспроизведение и не доказательство для 0.4.13. APK-кандидат 0.4.13 не устанавливался в рамках этого аудита; доступность ADB и живой приставки не проверялась.
- До продуктового DoD остаются: безопасная интеграция локального DPI без глобального VPN; анализ API и диагностируемые причины сетевого отказа; надежные и разрешённые источники/маршруты; более двух независимых резервов либо честный статус их отсутствия; длительное playback/failover, смена сети и холодный старт в российской сети; RSS/CPU/температура; регрессии IPTV/TorrServe; сетевой захват, security review и приёмка текущего артефакта на H96 Max. Без этих доказательств заявлять «работает в РФ без настройки» нельзя.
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

## Локальная проверка master `c24227087e921bb2a3e223f38e0cc2f8cb430b58` (2026-12-09)

- Tube Python: 7/7; JVM `ProxyPoolTest`, `GatewayIntegrationTest`, `MediaSampleTest`, `MediaProbeIntegrationTest`: все прошли. Проверки используют локальные фикстуры и не обращаются к публичным прокси.
- SmartTube Proxy Manager Python: 10/10. Проверка standalone Java APK не запускалась.
- `ANDROID_HOME=/home/dsadm/worktrees/tube-sdk.zVXeJH bash apps/panadonik-tube/build.sh`: `BUILD SUCCESSFUL`; встроенный verifier подтвердил package `org.tvbox.panadoniktube`, versionCode `2556`, versionName `32.63-cn-20261008-r101-panadonik.3` и раздельные ABI. SmartTube-CN закреплён на `f8d3c09659ecf66b7a3d52ba533bf5f2c00af2cc`; submodules — в `out/SUBMODULES.txt`.
- ARM64 unsigned APK: 23 074 948 байт, SHA-256 `5879afc078e7a3e32077ea6cb6c128ef2c970b97749620799fc4290131972432`. ARMv7 unsigned APK: 21 853 396 байт, SHA-256 `8c1710125127148da3be10ac99a8caa1c22bcf526d641de09d86f1d5d124e898`.
- APK неподписаны и не установлены. `adb devices -l` не обнаружил устройство. Нет подтверждения доступа из РФ, 720p/1080p playback, автоматического выбора и восстановления маршрута, нагрузки на H96 Max, IPTV/TorrServe или сетевого анализа на приставке. Эти результаты подтверждают только локальные тесты и сборку исходников master.
- Отдельный скрипт эксперимента собрал ByeDPI из SHA `7efde1b1296eaaa187b70e951894dde17527489c` тем же NDK r21: ARMv7 ELF Android 24 SHA-256 `a71da4177358e869a49b7c7541328e1b662899ae6995b34822585e56027cc7e9`; ARM64 ELF Android 24 SHA-256 `7ccff6a36cbee622ac8a30a1c15ab91d8de1366909ccce031d59ab180daa3cbc`. Сборка выдала предупреждения компилятора в upstream C-коде. Бинарники находятся в `/tmp/panadonik-byedpi-20261209`, не включены в APK и не запускались на Android; это не подтверждает работу процесса без root или медиамаршрута.

## Перепроверка текущего master `707424a655752aa3ad02d01c45db232df78f1756` (2026-12-09)

- С момента предыдущего source candidate изменения в `apps/panadonik-tube` и `apps/smarttube-proxy` касались только документации; runtime-исходники и конфигурация сборки не менялись.
- Tube Python: 7/7; Proxy Manager Python: 10/10. JVM `ProxyPoolTest`, `GatewayIntegrationTest`, `MediaSampleTest`, `MediaProbeIntegrationTest` прошли. `ANDROID_HOME=/home/dsadm/worktrees/tube-sdk.zVXeJH bash apps/smarttube-proxy/test-java.sh` прошёл: CONNECT/SOCKS5, deadline, фильтрация адресов, медиапрефикс, TLS trust/hostname, HTTP framing, рейтинг/cooldown.
- `ANDROID_HOME=/home/dsadm/worktrees/tube-sdk.zVXeJH bash apps/panadonik-tube/build.sh`: `BUILD SUCCESSFUL` за 4:02. `aapt` подтвердил package `org.tvbox.panadoniktube`, versionCode `2556`, versionName `32.63-cn-20261008-r101-panadonik.3`, compile/target API 34 и отдельные ARMv7/ARM64 APK. Сборка содержит стандартные Gradle deprecation и upstream resource/compiler warnings.
- ARM64 unsigned APK SHA-256: `dcf90a2f9d83f056af2a87f3af85ab1a04065a9e036f88592dbbc906b06af26f`. ARMv7 unsigned APK SHA-256: `98e01ba2c49cf1cc712754febb2d014f0450b5752826690d0c390d4bc622f9aa`.
- `adb devices -l` не обнаружил устройств. APK неподписаны и не устанавливались. Этот прогон не проверяет Google API/CDN из российской сети, разрешение и непрерывность видео, автоматический маршрут, CPU/RAM/температуру, IPTV/TorrServe или сетевой трафик устройства; release gate остаётся закрытым.

## Локальная перепроверка master `fbae31836ef1b757e57c56d730801d1832655010` (2026-12-09)

- `python3 -B -m unittest -v` в Tube: 7/7. JVM `ProxyPoolTest`, `GatewayIntegrationTest`, `MediaSampleTest`, `MediaProbeIntegrationTest` прошли на локальных loopback-фикстурах; внешние прокси и Google API/CDN не проверялись.
- `ANDROID_HOME=/home/dsadm/worktrees/tube-sdk.zVXeJH bash apps/panadonik-tube/build.sh`: `BUILD SUCCESSFUL`. `aapt` подтвердил package `org.tvbox.panadoniktube`, versionCode `2556`, versionName `32.63-cn-20261008-r101-panadonik.3`, compile/target API 34 и APK для ARM64/ARMv7.
- ARM64 unsigned APK SHA-256: `9401c6d32c40b41bc68926614be64be0786310d9688563c698807106a8ccc2ae`. ARMv7 unsigned APK SHA-256: `e3411d9b5586387b4bc4393be5dfcfb0ff938b692f39b222861b07c15da37445`.
- `adb devices -l` вернул пустой список устройств. APK неподписаны и не устанавливались. Не проверены российская сеть, поиск и live API/CDN, 720p/1080p playback, автоматический выбор и восстановление маршрута, CPU/RAM/температура, IPTV/TorrServe и контролируемый сетевой захват. Этот прогон не подтверждает продуктовый DoD и не открывает release gate.

## Первый аудит ByeDPI candidate `.4` до исправления пути запуска (2026-12-09)

- Этот исторический прогон проверял первоначальный незакоммиченный worktree на базе `c24227087e921bb2a3e223f38e0cc2f8cb430b58`; его APK hashes ниже заменены результатами пересборки в блоке выше.
- В первом варианте `ByeDpiProcess.executable()` копировал ELF в writable `getCodeCacheDir()` и запускал оттуда. Это выявленный Android 10+ блокер для targetSdk 34. В commit `fc80cf852f50c8629a127aba1840002b74c8daec` путь заменён на package `nativeLibraryDir`; запуск на Android 12 и SELinux всё ещё требует аппаратной проверки. См. [Android 10 behavior changes](https://developer.android.com/about/versions/10/behavior-changes-10).
- Временные Python/JVM/C host-тесты и ARM сборка прошли; тот первый build дал ARM64 APK SHA-256 `7186369699d7e43b343fc666fe22cdfab0ebfc342981c7effb3498884dcef0e9` и ARMv7 `7d1ce76e22bfe17638a0daec2413acc951e3a866d8b94e1ce862405182c59153`. Эти артефакты заменены текущей сборкой `.4`, указанной выше.
- На том прогоне `adb devices -l` не обнаружил устройств; APK не устанавливались. Не проверены SELinux/exec, lifecycle, реальные медиабайты, воспроизведение и failover. Релизный gate остался закрытым.
