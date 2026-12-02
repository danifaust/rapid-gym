#!/usr/bin/env bash
set -euo pipefail

TREINO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$TREINO_ROOT"

# Use this managed workspace's local tools when present; normal SDK/JDK installs still work.
if [[ -d "$TREINO_ROOT/.tooling/jdk17" ]]; then
    export JAVA_HOME="$TREINO_ROOT/.tooling/jdk17"
fi
if [[ -d "$TREINO_ROOT/.tooling/gradle-home" ]]; then
    export GRADLE_USER_HOME="$TREINO_ROOT/.tooling/gradle-home"
fi
if [[ -d "$TREINO_ROOT/.tooling/android-sdk" ]]; then
    export ANDROID_HOME="$TREINO_ROOT/.tooling/android-sdk"
    export ANDROID_USER_HOME="$TREINO_ROOT/.tooling/android-user"
fi

exec ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug "$@"
