@echo off
cd /d "%~dp0"
call "%~dp0gradlew.bat" :app:assembleRelease --offline || exit /b 1
echo APK: %~dp0app\build\outputs\apk\release\app-release.apk
