# Источники публичных прокси

Прямые адреса и зеркала заданы в [proxy-sources.json](proxy-sources.json). Для списков по протоколам подставляются `http` и `socks5`.

| Издатель и прямой адрес | Формат | Интервал по документации издателя | HTTP / SOCKS5 |
|---|---|---|---:|
| [Proxifly](https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/all/data.txt) | Смешанный TXT с префиксами схем | 5 минут | 5285 / 6051 |
| [ProxyScrape](https://api.proxyscrape.com/v2/?request=getproxies&protocol=socks5&timeout=5000&country=all&ssl=all&anonymity=all) | TXT по протоколу | Не подтверждён для API v2 | 442 / 224 |
| [vakhov](https://raw.githubusercontent.com/vakhov/fresh-proxy-list/master/socks5.txt) | TXT по протоколу | 5–20 минут | 524 / 21 |
| [Proxmint](https://raw.githubusercontent.com/proxmint/free-proxy-list/main/proxies/socks5.txt) | TXT по протоколу | 30 минут | 430 / 181 |
| [monosans](https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt) | TXT по протоколу | 1 час | 1652 / 100 |
| [Geonode](https://proxylist.geonode.com/api/proxy-list?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5) | JSON `data[]`, `ip`, `port`, `protocols` | Не подтверждён | Нет пригодного ответа |
| [Dahono](https://raw.githubusercontent.com/Dahono-com/free-proxy-list/main/proxies/socks5.txt) | TXT по протоколу | 3 часа | 2360 / 371 |
| [FusionProxies](https://raw.githubusercontent.com/FusionProxies/free-proxy-list/main/proxies/socks5.txt) | TXT по протоколу | 30 минут | 3844 / 791 |

6 декабря 2026 года, около 18:16–18:26 UTC, хост разработки вне подтверждённой российской сети. CLI получил списки от семи издателей без регистрации и ключа, всего 15 116 уникальных комбинаций после дедупликации в одном из прогонов. Все восемь случайно выбранных кандидатов в отдельной сетевой пробе получили `UNREACHABLE`. Счётчики списка отражают принятые адреса. Работа прокси, происхождение исходных записей и доступность из РФ остаются предметом отдельной проверки. Например, FusionProxies документирует объединение пяти публичных списков. Зеркало или второй протокол не создают нового издателя.

Метаданные GitHub на дату прогона указывали GPL-3.0 для Proxifly, CC-BY-4.0 для Proxmint и MIT для репозиториев vakhov, monosans, Dahono, FusionProxies и ProxyScrape. Лицензия репозитория ProxyScrape не описывает условия API v2. Условия HTTP API ProxyScrape и Geonode для перераспространения данных не подтверждены. APK содержит конфигурацию URL, без копий списков.

У приложения отдельный интервал опроса 15 минут. Импорт принимает массив объектов с уникальным `id`, форматом `txt` или `geonode`, HTTPS-массивом `urls` и необязательными `enabled` и `protocols`. Применяйте только доверенные конфигурации.

## Расширение до 16 издателей

6 декабря 2026 года около 18:35 UTC повторный прогон из сети разработки с пустым кешем загрузил данные от 15 из 16 издателей (без Geonode). После дедупликации осталось 19 555 комбинаций протокол/IP/порт. Число записей зависит от состояния списков; удвоено число издателей в конфигурации.

| Новый издатель и прямой адрес | Формат | Интервал по документации издателя | HTTP / SOCKS5 |
|---|---|---|---:|
| [TheSpeedX](https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt) | TXT по протоколу | Не подтверждён | 2004 / 1708 |
| [ShiftyTR](https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/socks5.txt) | TXT по протоколу | 1 час | 40 / 279 |
| [roosterkid](https://raw.githubusercontent.com/roosterkid/openproxylist/main/SOCKS5_RAW.txt) | TXT SOCKS5 | Не подтверждён | — / 6 |
| [sunny9577](https://raw.githubusercontent.com/sunny9577/proxy-scraper/master/generated/socks5_proxies.txt) | TXT по протоколу | В README указаны 3 часа и значок 10 минут; фактический интервал не подтверждён | 262 / 144 |
| [jetkai](https://raw.githubusercontent.com/jetkai/proxy-list/main/online-proxies/txt/proxies-socks5.txt) | TXT по протоколу | В README заявлена почасовая проверка | 1801 / 405 |
| [mmpx12](https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks5.txt) | TXT по протоколу | Не подтверждён | 530 / 279 |
| [prxchk](https://raw.githubusercontent.com/prxchk/proxy-list/main/socks5.txt) | TXT по протоколу | Не подтверждён | 58 / 10 |
| [rdavydov](https://raw.githubusercontent.com/rdavydov/proxy-list/main/proxies/socks5.txt) | TXT по протоколу | 30 минут | 554 / 247 |

GitHub указывает MIT для репозиториев jetkai и rdavydov. Для остальных новых источников условия перераспространения записей не подтверждены. В APK включены только URL. Список издателей может содержать агрегаторов с пересекающимися исходными базами.

## Списки для Panadonik Tube

При сборке Tube добавляет издателей из расширенного файла к шести записям `sources.json`. Для ProxyScrape, GeoNode, Proxmint и Vakhov сохраняются существующие структурированные форматы. В результате в конфигурации Tube 18 записей издателей; сетевые прогоны расширенного CLI и встроенного приложения учитываются отдельно. Максимум на один источник и протокол составляет 128 адресов, включая загрузку из кеша.

7 декабря 2026 года CLI получил свежие списки от 15 из 16 поставщиков расширенного файла, 18 681 уникальный адрес с протоколом. GeoNode не дал пригодного ответа. Результат получен с хоста разработки и не подтверждает наличие работающего медиарезерва либо доступность источников из российской сети.
