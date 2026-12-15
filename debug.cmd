@echo off
cd /d "%~dp0"
call "%~dp0gradlew.bat" :app:assembleDebug --offline || exit /b 1
echo APK: %~dp0app\build\outputs\apk\debug\app-debug.apk
