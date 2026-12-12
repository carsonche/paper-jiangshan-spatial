@echo off
chcp 65001 >nul
set JAVA_HOME=E:\PICO-Toolchain\jdk21\jdk-21
set ANDROID_HOME=C:\Users\Admin\AppData\Local\Android\Sdk
set ANDROID_SDK_ROOT=%ANDROID_HOME%
set GRADLE_USER_HOME=E:\PICO-Toolchain\gradle
cd /d "%~dp0"
call gradlew.bat %* > build-win.log 2>&1
echo GRADLE_EXIT=%ERRORLEVEL% >> build-win.log