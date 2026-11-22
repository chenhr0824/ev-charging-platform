@echo off
setlocal
cd /d "%~dp0"
for %%S in (database chain disconnect membership requests settlement monitoring database) do (
    python -u "scripts\test_local_%%S.py"
    if errorlevel 1 exit /b 1
)
echo Local acceptance passed.
