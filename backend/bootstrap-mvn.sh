#!/bin/bash
# Bootstrap Maven dependencies via curl.
# Strategy: run maven, collect ALL "Downloading from" URLs it attempts,
# download them via curl in batch, then retry maven. Loop until success.

set -u
BASE_MIRROR="https://maven.aliyun.com/repository/central"
LOCAL_REPO="/root/.m2/repository"
MAX_ITERS=150
ITER=0

download_url() {
    local url="$1"
    # Convert URL to local repo path
    # url like: https://maven.aliyun.com/repository/central/org/group/art/ver/art-ver.pom
    local rel="${url#*/central/}"
    local dest="${LOCAL_REPO}/${rel}"
    if [[ -f "$dest" && -s "$dest" ]]; then
        return 0  # already exists
    fi
    mkdir -p "$(dirname "$dest")"
    if curl -sSf --connect-timeout 15 --max-time 120 -o "$dest" "$url" 2>/dev/null; then
        return 0
    else
        rm -f "$dest"
        return 1
    fi
}

cleanup_lastupdated() {
    find "$LOCAL_REPO" -name "*.lastUpdated" -delete 2>/dev/null
    return 0
}

while [[ $ITER -lt $MAX_ITERS ]]; do
    ITER=$((ITER + 1))
    echo "=== Iteration $ITER ==="

    # Run maven with SHORT per-URL timeout so iterations are fast (5s/URL instead of 30s+)
    # Use native transport with explicit short timeouts
    OUT=$(timeout 120 mvn -s maven-settings.xml test \
        -Dmaven.resolver.transport=native \
        -Dmaven.resolver.native.connectTimeout=5000 \
        -Dmaven.resolver.native.requestTimeout=10000 \
        -Dtest='DataMaskingUtilTest,SecurityValidationUtilsTest,JwtUtilsTest,GlobalExceptionHandlerTest' \
        -DfailIfNoTests=false -Dcheckstyle.skip=true -Dspotbugs.skip=true -Dpmd.skip=true -Djacoco.skip=true \
        2>&1)
    EXIT_CODE=$?

    if [[ $EXIT_CODE -eq 0 ]]; then
        echo "=== SUCCESS: Maven build passed ==="
        echo "$OUT" | grep -E "Tests run:|BUILD SUCCESS" | tail -20
        exit 0
    fi

    # Check if tests actually ran (deps resolved, but maybe test failures)
    if echo "$OUT" | grep -qE "Tests run: [0-9]+"; then
        echo "=== Tests executed (deps resolved). Test results: ==="
        echo "$OUT" | grep -E "Tests run:|FAIL|ERROR|BUILD" | tail -40
        # Return 0 if tests passed, 1 if tests failed
        if echo "$OUT" | grep -q "BUILD FAILURE"; then
            echo "---FULL TAIL---"
            echo "$OUT" | tail -50
            exit 1
        fi
        exit 0
    fi

    # Collect all Downloading URLs Maven attempted
    mapfile -t URLS < <(echo "$OUT" | grep -oE 'https://[^ ]+\.(pom|jar|war)' | sort -u)

    if [[ ${#URLS[@]} -eq 0 ]]; then
        # No download URLs found - might be a compile error or other issue
        echo "=== No download URLs found. Build output tail: ==="
        echo "$OUT" | tail -50
        # Check for missing artifact in different format
        MISSING=$(echo "$OUT" | grep -oE '[a-zA-Z0-9._-]+:[a-zA-Z0-9._-]+:(pom|jar|war):[a-zA-Z0-9._-]+' | sort -u)
        if [[ -n "$MISSING" ]]; then
            echo "Missing artifacts (alt format): $MISSING"
            while IFS= read -r coords; do
                [[ -z "$coords" ]] && continue
                local gid aid pkg ver gid_path
                IFS=':' read -r gid aid pkg ver <<< "$coords"
                gid_path="${gid//./\/}"
                download_url "${BASE_MIRROR}/${gid_path}/${aid}/${ver}/${aid}-${ver}.${pkg}"
            done <<< "$MISSING"
            cleanup_lastupdated
            continue
        fi
        exit 1
    fi

    echo "Attempting to download ${#URLS[@]} artifacts via curl..."
    OK=0
    FAIL=0
    for url in "${URLS[@]}"; do
        if download_url "$url"; then
            OK=$((OK + 1))
        else
            FAIL=$((FAIL + 1))
        fi
    done
    echo "Downloaded: $OK OK, $FAIL failed"

    # Also clean up .lastUpdated files so Maven retries
    cleanup_lastupdated

    echo ""
done

echo "=== Exceeded $MAX_ITERS iterations ==="
exit 1
