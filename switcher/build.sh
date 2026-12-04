#!/bin/bash
# Builds the Shelter Plus Switcher APK without gradle, signed with the debug key.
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
"$BT/apksigner.bat" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android \
    --out "$APK" out/aligned.apk
"$BT/apksigner.bat" verify "$APK"
echo "built $APK"
