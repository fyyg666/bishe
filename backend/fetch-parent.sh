#!/bin/bash
# Manually bootstrap the spring-boot parent POM chain via curl (avoids maven's
# parallel 429 rate-limiting). Maven needs these to resolve the project.
set -u
BASE=https://repo.maven.apache.org/maven2
M2=~/.m2/repository

fetch() {
  local path="$1"   # e.g. org/springframework/boot/spring-boot-starter-parent/3.2.5/spring-boot-starter-parent-3.2.5.pom
  local dest="$M2/$path"
  if [ -f "$dest" ] && [ "$(stat -c%s "$dest" 2>/dev/null)" -gt 200 ]; then
    echo "EXISTS: $path"
    return 0
  fi
  mkdir -p "$(dirname "$dest")"
  for attempt in $(seq 1 5); do
    if curl -fsSL --retry 3 --retry-delay 2 -o "$dest" "$BASE/$path"; then
      echo "OK: $path ($(stat -c%s "$dest") bytes)"
      return 0
    fi
    echo "  retry $attempt for $path"
    sleep 3
  done
  echo "FAIL: $path"
  return 1
}

# Parent POM chain for spring-boot-starter-parent:3.2.5
fetch org/springframework/boot/spring-boot-starter-parent/3.2.5/spring-boot-starter-parent-3.2.5.pom
fetch org/springframework/boot/spring-boot-dependencies/3.2.5/spring-boot-dependencies-3.2.5.pom
fetch org/springframework/boot/spring-boot-build/3.2.5/spring-boot-build-3.2.5.pom
echo "=== parent chain done ==="
