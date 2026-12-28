@echo off
setlocal
cd /d "%~dp0"

set "JAVA_HOME=D:\Java21\jdk-21.0.13.1+2"
if not exist "%JAVA_HOME%\bin\java.exe" (
  echo [选股台] 未找到 JDK 21：%JAVA_HOME%\bin\java.exe
  echo 请编辑 start.cmd 中的 JAVA_HOME，或先设置 JAVA_HOME 指向 JDK 21。
  pause
  exit /b 1
)

if not exist "target\astock-desk-1.0.0.jar" (
  echo [选股台] 首次运行，正在构建...
  call mvn -q -DskipTests package
  if errorlevel 1 (
    echo [选股台] 构建失败，请检查 Maven 与网络。
    pause
    exit /b 1
  )
)

echo [选股台] 启动中... 打开 http://localhost:8088/  （Redis 需在 127.0.0.1:6379 可用）
"%JAVA_HOME%\bin\java.exe" -jar target\astock-desk-1.0.0.jar
