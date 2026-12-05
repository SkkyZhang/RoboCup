@echo off
setlocal
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Start-RoboCup-Windows.ps1"
if errorlevel 1 pause
endlocal
