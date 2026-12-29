@echo off
rem Starts Java X-Ray Local. Open http://localhost:8080 when "Started JavaXRayApplication" appears.
setlocal
cd /d "%~dp0"
if not exist "backend\target\java-xray-local.jar" call "%~dp0build.bat" || exit /b 1
echo.
echo   Java X-Ray Local: open http://localhost:8080   (Ctrl+C stops it)
echo.
java -jar "backend\target\java-xray-local.jar" %*
