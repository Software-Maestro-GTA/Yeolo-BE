#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

if [[ ! -x ./gradlew || ! -r gradle/wrapper/gradle-wrapper.jar || ! -r gradle/wrapper/gradle-wrapper.properties ]]; then
    printf 'Gradle Wrapper files are missing or gradlew is not executable. Check the repository checkout.\n' >&2
    exit 2
fi

java_cmd=java
javac_cmd=javac
if [[ -n "${JAVA_HOME:-}" ]]; then
    java_cmd="$JAVA_HOME/bin/java"
    javac_cmd="$JAVA_HOME/bin/javac"
fi
is_patched_jdk() {
    local version_pattern='^25\.0\.([0-9]+)(\.([0-9]+))?([+-].*)?$'
    [[ "$1" =~ $version_pattern ]] || return 1
    local update="${BASH_REMATCH[1]}" patch="${BASH_REMATCH[3]:-0}"
    (( update > 5 || (update == 5 && patch >= 1) ))
}

java_release='version "([^"]+)"'
javac_release='^javac ([^[:space:]]+)'
if ! java_version=$("$java_cmd" -version 2>&1) || [[ ! "$java_version" =~ $java_release ]] ||
   ! is_patched_jdk "${BASH_REMATCH[1]}" ||
   ! javac_version=$("$javac_cmd" -version 2>&1) || [[ ! "$javac_version" =~ $javac_release ]] ||
   ! is_patched_jdk "${BASH_REMATCH[1]}"; then
    printf 'Select JDK 25 LTS (25.0.5.1 or later) with JAVA_HOME or PATH.\n%s\n%s\n' \
        "$java_version" "${javac_version:-}" >&2
    exit 2
fi

printf 'Gradle Wrapper and JDK compiler available (%s).\n' "$javac_version"
