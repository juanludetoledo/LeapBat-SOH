#!/bin/bash
# Compila sin Gradle. En Ubuntu: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-21-jdk
set -e; cd "$(dirname "$0")"; J=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf out; mkdir -p out/c
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$J" -d out/c $(find src -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/c
# "compilar.sh coche" genera la versión de pruebas con un ID de la lista del coche
ID=com.juanlu.leapbat; S=""; [ "$1" = coche ] && { ID=net.vonforst.evmap; S=-coche; }
aapt package -f --rename-manifest-package $ID -M AndroidManifest.xml -S res -A assets -I "$J" -F out/a.apk
(cd out && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 out/a.apk out/b.apk
apksigner sign --ks firma/leapbat.jks --ks-pass file:firma/clave.txt --out LeapBat-SOH-v0.20$S.apk out/b.apk
rm -rf out LeapBat-SOH-v0.20$S.apk.idsig; apksigner verify -v LeapBat-SOH-v0.20$S.apk | head -4
