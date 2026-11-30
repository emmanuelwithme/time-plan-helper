#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
if [[ -z $sdk ]]; then
    echo 'Set ANDROID_SDK_ROOT to an Android SDK with platform 36 and build-tools 36.0.0.' >&2
    exit 1
fi
tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-36/android.jar"
javac_bin=${JAVAC:-javac}
kotlinc_bin=${KOTLINC:-kotlinc}
: "${R8_JAR:?Set R8_JAR to the path of the R8 9.5.34 jar for Kotlin 2.4 support.}"
if [[ -n ${KOTLIN_STDLIB:-} ]]; then
    stdlib=$KOTLIN_STDLIB
else
    compiler="$(command -v "$kotlinc_bin")"
    stdlib="$(dirname "$(realpath "$compiler")")/../lib/kotlin-stdlib.jar"
fi
keystore=${DAYPLAN_KEYSTORE:-"$PWD/build/dayplan-test.jks"}
mkdir -p build/classes build/gen build/dex
if [[ ! -f $keystore ]]; then
    keytool -genkeypair -keystore "$keystore" -storepass android -keypass android \
        -alias dayplan -dname 'CN=Day Plan Test' -keyalg RSA -keysize 2048 -validity 10000
fi
main=app/src/main
"$tools/aapt2" compile --dir "$main/res" -o build/resources.zip
"$tools/aapt2" link -I "$platform" --manifest "$main/AndroidManifest.xml" \
    --java build/gen -o build/resources.apk build/resources.zip
find "$main/java" build/gen -name '*.java' | LC_ALL=C sort > build/sources.txt
"$kotlinc_bin" "$main/kotlin" "$main/java" build/gen -jvm-target 1.8 -no-stdlib -no-reflect \
    -classpath "$platform:$stdlib" -d build/classes
"$javac_bin" -encoding UTF-8 --release 8 -cp "$platform:$stdlib:build/classes" -d build/classes @build/sources.txt
jar cf build/classes.jar -C build/classes .
java -cp "$R8_JAR" com.android.tools.r8.D8 --min-api 26 --lib "$platform" --output build/dex build/classes.jar "$stdlib"
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q -0 ../unsigned.apk classes*.dex)
"$tools/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias dayplan \
    --ks-pass pass:android --key-pass pass:android --out build/DayPlan.apk build/aligned.apk
"$tools/apksigner" verify build/DayPlan.apk
