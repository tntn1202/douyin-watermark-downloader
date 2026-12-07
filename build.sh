#!/bin/bash
# 手动构建流水线（不用 Gradle）：aapt2（顺带生成 R.java）→ javac → d8 → zipalign → apksigner
set -e
export TMPDIR=${TMPDIR:-$HOME/workspace/tmp}
JDK=$HOME/workspace/tools/jdk
SDK=$HOME/workspace/tools/android-sdk
BT=$SDK/android-14            # build-tools 34.0.0 解压目录
AJAR=$SDK/android-34/android.jar
export JAVA_HOME=$JDK
export PATH=$JDK/bin:$PATH
ROOT=$HOME/workspace/tools/douyin-apk
cd "$ROOT"
mkdir -p build/classes build/dex
rm -rf build/gen

echo "[1/6] aapt2 编译资源并链接（同时生成 R.java，代码里的 R.drawable 靠它）"
$BT/aapt2 compile --dir src/res -o build/res.zip
$BT/aapt2 link -o build/unsigned.apk -I "$AJAR" --manifest src/AndroidManifest.xml \
    --java build/gen build/res.zip

echo "[2/6] javac"
$JDK/bin/javac -encoding UTF-8 -source 8 -target 8 -cp "$AJAR" \
    -d build/classes src/com/amani/douyindl/MainActivity.java \
    src/com/amani/douyindl/PlayerActivity.java \
    $(find build/gen -name 'R.java')

echo "[3/6] d8"
$BT/d8 --min-api 26 --output build/dex \
    build/classes/com/amani/douyindl/MainActivity.class \
    'build/classes/com/amani/douyindl/MainActivity$ParseResult.class' \
    $(find build/classes -name '*.class' ! -name 'MainActivity.class' ! -name 'MainActivity$ParseResult.class')

echo "[4/6] 塞入 classes.dex 并对齐"
(cd build/dex && zip -q ../unsigned.apk classes.dex)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk

echo "[5/6] 生成调试密钥并签名"
if [ ! -f build/debug.keystore ]; then
  $JDK/bin/keytool -genkeypair -keystore build/debug.keystore \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=Amani, O=Personal, C=CN" 2>/dev/null
fi
$BT/apksigner sign --ks build/debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out douyin-dl.apk build/aligned.apk

echo "[6/6] 校验"
$BT/apksigner verify --print-certs douyin-dl.apk
$BT/aapt2 dump badging douyin-dl.apk | head -8
ls -la douyin-dl.apk
