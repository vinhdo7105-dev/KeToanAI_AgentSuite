@echo off
title KeToanAI - Java Spring Boot + Spring AI (Gemini)
set "ROOT=%~dp0"
for /d %%i in ("%ROOT%tools\jdk-21\jdk*") do set "JAVA_HOME=%%i"
set "JAR_FILE=%ROOT%backend-spring\target\ketoan-ai-spring-1.0.0.jar"

if not exist "%JAVA_HOME%\bin\java.exe" (
  echo [ERROR] Khong tim thay Portable JDK 21 trong tools\jdk-21!
  pause
  exit /b 1
)
if not exist "%JAR_FILE%" (
  echo [ERROR] Khong tim thay %JAR_FILE%. Vui long build mvn package truoc.
  pause
  exit /b 1
)

echo ========================================================
echo   KeToanAI — Java 21 + Spring Boot 3.5 + Spring AI (Gemini)
echo   URL: http://127.0.0.1:8788
echo ========================================================
start "" "http://127.0.0.1:8788"
"%JAVA_HOME%\bin\java.exe" -Dfile.encoding=UTF-8 -jar "%JAR_FILE%" --ketoan.data-dir="%ROOT%data" --ketoan.samples-dir="%ROOT%samples" --ketoan.frontend-dir="%ROOT%frontend"
pause
