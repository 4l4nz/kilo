#!/usr/bin/env bash
# Kilo's release signing (docs/release-signing.md).
#
#   scripts/beta.sh init-key   once per project: creates the release key, keeps its password in the
#                              macOS Keychain and writes the rotation lineage from the old debug key
#   scripts/beta.sh build      builds the beta APK and signs it with the release key
set -euo pipefail
cd "$(dirname "$0")/.."

KEYSTORE="${KILO_KEYSTORE:-$HOME/.kilo/release.jks}"
ALIAS=kilo
KEYCHAIN_SERVICE=kilo-release-keystore
LINEAGE=signing/kilo.lineage
DEBUG_KEYSTORE="$HOME/.android/debug.keystore"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' local.properties)}"
BUILD_TOOLS="$SDK/build-tools/$(ls "$SDK/build-tools" | tail -1)"
APKSIGNER="$BUILD_TOOLS/apksigner"

die() { echo "$*" >&2; exit 1; }

init_key() {
    [ ! -e "$KEYSTORE" ] || die "已经有正式密钥：${KEYSTORE}。不要重新生成，否则测试者都得卸载重装。"
    [ ! -e "$LINEAGE" ] || die "已经有 ${LINEAGE}，它对应的是已有的正式密钥。"
    [ -f "$DEBUG_KEYSTORE" ] || die "找不到这台 Mac 的调试密钥 ${DEBUG_KEYSTORE}，旧版就是用它签的。"

    echo "给正式密钥设一个密码（至少 8 位，建议用 1Password 生成）。"
    read -rs -p "密码：" pass; echo
    read -rs -p "再输一遍：" again; echo
    [ "$pass" = "$again" ] || die "两次输入不一致。"
    [ "${#pass}" -ge 8 ] || die "密码太短。"
    export KILO_KS_PASS="$pass"

    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -alias "$ALIAS" \
        -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Kilo" \
        -storepass:env KILO_KS_PASS -keypass:env KILO_KS_PASS
    chmod 600 "$KEYSTORE"

    security add-generic-password -U -a "$ALIAS" -s "$KEYCHAIN_SERVICE" -l "Kilo release keystore" -w "$pass"

    # The debug key vouches for the release key, so phones running a debug-signed Kilo accept the
    # new APK as an update and keep their data. Rollback lets debug builds still install over a
    # release-signed Kilo on the test phones; take it back before the public beta (see the doc).
    mkdir -p "$(dirname "$LINEAGE")"
    "$APKSIGNER" rotate --out "$LINEAGE" \
        --old-signer --ks "$DEBUG_KEYSTORE" --ks-pass pass:android --ks-key-alias androiddebugkey --set-rollback true \
        --new-signer --ks "$KEYSTORE" --ks-pass env:KILO_KS_PASS --ks-key-alias "$ALIAS"

    echo
    echo "完成。密码已存进钥匙串（${KEYCHAIN_SERVICE}），签名历史写在 ${LINEAGE}。"
    echo "现在把 $KEYSTORE 和密码一起备份到 1Password。丢了它，以后的版本就无法覆盖安装。"
}

build() {
    [ -f "$KEYSTORE" ] || die "找不到正式密钥 ${KEYSTORE}，先运行 scripts/beta.sh init-key。"
    [ -f "$LINEAGE" ] || die "找不到签名历史 ${LINEAGE}。"
    if [ -z "${KILO_KS_PASS:-}" ]; then
        KILO_KS_PASS="$(security find-generic-password -a "$ALIAS" -s "$KEYCHAIN_SERVICE" -w)" ||
            die "钥匙串里没有 ${KEYCHAIN_SERVICE}。"
    fi
    export KILO_KS_PASS

    ./gradlew :androidApp:assembleBeta

    local dir=androidApp/build/outputs/apk/beta
    local version
    version="$(python3 -I -c 'import json, sys; print(json.load(open(sys.argv[1]))["elements"][0]["versionName"])' "$dir/output-metadata.json")"
    local out="$dir/kilo-$version.apk"

    # v3 only: minSdk is 28, where every phone checks v3 and its lineage, so the debug key isn't
    # needed any more (v1/v2 would have to be signed by the oldest key in the lineage).
    "$APKSIGNER" sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass env:KILO_KS_PASS \
        --lineage "$LINEAGE" --rotation-min-sdk-version 28 \
        --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true --v4-signing-enabled false \
        --out "$out" "$dir/androidApp-beta-unsigned.apk"
    "$APKSIGNER" verify -v --print-certs "$out" | grep -E "^Verified using v3|^Number of signers|certificate SHA-256" || true
    "$APKSIGNER" verify "$out"

    echo
    echo "$out ($(du -h "$out" | cut -f1 | tr -d ' '))"
}

case "${1:-}" in
    init-key) init_key ;;
    build) build ;;
    *) die "用法：scripts/beta.sh init-key | build" ;;
esac
