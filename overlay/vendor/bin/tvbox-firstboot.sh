#!/system/bin/sh
# Запускается после каждого boot_completed; каждый шаг можно безопасно повторять.
D=/data/vendor/tvbox
mkdir -p $D
exec >>$D/firstboot.log 2>&1
echo "== boot $(date)"
mkdir -p /sdcard/tvbox
if [ ! -f /sdcard/tvbox/obtainium-apps.json ] && [ -f /product/tvbox/obtainium-apps.json ]; then
    cp /product/tvbox/obtainium-apps.json /sdcard/tvbox/obtainium-apps.json
fi
settings put global device_provisioned 1
settings put secure user_setup_complete 1
settings put global adb_enabled 1
# На этой приставке не использовать случайный MAC ни для одной Wi-Fi-сети.
settings put global wifi_connected_mac_randomization_enabled 0
# Отключить анимации окон, переходов и свойств интерфейса Android TV.
settings put global window_animation_scale 0
settings put global transition_animation_scale 0
settings put global animator_duration_scale 0
# Без Google: не проверять connectivitycheck.gstatic.com, чтобы не получать статус частичного подключения.
settings put global captive_portal_mode 0
settings put global captive_portal_detection_enabled 0
# Всегда использовать тёмную тему.
cmd uimode night yes
# Для побитового HDMI-звука выставить максимальную громкость Android; уровень меняется на ТВ через CEC.
cmd media_session volume --stream 3 --set 15 >/dev/null 2>&1

# TVBOX_SKIP_WIFI=1 позволяет повторно применить настройки приложений, не трогая уже сохранённую сеть.
if [ "${TVBOX_SKIP_WIFI:-0}" != 1 ] && [ ! -f $D/wifi.done ] && [ -f /vendor/etc/tvbox/wifi.env ]; then
    . /vendor/etc/tvbox/wifi.env
    cmd wifi set-wifi-enabled enabled
    sleep 8
    if cmd wifi connect-network "$SSID0" wpa2 "$PSK0" -r none >/dev/null 2>&1 || cmd wifi connect-network "$SSID0" wpa2 "$PSK0" >/dev/null; then
        touch $D/wifi.done
        echo "wifi: network added"
    else
        echo "wifi: connect-network failed"
    fi
    unset SSID0 PSK0
fi

for apk in /product/tvbox/apk/*.apk; do
    [ -f "$apk" ] || continue
    pkg=$(basename "$apk" .apk)
    # Не ставить с /product пакеты, которых нет в текущем комплекте образа.
    case "$pkg" in org.smarttube.stable|org.smarttube.beta|com.liskovsoft.smarttubetv|app.flicky|com.agateau.tinywheels.android|org.supertux.supertux2) continue;; esac
    if ! pm path "$pkg" >/dev/null 2>&1; then
        echo "install $pkg: $(pm install -r "$apk" 2>&1)"
    fi
done
# Миграция: снять с пользователя пакеты вне текущего комплекта образа.
for p in com.agateau.tinywheels.android org.supertux.supertux2 app.flicky org.smarttube.stable org.smarttube.beta com.liskovsoft.smarttubetv; do
    if pm path "$p" >/dev/null 2>&1; then pm uninstall --user 0 "$p"; fi
done
# Миграция: прежний сторонний файловый менеджер → штатный FileExploresky; снять пакеты и записи Obtainium.
for p in com.ghisler.android.TotalCommander com.ghisler.tcplugins.LAN com.ghisler.tcplugins.FTP \
         com.ghisler.tcplugins.SFTP com.ghisler.tcplugins.wifitransfer; do
    if pm path "$p" >/dev/null 2>&1; then echo "remove $p: $(pm uninstall --user 0 "$p" 2>&1)"; fi
    if [ -f "/sdcard/Android/data/dev.imranr.obtainium/files/app_data/$p.json" ]; then
        am force-stop dev.imranr.obtainium
        rm -f "/sdcard/Android/data/dev.imranr.obtainium/files/app_data/$p.json"
    fi
    rm -f "/sdcard/tvbox/obtainium-seed/$p.json"
done
appops set dev.imranr.obtainium REQUEST_INSTALL_PACKAGES allow
# Obtainium v1.7.4: getAppStorageDir()/app_data, один JSON на пакет.
# Добавлять только отсутствующие записи; не менять выбранные пользователем источники.
O=/sdcard/Android/data/dev.imranr.obtainium/files/app_data
# Миграция: убрать устаревшие записи Obtainium вне текущего комплекта.
for p in org.smarttube.stable org.smarttube.beta com.liskovsoft.smarttubetv; do
    rm -f "$O/$p.json"
done
if [ -f /product/tvbox/obtainium-apps.json ]; then
    cp /product/tvbox/obtainium-apps.json /sdcard/tvbox/obtainium-apps.json
fi
if pm path dev.imranr.obtainium >/dev/null 2>&1; then
    # Удалить только прежние записи собственных APK, сохранив сами приложения.
    for p in antivirus bootlog clean installer iptv links power; do
        if [ -f "$O/org.tvbox.$p.json" ]; then
            am force-stop dev.imranr.obtainium
            rm -f "$O/org.tvbox.$p.json"
        fi
    done
    for seed in /product/tvbox/obtainium-seed/*.json; do
        [ -f "$seed" ] || continue
        case "${seed##*/}" in org.tvbox.*.json) continue;; esac
        [ -e "$O/${seed##*/}" ] && continue
        # Остановить только Obtainium перед первой записью, не трогать плееры.
        if [ "${OBTAINIUM_STOPPED:-0}" != 1 ]; then
            am force-stop dev.imranr.obtainium
            mkdir -p "$O" || break
            OBTAINIUM_STOPPED=1
        fi
        cp "$seed" "$O/${seed##*/}.tmp" && mv "$O/${seed##*/}.tmp" "$O/${seed##*/}"
    done
    unset OBTAINIUM_STOPPED
