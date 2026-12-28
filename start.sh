#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-D:/Java21/jdk-21.0.13.1+2}"
if [ ! -x "$JAVA_HOME/bin/java.exe" ] && [ ! -x "$JAVA_HOME/bin/java" ]; then
  echo "[选股台] 未找到 JDK 21：$JAVA_HOME" >&2
  exit 1
fi

if [ ! -f target/astock-desk-1.0.0.jar ]; then
  echo "[选股台] 首次运行，正在构建..."
  mvn -q -DskipTests package
fi

echo "[选股台] 启动中... 打开 http://localhost:8088/  （Redis 需在 127.0.0.1:6379 可用）"
"$JAVA_HOME/bin/java" -jar target/astock-desk-1.0.0.jar
