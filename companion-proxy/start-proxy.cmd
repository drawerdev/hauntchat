@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
set "PYTHONUTF8=1"

where py >nul 2>&1
if %errorlevel%==0 (
    py -3 "%~dp0proxy.py" %*
    goto :done
)

where python >nul 2>&1
if %errorlevel%==0 (
    python "%~dp0proxy.py" %*
    goto :done
)

echo [ERROR] Python 3 was not found in PATH.
echo Please install Python 3 from https://www.python.org/downloads/
echo and ensure "Add Python to PATH" is checked.

:done
echo.
pause
