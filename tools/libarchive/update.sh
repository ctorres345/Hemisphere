#!/usr/bin/env bash
# Replaces the libarchive files in core:archive with those of the release <version>, such as 3.8.12.
# What to do next is in core/archive/src/main/cpp/README.md.
set -euo pipefail

version="${1:?usage: update.sh <version>}"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)/core/archive/src/main/cpp/libarchive"
release="$(mktemp -d)"
trap 'rm -rf "$release"' EXIT

git clone --quiet --depth 1 --branch "v$version" -c advice.detachedHead=false \
  https://github.com/libarchive/libarchive "$release"
for file in "$here"/*; do
  name="$(basename "$file")"
  for folder in libarchive contrib/android/include .; do
    if [[ -f "$release/$folder/$name" ]]; then cp "$release/$folder/$name" "$file"; continue 2; fi
  done
  echo "$name is not in $version any more" >&2
  exit 1
done
grep ARCHIVE_VERSION_ONLY_STRING "$here/archive.h"
