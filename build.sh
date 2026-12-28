#!/bin/sh
# Compila y firma el APK. Requiere en Ubuntu/Debian:
#   aapt apksigner zipalign dalvik-exchange libandroid-23-java default-jdk
# y, junto a este archivo, firma.keystore y firma.clave (no están en el repo).
set -e
cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build && mkdir -p build/gen build/classes build/stubs
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$JAR" -F build/base.apk
# stubs: clases de Android 9 que faltan en android-23; solo para compilar
javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 -bootclasspath "$JAR" -d build/stubs $(find stubs -name '*.java')
javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 -bootclasspath "$JAR" -cp build/stubs -d build/classes $(find src build/gen -name '*.java')
dalvik-exchange --dex --output=build/classes.dex build/classes
(cd build && aapt add base.apk classes.dex >/dev/null)
zipalign -f 4 build/base.apk build/aligned.apk
apksigner sign --ks firma.keystore --ks-pass file:firma.clave --out build/ControlTV.apk build/aligned.apk
apksigner verify --verbose --min-sdk-version 23 build/ControlTV.apk
