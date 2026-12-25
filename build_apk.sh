#!/bin/bash
# 迅雷下载加速器（安卓版）命令行打包脚本：aapt2 + javac + d8 + zipalign + apksigner，不需要 Gradle / Android Studio。
# 用法：JAVA_HOME=/path/to/jdk17 ANDROID_SDK=/path/to/android-sdk ./build_apk.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
MAIN="$ROOT/app/src/main"
SDK="${ANDROID_SDK:-/home/user/android-sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
JAVA_HOME="${JAVA_HOME:-/home/user/jdk/jdk-17.0.21.1+2}"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
JAVAC="$JAVA_HOME/bin/javac"
KEYTOOL="$JAVA_HOME/bin/keytool"

BUILD="$ROOT/build"
OUT_DIR="$ROOT/apk"
KEYSTORE="$ROOT/keystore/xldl.keystore"
KS_PASS="xldl123456"
KEY_ALIAS="xldl"
OUT_APK="$OUT_DIR/BX下载-v5.8.apk"

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$OUT_DIR"

echo "[1/7] 编译资源 (aapt2 compile)"
"$BT/aapt2" compile --dir "$MAIN/res" -o "$BUILD/res.zip"

echo "[2/7] 链接资源 + 生成 R.java (aapt2 link)"
"$BT/aapt2" link -o "$BUILD/base.apk" \
  -I "$PLATFORM" \
  --manifest "$MAIN/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  "$BUILD/res.zip" \
  --auto-add-overlay

echo "[3/7] 编译 Java 源码 (javac)"
find "$MAIN/java" "$BUILD/gen" -name "*.java" > "$BUILD/sources.txt"
# core-lambda-stubs.jar 提供 LambdaMetafactory 的编译期存根，让 javac 能编译 lambda（运行时由 d8 脱糖）
"$JAVAC" -encoding UTF-8 -source 1.8 -target 1.8 -Xlint:-options \
  -bootclasspath "$PLATFORM:$BT/core-lambda-stubs.jar" -classpath "$PLATFORM" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "[4/7] 转 dex (d8)"
(cd "$BUILD/classes" && jar cf "$BUILD/classes.jar" .)
"$BT/d8" --release --lib "$PLATFORM" --min-api 26 --output "$BUILD/dex" "$BUILD/classes.jar"

echo "[5/7] 把 classes.dex 打进 APK 并对齐 (zipalign)"
(cd "$BUILD/dex" && zip -q -j "$BUILD/base.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$BUILD/base.apk" "$BUILD/aligned.apk"

echo "[6/7] 签名 (apksigner)"
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=DouJiao, OU=Personal, O=DouJiao, L=Nanyang, ST=Henan, C=CN"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v4-signing-enabled false --out "$OUT_APK" "$BUILD/aligned.apk"

echo "[7/7] 校验"
"$BT/apksigner" verify --verbose "$OUT_APK" | head -8
"$BT/aapt2" dump badging "$OUT_APK" | head -6
ls -lh "$OUT_APK"
echo "完成：$OUT_APK"