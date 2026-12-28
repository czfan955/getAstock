@echo off
setlocal
cd /d "%~dp0"
set "JAVA_HOME=D:\Java21\jdk-21.0.13.1+2"
call mvn -q -DskipTests package