fi
# VLC нужен полный доступ к файлам для локальных папок и USB-накопителей.
appops set org.videolan.vlc MANAGE_EXTERNAL_STORAGE allow
# Hypatia сканирует общие файлы пользователя.
appops set org.maintainteam.hypatia MANAGE_EXTERNAL_STORAGE allow
# «Журнал загрузки» читает /sdcard/tvbox/*.txt; без runtime-разрешения A12 возвращает EACCES.
pm grant org.tvbox.bootlog android.permission.READ_EXTERNAL_STORAGE 2>/dev/null
# «ТВ-каналы» записывает плейлист для VLC в /sdcard/tvbox/iptv-now.m3u, чтобы переключать CH+/CH−.
appops set org.tvbox.iptv MANAGE_EXTERNAL_STORAGE allow
# Штатный FileExploresky сохраняется как резервный системный менеджер общей памяти.
if pm path com.droidlogic.FileBrower >/dev/null 2>&1; then
    pm enable com.droidlogic.FileBrower >/dev/null 2>&1
    appops set com.droidlogic.FileBrower MANAGE_EXTERNAL_STORAGE allow 2>/dev/null
    appops set com.droidlogic.FileBrower LEGACY_STORAGE allow 2>/dev/null
    for perm in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE WRITE_MEDIA_STORAGE; do
        pm grant com.droidlogic.FileBrower android.permission.$perm 2>/dev/null
    done
else
    echo "filemanager: com.droidlogic.FileBrower not installed"
fi
# Основной «Файлы (root)»: UI остаётся изолированным Android-приложением, а полный доступ выполняет
# запущенный от root tvboxd через ограниченные uid приложения команды FS_*.
appops set org.tvbox.files MANAGE_EXTERNAL_STORAGE allow
pm grant org.tvbox.files android.permission.READ_EXTERNAL_STORAGE 2>/dev/null
pm grant org.tvbox.files android.permission.WRITE_EXTERNAL_STORAGE 2>/dev/null
# Первый boot: только что установленный APK может пропустить BOOT_COMPLETED
# или оставаться stopped до первого явного запуска. Готовим кэш без открытия Activity.
# Служба сама пропускает работу, если плейлист и схема индекса не изменились.
if pm path org.tvbox.iptv >/dev/null 2>&1; then
    am start-foreground-service --user 0 -n org.tvbox.iptv/.IndexOnBootService
