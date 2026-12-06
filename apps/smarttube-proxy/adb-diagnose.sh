#!/bin/bash
set -euo pipefail
if [[ $# != 1 && ( $# != 3 || ${2:-} != --install ) ]]; then
    echo "Использование: bash adb-diagnose.sh SERIAL [--install APK]"
    exit 2
fi
apk=${3:-}
if [[ -n "$apk" && ! -f "$apk" ]]; then exit 2; fi
umask 077
A=(adb -s "$1")
private=$(mktemp -d)
remote="/data/local/tmp/proxy-diagnostic-${private##*.}"
printf 'serial=%s\n' "$1" > "$private/session"
if ! "${A[@]}" get-state > "$private/state" 2>&1 || ! grep -qx device "$private/state"; then
    echo "ADB недоступен. Приватный протокол: $private"
    exit 1
fi

cat > "$private/collect.sh" <<'REMOTE'
#!/system/bin/sh
set -eu
umask 077
base=$1
phase=$2
work=$base/$phase
mkdir -p "$work"
capture() {
    label=$1
    shift
    "$@" > "$work/$label" 2>> "$work/errors" || echo "$label: failed" >> "$work/errors"
}
capture metadata sh -c 'date -u; cat /proc/sys/kernel/random/boot_id /proc/uptime; getprop ro.tvbox.release'
capture dmesg dmesg
capture logcat logcat -d -b all -v threadtime
capture perf env CLASSPATH=/system/framework/tvboxd.jar /system/bin/app_process /system/bin org.tvbox.daemon.Main perf
capture network sh -c 'ip route; ip -6 route; ss -ltn'
for file in /cache/tvbox /data/vendor/tvbox /data/local/traces /data/vendor/logs \
    /data/user/0/org.tvbox.clean/files/performance-history.csv; do
    label=$(echo "$file" | tr / _)
    if [ -e "$file" ]; then
        cp -R "$file" "$work/$label" 2>> "$work/errors" || echo "$label: failed" >> "$work/errors"
    else
        echo "$label: missing" >> "$work/errors"
    fi
done
tar -cf "$base/$phase.tar" -C "$work" .
sha256sum "$base/$phase.tar"
# Разрешаем чтение только UID shell для одного adb pull.
chown 2000 "$base" "$base/$phase.tar"
REMOTE

snapshot() {
    local phase=$1 expected actual
    "${A[@]}" shell mkdir -m 700 "$remote" >> "$private/adb" 2>&1 || :
    "${A[@]}" push "$private/collect.sh" "$remote/collect.sh" >> "$private/adb" 2>&1 || return 1
    "${A[@]}" shell su 0 sh "$remote/collect.sh" "$remote" "$phase" > "$private/$phase.sha" 2>> "$private/adb" || return 1
    "${A[@]}" pull "$remote/$phase.tar" "$private/$phase.tar" >> "$private/adb" 2>&1 || return 1
    chmod 600 "$private/$phase.tar"
    read -r expected _ < "$private/$phase.sha"
    actual=$(sha256sum "$private/$phase.tar")
    test "$expected" = "${actual%% *}" || return 1
    tar -xOf "$private/$phase.tar" ./errors > "$private/$phase.errors" || return 1
}
trap '"${A[@]}" shell su 0 rm -rf "$remote" >> "$private/adb" 2>&1 || echo "Не удалось удалить временный архив на приставке."' EXIT
if ! snapshot before; then
    echo "Начальный снимок неполный. Приватный протокол: $private"
    exit 1
fi

install_failed=false
if [[ -n "$apk" ]]; then
    if "${A[@]}" install -r "$apk" > "$private/install" 2>&1; then
        echo "Package Manager принял APK."
    else
        install_failed=true
        echo "Установка APK завершилась ошибкой. Приватный протокол: $private"
    fi
fi
for p in ro.build.version.release ro.build.version.sdk ro.product.cpu.abilist sys.boot_completed; do
    value=$("${A[@]}" shell getprop "$p" 2>> "$private/adb") || value=unknown
    printf '%s=%s\n' "$p" "$value"
done
"${A[@]}" shell pm path org.tvbox.smarttubeproxy > "$private/package" 2>> "$private/adb" || :
if grep -q '^package:' "$private/package"; then
    echo "APK установлен."
else
    echo "Установка APK через ADB не подтверждена."
fi
"${A[@]}" shell ss -ltn > "$private/listeners" 2>> "$private/adb" || :
if awk '$4 ~ /:18080$/ {seen++; if ($4 != "127.0.0.1:18080") bad++} END {exit !(seen && !bad)}' "$private/listeners"; then
    echo "Шлюз слушает только 127.0.0.1:18080."
else
    echo "Loopback-привязка порта 18080 не подтверждена."
fi
if ! snapshot after; then
    echo "Итоговый снимок неполный. Приватный протокол: $private"
    exit 1
fi
if [[ -s "$private/before.errors" || -s "$private/after.errors" ]]; then
    echo "Часть журналов недоступна. Сверенные архивы и причины: $private"
else
    echo "Сверенные архивы до и после проверки: $private"
fi

if [[ "$install_failed" == true ]]; then exit 1; fi
