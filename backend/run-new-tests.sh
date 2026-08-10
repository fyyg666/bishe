#!/bin/bash
cd /workspace/backend
find ~/.m2/repository -name "*.lastUpdated" -delete 2>/dev/null
for i in $(seq 1 12); do
  echo "=== ATTEMPT $i $(date +%T) ==="
  OUT=$(timeout 900 mvn -s .mvn-settings.xml -U test \
    -Dtest='DataMaskingUtilTest,SecurityValidationUtilsTest,JwtUtilsTest,XssRequestWrapperTest,GlobalExceptionHandlerTest' \
    -DfailIfNoTests=false 2>&1)
  RC=$?
  if [ $RC -eq 0 ]; then
    echo "BUILD_SUCCESS on attempt $i"
    echo "$OUT" | tail -90
    exit 0
  fi
  find ~/.m2/repository -name "*.lastUpdated" -delete 2>/dev/null
  if echo "$OUT" | grep -qE "Network is unreachable|429|Could not transfer|absent"; then
    echo "NETWORK/TRANSFER ISSUE on attempt $i, retrying after delay..."
    echo "$OUT" | grep -E "Could not transfer|absent|429" | head -5
    sleep 8
    continue
  fi
  echo "=== NON-NETWORK FAILURE (exit=$RC) ==="
  echo "$OUT" | tail -110
  exit 2
done
echo "EXHAUSTED_RETRIES"
exit 3
