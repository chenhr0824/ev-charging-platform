@echo off
setlocal
cd /d "%~dp0"
python scripts\start_local.py %*
set "result=%errorlevel%"
if not "%result%"=="0" if "%~1"=="" pause
exit /b %result%
