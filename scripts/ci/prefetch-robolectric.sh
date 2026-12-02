#!/usr/bin/env bash
set -euo pipefail

# Robolectric 4.14.1 instrumented Android runtimes for the SDKs used in tests.
repo_dir="${1:-app/build/robolectric-maven}"
mirrors=(
  'https://maven-central.storage-download.googleapis.com/maven2'
  'https://repo.maven.apache.org/maven2'
)

verified() {
  printf '%s  %s\n' "$1" "$2" | sha256sum --check --status
}

fetch_runtime() {
  local version="$1" digest="$2" mirror
  local coordinate="org/robolectric/android-all-instrumented/$version/android-all-instrumented-$version.jar"
  local target="$repo_dir/$coordinate"
  local partial="$target.part"
  if [[ -f "$target" ]] && verified "$digest" "$target"; then
    printf 'Verified cached Robolectric runtime %s\n' "$version"
    return
  fi
  mkdir -p -- "$(dirname -- "$target")"
  for mirror in "${mirrors[@]}"; do
    if curl --fail --silent --show-error --location --retry 2 --connect-timeout 15 --max-time 180 \
        --output "$partial" "$mirror/$coordinate" && verified "$digest" "$partial"; then
      mv -f -- "$partial" "$target"
      printf 'Downloaded and verified Robolectric runtime %s\n' "$version"
      return
    fi
    rm -f -- "$partial"
  done
  printf 'Unable to fetch and verify Robolectric runtime %s\n' "$version" >&2
  return 1
}

fetch_runtime 9-robolectric-4913185-2-i7 dbb1c88987b54cef3132695a1b4d2f4851ba06286a6fa7d15772f98fd1f0cdf7
fetch_runtime 15-robolectric-12650502-i7 33c2d7cc4186d4605269d5d411fa1818972c5b30a9f70bfbbd3d430b076af52f
