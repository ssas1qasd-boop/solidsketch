#!/usr/bin/env bash
# Runs the project's Gradle wrapper (8.10.2) on this Windows machine.
# Why not gradlew.bat: C:\Windows\System32\cmd.exe is missing here (only SysWOW64\cmd.exe exists), and the
# wrapper script passes an empty -classpath "" that JDK 17.0.2 rejects. gradlew.bat does nothing more than
# "java -jar gradle/wrapper/gradle-wrapper.jar", so this does the same.
# JDK: Gradle 8.10.2 runs on Java 17..23. Android Studio's jbr here is Java 25 (too new), so use JDK 17.
# Usage: scripts/gradlew.sh assembleDebug [more gradle args]
set -eu
cd "$(dirname "$0")/.."
JAVA=java
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then JAVA="$JAVA_HOME/bin/java"; fi
ver=$("$JAVA" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)
if [ -z "$ver" ] || [ "$ver" -lt 17 ] || [ "$ver" -gt 23 ]; then
  echo "gradlew.sh: need JDK 17..23 for Gradle 8.10.2, found '$ver' ($JAVA). Set JAVA_HOME." >&2; exit 1
fi
# CMake's Ninja generator runs link steps through %COMSPEC% /C. The default C:\Windows\system32\cmd.exe is
# missing on this machine, so point COMSPEC at the 32-bit cmd.exe for this build only (Windows is not changed).
if [ ! -e /c/Windows/System32/cmd.exe ] && [ -e /c/Windows/SysWOW64/cmd.exe ]; then
  export COMSPEC='C:\Windows\SysWOW64\cmd.exe'
fi
exec "$JAVA" -Dorg.gradle.appname=gradlew -jar gradle/wrapper/gradle-wrapper.jar "$@"
