@echo off
setlocal
cd /d "%~dp0surplus-plate"
if exist "build\surplus-plate-0.1.0.jar" goto launch
if exist "..\.tools\apache-maven-3.9.9\bin\mvn.cmd" (
    call "..\.tools\apache-maven-3.9.9\bin\mvn.cmd" -B -ntp package
) else (
    call mvn -B -ntp package
)
if errorlevel 1 goto failed
:launch
powershell -NoProfile -Command "try { $session = Invoke-RestMethod 'http://127.0.0.1:8080/desktop/session' -TimeoutSec 2; if ($session.csrf) { exit 0 } } catch {} exit 1"
if errorlevel 1 (
    java -jar "build\surplus-plate-0.1.0.jar" --desktop
) else (
    java -jar "build\surplus-plate-0.1.0.jar" --connect=http://127.0.0.1:8080
)
if not errorlevel 1 exit /b 0
:failed
pause
exit /b 