fi
# Один раз выключить субтитры VLC по умолчанию; последующие настройки пользователя сохраняются.
V=/data/data/org.videolan.vlc/shared_prefs/org.videolan.vlc_preferences.xml
if pm path org.videolan.vlc >/dev/null 2>&1 && ! grep -q subtitle_preferred_language $V 2>/dev/null; then
    am force-stop org.videolan.vlc
    mkdir -p ${V%/*}
    { grep -v '</map>' $V 2>/dev/null || printf "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
      echo '    <string name="subtitle_preferred_language">none</string>'; echo '</map>'; } > $V.new && mv $V.new $V
    u=$(stat -c %u /data/data/org.videolan.vlc)
    chown $u:$u ${V%/*} $V; chmod 771 ${V%/*}; chmod 660 $V; restorecon -R ${V%/*}
    echo "vlc: subtitles off by default"
fi
# Один раз установить VLC сетевой буфер 3 секунды для IPTV и торрентов по Wi‑Fi; пользователь может его изменить.
if pm path org.videolan.vlc >/dev/null 2>&1 && ! grep -q network_caching_value $V 2>/dev/null; then
    am force-stop org.videolan.vlc
    mkdir -p ${V%/*}
    { grep -v '</map>' $V 2>/dev/null || printf "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
      echo '    <int name="network_caching_value" value="3000" />'; echo '    <string name="network_caching">3000</string>'
      echo '</map>'; } > $V.new && mv $V.new $V
    u=$(stat -c %u /data/data/org.videolan.vlc)
    chown $u:$u ${V%/*} $V; chmod 771 ${V%/*}; chmod 660 $V; restorecon -R ${V%/*}
    echo "vlc: network caching 3000 ms"
fi
# Выдать штатным приложениям необходимые разрешения заранее, чтобы запросы не появлялись на экране ТВ.
# Камера, геолокация, микрофон и телефон приложениям по умолчанию не выдаются.
g() { pm path $1 >/dev/null 2>&1 || return 0; shift_pkg=$1; shift; for perm in "$@"; do pm grant $shift_pkg android.permission.$perm 2>/dev/null; done; }
g org.videolan.vlc READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE BLUETOOTH_CONNECT
g ru.yourok.torrserve READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE
g org.maintainteam.hypatia READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE
pm path ru.yourok.torrserve >/dev/null 2>&1 && appops set ru.yourok.torrserve MANAGE_EXTERNAL_STORAGE allow
# Один раз выбрать VLC для TorrServe, чтобы убрать диалог выбора плеера (ключ player содержит пакет приложения).
TS=/data/data/ru.yourok.torrserve/shared_prefs/ru.yourok.torrserve_preferences.xml
if pm path ru.yourok.torrserve >/dev/null 2>&1 && pm path org.videolan.vlc >/dev/null 2>&1 && ! grep -q 'name="player"' $TS 2>/dev/null; then
    am force-stop ru.yourok.torrserve
    mkdir -p ${TS%/*}
    { grep -v '</map>' $TS 2>/dev/null || printf "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
      echo '    <string name="player">org.videolan.vlc</string>'; echo '</map>'; } > $TS.new && mv $TS.new $TS
    u=$(stat -c %u /data/data/ru.yourok.torrserve)
    chown $u:$u ${TS%/*} $TS; chmod 771 ${TS%/*}; chmod 660 $TS; restorecon -R ${TS%/*}
    echo "torrserve: player = VLC"
fi
# Назначить TV Launcher главным экраном и пропустить штатный мастер первого запуска.
pm path com.tvlauncher >/dev/null 2>&1 && cmd package set-home-activity com.tvlauncher/.MainActivity
# Преднастроить обе штатные галочки TV Launcher конфигурацией, без автоматизации UI:
# «Override TV Default Launcher» и «Kill Stock Launcher Background RAM».
LS=/data/data/com.tvlauncher/shared_prefs/launcher_settings.xml
if pm path com.tvlauncher >/dev/null 2>&1; then
    am force-stop com.tvlauncher
    mkdir -p "${LS%/*}"
    { grep -v -e '</map>' -e 'name="home_override_enabled"' -e 'name="suppress_stock_launcher"' "$LS" 2>/dev/null \
          || printf "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
      echo '    <boolean name="home_override_enabled" value="true" />'
      echo '    <boolean name="suppress_stock_launcher" value="true" />'
      echo '</map>'; } > "$LS.new" && mv "$LS.new" "$LS"
    u=$(stat -c %u /data/data/com.tvlauncher)
    chown "$u:$u" "${LS%/*}" "$LS"; chmod 771 "${LS%/*}"; chmod 660 "$LS"; restorecon -R "${LS%/*}"
    A11Y=com.tvlauncher/com.tvlauncher.TvHomeOverrideService
    ENABLED=$(settings get secure enabled_accessibility_services)
    [ "$ENABLED" = null ] && ENABLED=
    case ":$ENABLED:" in *":$A11Y:"*) :;; *) settings put secure enabled_accessibility_services "${ENABLED:+$ENABLED:}$A11Y";; esac
    settings put secure accessibility_enabled 1
    echo "tvlauncher: home override and stock RAM suppression configured"
fi
# Плитки TV Launcher. U+001E сохраняется как &#30; (AppManager.ORDER_DELIMITER проекта wiiguy/lightweight_androidtv_launcher).
# Сверить плитки один раз после чистой установки; дальнейшие изменения пользователя сохранять.
L=/data/data/com.tvlauncher/shared_prefs/selected_apps.xml
if pm path com.tvlauncher >/dev/null 2>&1 && [ ! -e "$D/launcher-tiles.initialized" ]; then
    # Атомарно записать настройки до остановки HOME; особенности запуска описаны в HANDOFF.md.
    OLD=$(sed -n 's:.*<string name="apps_order">\([^<]*\)</string>.*:\1:p' "$L" 2>/dev/null | head -n 1)
    ALLOWED="org.tvbox.iptv ru.yourok.torrserve org.tvbox.files org.tvbox.panadoniktube org.tvbox.links org.tvbox.installer com.android.tv.settings org.tvbox.clean org.tvbox.antivirus org.tvbox.power"
    T=""; EXTRA=""; N=0
    # Сохранить установленные функции и их порядок; удалить дубли и устаревшие плитки.
    for p in $(printf '%s' "$OLD" | sed 's/\&\#30;/ /g'); do
        case "$p" in com.agateau.tinywheels.android|org.supertux.supertux2|dev.imranr.obtainium) continue;; esac
        pm path "$p" >/dev/null 2>&1 || continue
        case " $(printf '%s' "$T" | sed 's/&#30;/ /g') $EXTRA " in *" $p "*) continue;; esac
        case " $ALLOWED " in *" $p "*) T="${T:+$T&#30;}$p"; N=$((N+1));; *) EXTRA="${EXTRA:+$EXTRA }$p";; esac
    done
    # Добавить отсутствующие штатные плитки в описанном порядке (по умолчанию 9; лаунчер поддерживает 14).
    for p in $ALLOWED; do
        pm path "$p" >/dev/null 2>&1 || continue
        case " $(printf '%s' "$T" | sed 's/&#30;/ /g') " in *" $p "*) ;; *)
            if [ "$N" -lt 14 ]; then T="${T:+$T&#30;}$p"; N=$((N+1)); fi;; esac
    done
    # После штатных функций сохранить не более одной пользовательской плитки.
    for p in $EXTRA; do
        case " $(printf '%s' "$T" | sed 's/&#30;/ /g') " in *" $p "*) ;; *) if [ "$N" -lt 14 ]; then T="${T:+$T&#30;}$p"; N=$((N+1)); fi;; esac
    done
    if [ "$T" != "$OLD" ] || [ ! -f "$L" ]; then
        mkdir -p "${L%/*}"
        if [ -f "$L" ]; then
            REPL=$(printf '%s' "$T" | sed 's/\&/\\\&/g')
            if grep -q '<string name="apps_order">' "$L"; then
                sed "s|<string name=\"apps_order\">[^<]*</string>|<string name=\"apps_order\">$REPL</string>|" "$L" > "$L.new"
            else
                sed "s|</map>|    <string name=\"apps_order\">$REPL</string>\n</map>|" "$L" > "$L.new"
            fi
        else
            printf "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"apps_order\">%s</string>\n</map>\n" "$T" > "$L.new"
        fi
        u=$(stat -c %u /data/data/com.tvlauncher)
        chown "$u:$u" "${L%/*}" "$L.new"; chmod 771 "${L%/*}"; chmod 660 "$L.new"; mv "$L.new" "$L"; restorecon -R "${L%/*}"
        echo "tvlauncher: repaired tile order ($N installed tiles)"
        am force-stop com.tvlauncher
        am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
    fi
    touch "$D/launcher-tiles.initialized"
fi

# Перенести журнал загрузки внутрь диагностики и вернуть плитку антивируса без сброса порядка пользователя.
if pm path com.tvlauncher >/dev/null 2>&1 && [ ! -e "$D/launcher-diagnostics-migrated" ] && [ -f "$L" ]; then
    OLD=$(sed -n 's:.*<string name="apps_order">\([^<]*\)</string>.*:\1:p' "$L" 2>/dev/null | head -n 1)
    T=""; SEEN=" "
    for p in $(printf '%s' "$OLD" | sed 's/\&#30;/ /g'); do
        [ "$p" = org.tvbox.bootlog ] && continue
        pm path "$p" >/dev/null 2>&1 || continue
        case "$SEEN" in *" $p "*) continue;; esac
        T="${T:+$T&#30;}$p"; SEEN="$SEEN$p "
    done
    for p in org.tvbox.clean org.tvbox.antivirus; do
        pm path "$p" >/dev/null 2>&1 || continue
        case "$SEEN" in *" $p "*) continue;; esac
        T="${T:+$T&#30;}$p"; SEEN="$SEEN$p "
    done
    if [ "$T" != "$OLD" ]; then
        REPL=$(printf '%s' "$T" | sed 's/\&/\\\&/g')
        sed "s|<string name=\"apps_order\">[^<]*</string>|<string name=\"apps_order\">$REPL</string>|" "$L" > "$L.new"
        u=$(stat -c %u /data/data/com.tvlauncher)
        chown "$u:$u" "$L.new"; chmod 660 "$L.new"; mv "$L.new" "$L"; restorecon "$L"
        am force-stop com.tvlauncher
        am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
        echo "tvlauncher: moved boot log into diagnostics and restored antivirus tile"
    fi
    touch "$D/launcher-diagnostics-migrated"
fi
# Журнал загрузки открывается из плитки «Производительность и диагностика».
# Удалить отдельную плитку VLC из прежних раскладок: VLC остаётся плеером для IPTV и TorrServe.
if pm path com.tvlauncher >/dev/null 2>&1 && [ ! -e "$D/launcher-vlc-tile-removed" ] && [ -f "$L" ]; then
    OLD=$(sed -n 's:.*<string name="apps_order">\([^<]*\)</string>.*:\1:p' "$L" 2>/dev/null | head -n 1)
    T=""; CHANGED=0
    for p in $(printf '%s' "$OLD" | sed 's/\&#30;/ /g'); do
        if [ "$p" = org.videolan.vlc ]; then CHANGED=1; continue; fi
        T="${T:+$T&#30;}$p"
    done
    if [ "$CHANGED" = 1 ]; then
        REPL=$(printf '%s' "$T" | sed 's/\&/\\\&/g')
        sed "s|<string name=\"apps_order\">[^<]*</string>|<string name=\"apps_order\">$REPL</string>|" "$L" > "$L.new"
        u=$(stat -c %u /data/data/com.tvlauncher)
        chown "$u:$u" "$L.new"; chmod 660 "$L.new"; mv "$L.new" "$L"; restorecon "$L"
        am force-stop com.tvlauncher
        am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
        echo "tvlauncher: removed the separate VLC tile"
    fi
    touch "$D/launcher-vlc-tile-removed"
fi
# Obtainium запускается из пункта «Обновления приложений» внутри плитки «Установка».
if pm path com.tvlauncher >/dev/null 2>&1 && [ ! -e "$D/launcher-obtainium-integrated" ] && [ -f "$L" ]; then
    OLD=$(sed -n 's:.*<string name="apps_order">\([^<]*\)</string>.*:\1:p' "$L" 2>/dev/null | head -n 1)
    T=""; CHANGED=0
    for p in $(printf '%s' "$OLD" | sed 's/\&#30;/ /g'); do
        if [ "$p" = dev.imranr.obtainium ]; then CHANGED=1; continue; fi
        T="${T:+$T&#30;}$p"
    done
    if [ "$CHANGED" = 1 ]; then
        REPL=$(printf '%s' "$T" | sed 's/\&/\\\&/g')
        sed "s|<string name=\"apps_order\">[^<]*</string>|<string name=\"apps_order\">$REPL</string>|" "$L" > "$L.new"
        u=$(stat -c %u /data/data/com.tvlauncher)
        chown "$u:$u" "$L.new"; chmod 660 "$L.new"; mv "$L.new" "$L"; restorecon "$L"
        am force-stop com.tvlauncher
        am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
        echo "tvlauncher: moved Obtainium access into the installer tile"
    fi
    touch "$D/launcher-obtainium-integrated"
fi
# Миграция: прежняя плитка клиента обновлений → Obtainium, позиция сохраняется.
L=/data/data/com.tvlauncher/shared_prefs/selected_apps.xml
if pm path com.tvlauncher >/dev/null 2>&1 && [ ! -e "$D/launcher-flicky-removed" ] && [ -f "$L" ]; then
    OLD=$(sed -n 's:.*<string name="apps_order">\([^<]*\)</string>.*:\1:p' "$L" 2>/dev/null | head -n 1)
    T=""; N=" "
    for p in $(printf '%s' "$OLD" | sed 's/\&\#30;/ /g'); do
        [ "$p" = app.flicky ] && p=dev.imranr.obtainium
        pm path "$p" >/dev/null 2>&1 || continue
        case "$N" in *" $p "*) continue;; esac
        T="${T:+$T&#30;}$p"; N="$N$p "
    done
    if [ "$T" != "$OLD" ]; then
        REPL=$(printf '%s' "$T" | sed 's/\&/\\\&/g')
        sed "s|<string name=\"apps_order\">[^<]*</string>|<string name=\"apps_order\">$REPL</string>|" "$L" > "$L.new"
        u=$(stat -c %u /data/data/com.tvlauncher)
        chown "$u:$u" "${L%/*}" "$L.new"; chmod 771 "${L%/*}"; chmod 660 "$L.new"
        mv "$L.new" "$L"; restorecon -R "${L%/*}"
        am force-stop com.tvlauncher
        am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
        echo "tvlauncher: replaced legacy update-client tile with Obtainium"
    fi
    touch "$D/launcher-flicky-removed"
fi
# Плитка «Файлы (root)» заменяет на своём месте FileExploresky или прежний сторонний ФМ;
# если их не было — добавляется после TorrServe. Новый marker мигрирует уже настроенные приставки.
FM=org.tvbox.files
if pm path com.tvlauncher >/dev/null 2>&1 && pm path $FM >/dev/null 2>&1 \
        && [ ! -e "$D/launcher-root-filemanager-tile" ] && [ -f "$L" ]; then
    OLD=$(sed -n 's:.*<string name="apps_order">\([^<]*\)</string>.*:\1:p' "$L" 2>/dev/null | head -n 1)
    T=""; N=" "; C=0
    case " $(printf '%s' "$OLD" | sed 's/\&#30;/ /g') " in *" $FM "*) PLACED=1;; *) PLACED=0;; esac
    for p in $(printf '%s' "$OLD" | sed 's/\&#30;/ /g'); do
        case "$p" in com.ghisler.*|com.droidlogic.FileBrower) [ "$PLACED" = 1 ] && continue; p=$FM; PLACED=1;; esac
        case "$N" in *" $p "*) continue;; esac
        T="${T:+$T&#30;}$p"; N="$N$p "; C=$((C+1))
        if [ "$p" = ru.yourok.torrserve ] && [ "$PLACED" = 0 ] \
                && ! printf '%s' "$OLD" | grep -q -e 'com\.ghisler\.' -e 'com\.droidlogic\.FileBrower'; then
            T="$T&#30;$FM"; N="$N$FM "; C=$((C+1)); PLACED=1
        fi
    done
    if [ "$PLACED" = 0 ] && [ "$C" -lt 14 ]; then T="${T:+$T&#30;}$FM"; fi
    if [ "$T" != "$OLD" ]; then
        REPL=$(printf '%s' "$T" | sed 's/\&/\\\&/g')
        sed "s|<string name=\"apps_order\">[^<]*</string>|<string name=\"apps_order\">$REPL</string>|" "$L" > "$L.new"
        u=$(stat -c %u /data/data/com.tvlauncher)
        chown "$u:$u" "$L.new"; chmod 660 "$L.new"; mv "$L.new" "$L"; restorecon "$L"
        am force-stop com.tvlauncher
        am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
        echo "tvlauncher: root-backed file manager tile"
    fi
    touch "$D/launcher-root-filemanager-tile"
fi
pm disable com.mbx.settingsmbox/.OobeActivity >/dev/null 2>&1
# Показать поверх экрана запуска краткую сводку ресурсов с временными метками; TV Launcher остаётся HOME-приложением.
/vendor/bin/tvbox-startup-summary.sh &
# Структурированное событие для tvboxd: очередь events-in, служба читает её при старте и размещает в events.jsonl.
mkdir -p /data/vendor/tvbox/events-in
printf 'boot_complete firstboot stage=done\n' > /data/vendor/tvbox/events-in/001-firstboot.event
echo "done"
