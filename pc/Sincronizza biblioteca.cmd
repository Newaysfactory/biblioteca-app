@echo off
chcp 65001 >nul
set PYTHONUTF8=1
title Sincronizza biblioteca
"%~dp0programma\.venv\Scripts\python.exe" "%~dp0programma\pc\sincronizza.py" %*
if errorlevel 1 pause
