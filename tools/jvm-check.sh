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

MAIN="$M/core/RiftError.kt $M/network/TcpConnector.kt $M/storage/ConnectionValidator.kt $(find $M/protocol -name '*.kt')"
TEST="$(find $T/jvmtesting $T/protocol $T/network -name '*.kt') $T/storage/ConnectionValidatorTest.kt"
CLASSES=$( (cd $T && find protocol network -name '*Test.kt'; echo storage/ConnectionValidatorTest.kt) \
  | sed 's/\.kt$//; s#/#.#g; s/^/com.rift./' | sort | tr '\n' ' ')

rm -rf "$OUT"; mkdir -p "$OUT"
echo "== kompilasi =="
# shellcheck disable=SC2086
$KOTLINC -jvm-target 17 -Werror -cp "$JUNIT:$HAMCREST" -d "$OUT" $MAIN $TEST
echo "== tes: $CLASSES"
# shellcheck disable=SC2086
java -cp "$OUT:$JUNIT:$HAMCREST:$STDLIB" org.junit.runner.JUnitCore $CLASSES
