@echo off
chcp 65001 >nul
cd /d "%~dp0"
if not exist "%~dp0tmp" mkdir "%~dp0tmp"
set TEMP=%~dp0tmp
set TMP=%~dp0tmp
where python >nul 2>nul
if %errorlevel%==0 (
  python koharu_bridge.py %*
) else (
  py -3 koharu_bridge.py %*
)
echo.
pause
