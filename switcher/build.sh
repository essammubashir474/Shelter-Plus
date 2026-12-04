#!/bin/bash
# Builds the Shelter Plus Switcher APK without gradle (see the signing note below).
# Usage: bash build.sh    Output: out/shelter-plus-switcher.apk
set -euo pipefail
cd "$(dirname "$0")"
SDK="C:/Users/essam/AppData/Local/Android/Sdk"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-35/android.jar"
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
APK=out/shelter-plus-switcher.apk

rm -rf out && mkdir -p out/gen out/classes out/dex

# Resources: compile, then link with the manifest (also writes R.java)
"$BT/aapt2.exe" compile --dir res -o out/res.zip
"$BT/aapt2.exe" link -o out/base.apk -I "$JAR" --manifest AndroidManifest.xml --java out/gen out/res.zip

# Code
"$JAVA_HOME/bin/javac" -source 11 -target 11 -Xlint:-options -encoding UTF-8 \
    -classpath "$JAR" -d out/classes $(find src out/gen -name '*.java')
"$BT/d8.bat" --release --min-api 24 --lib "$JAR" --output out/dex $(find out/classes -name '*.class')

# Package, align, sign
cp out/base.apk out/unsigned.apk
(cd out/dex && "$JAVA_HOME/bin/jar" uf ../unsigned.apk classes.dex)
"$BT/zipalign.exe" -f -p 4 out/unsigned.apk out/aligned.apk
# With ../keystore.properties (the same file the app's release build uses) the helper is signed
# with the Shelter Plus key; otherwise with the debug key. SIGN=debug forces the debug key.
PROPS="../keystore.properties"
if [ -f "$PROPS" ] && [ "${SIGN:-release}" != "debug" ]; then
    prop() { grep "^$1=" "$PROPS" | head -1 | cut -d= -f2- | tr -d '\r'; }
    export SW_KS_PASS="$(prop storePassword)" SW_KEY_PASS="$(prop keyPassword)"
    "$BT/apksigner.bat" sign --ks "$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" \
        --ks-pass env:SW_KS_PASS --key-pass env:SW_KEY_PASS --out "$APK" out/aligned.apk
    unset SW_KS_PASS SW_KEY_PASS
else
    "$BT/apksigner.bat" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android \
        --out "$APK" out/aligned.apk
fi
"$BT/apksigner.bat" verify "$APK"
echo "built $APK"
