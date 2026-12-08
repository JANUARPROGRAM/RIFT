#!/bin/sh
# Mengompilasi dan menjalankan bagian murni-JVM RIFT (protocol, network, validator) tanpa Android SDK.
# Gradle (./gradlew test) tetap menjadi jalur resmi; skrip ini untuk lingkungan tanpa Android SDK.
# Kebutuhan: kotlinc 2.x, JDK 17+, junit4.jar dan hamcrest-core.jar (mis. paket apt junit4).
set -eu
cd "$(dirname "$0")/.."

KOTLINC=${KOTLINC:-kotlinc}
JUNIT=${JUNIT_JAR:-/usr/share/java/junit4.jar}
HAMCREST=${HAMCREST_JAR:-/usr/share/java/hamcrest-core.jar}
OUT=${OUT:-build/jvm-check}
# stdlib Kotlin ikut di distribusi kotlinc; dibutuhkan di classpath saat menjalankan tes.
STDLIB=${KOTLIN_STDLIB_JAR:-$(dirname "$(command -v "$KOTLINC")")/../lib/kotlin-stdlib.jar}
M=app/src/main/java/com/rift
T=app/src/test/java/com/rift

MAIN="$M/core/RiftError.kt $M/network/TcpConnector.kt $M/storage/ConnectionValidator.kt $(find $M/protocol $M/framebuffer -name '*.kt')"
TEST="$(find $T/jvmtesting $T/protocol $T/network $T/framebuffer -name '*.kt') $T/storage/ConnectionValidatorTest.kt"
CLASSES=$( (cd $T && find protocol network framebuffer -name "*Test.kt"; echo storage/ConnectionValidatorTest.kt) \
  | sed 's/\.kt$//; s#/#.#g; s/^/com.rift./' | sort | tr '\n' ' ')

rm -rf "$OUT"; mkdir -p "$OUT"
echo "== kompilasi =="
# shellcheck disable=SC2086
$KOTLINC -jvm-target 17 -Werror -cp "$JUNIT:$HAMCREST" -d "$OUT" $MAIN $TEST
# Opsional: kompilasi kode Android yang hanya memakai framework (tanpa AndroidX) terhadap android.jar.
# Contoh: ANDROID_JAR=$ANDROID_HOME/platforms/android-35/android.jar tools/jvm-check.sh
if [ -n "${ANDROID_JAR:-}" ]; then
  COROUTINES=${KOTLIN_COROUTINES_JAR:-$(dirname "$(command -v "$KOTLINC")")/../lib/kotlinx-coroutines-core-jvm.jar}
  echo "== kompilasi kode Android berbasis framework =="
  # shellcheck disable=SC2086
  $KOTLINC -jvm-target 17 -Werror -cp "$ANDROID_JAR:$COROUTINES" -d "$OUT/android" \
    $M/core/RiftError.kt $M/core/DispatcherProvider.kt $M/storage/SecretCipher.kt \
    $M/storage/KeystoreSecretCipher.kt $M/storage/ConnectionProfile.kt $M/storage/ProfileRepository.kt
fi
echo "== tes: $CLASSES"
# shellcheck disable=SC2086
java -cp "$OUT:$JUNIT:$HAMCREST:$STDLIB" org.junit.runner.JUnitCore $CLASSES
