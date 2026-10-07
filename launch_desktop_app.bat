@echo off
setlocal
cd /d "%~dp0"
".venv\Scripts\python.exe" -m dms.desktop.qt_app
if errorlevel 1 pause
