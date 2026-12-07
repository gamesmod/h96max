#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
test -n "$sdk"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac --release 8 -encoding UTF-8 -classpath "$sdk/platforms/android-32/android.jar" \
    -d "$work" src/org/tvbox/smarttubeproxy/*.java src/org/tvbox/tubetransport/*.java tests/ProxyNetworkTest.java
keytool -genkeypair -alias test-tls -keyalg RSA -keysize 2048 -validity 2     -dname CN=www.youtube.com -ext SAN=dns:www.youtube.com -storetype PKCS12     -keystore "$work/test-tls.p12" -storepass test-only >/dev/null 2>&1
java -cp "$work" org.tvbox.smarttubeproxy.ProxyNetworkTest "$work/test-tls.p12"
