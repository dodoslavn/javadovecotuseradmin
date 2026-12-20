#!/bin/bash
# Compiles the webapp with javac against apt-provided jars, then packages a WAR.
# Runtime jars are NOT bundled — Tomcat loads them via PostResources from
# /var/lib/tomcat10/shared-libs/ (symlinks to /usr/share/java/, managed by Rex).
# No Maven/Gradle — all dependencies come from Debian apt.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC="$ROOT/src/main/java"
WEBAPP="$ROOT/src/main/webapp"
BUILD="$ROOT/build"
CLASSES="$BUILD/WEB-INF/classes"
WAR="$ROOT/tomcatdovecotuseradmin.war"

rm -rf "$BUILD" "$WAR"
mkdir -p "$CLASSES"

CLASSPATH="/usr/share/java/jakarta-servlet-api.jar"
for jar in \
    /usr/share/java/mariadb-java-client.jar \
    /usr/share/java/postgresql.jar \
    /usr/share/java/jbcrypt.jar \
    /usr/share/java/amqp-client.jar \
    /usr/share/java/slf4j-api.jar \
    /usr/share/java/sentry.jar \
; do
    [ -f "$jar" ] && CLASSPATH="$CLASSPATH:$jar"
done

find "$SRC" -name '*.java' > "$BUILD.sources.txt"
javac -d "$CLASSES" -cp "$CLASSPATH" -encoding UTF-8 @"$BUILD.sources.txt"
rm -f "$BUILD.sources.txt"

if [ -d "$ROOT/src/main/resources" ]; then
    cp -r "$ROOT/src/main/resources"/* "$CLASSES/"
fi

cp -r "$WEBAPP"/* "$BUILD/"

cd "$BUILD"
jar cf "$WAR" -C "$BUILD" .
echo "Built $WAR"
