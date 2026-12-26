@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File setup.ps1
if errorlevel 1 goto end
start "" http://127.0.0.1:8765/
node preview-server.cjs
:end
pause
