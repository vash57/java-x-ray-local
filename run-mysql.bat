@echo off
rem Starts Java X-Ray Local with MySQL instead of the built-in H2 database.
rem It uses the database "javaxray" on localhost:3306 and creates it, with its tables, on first start.
rem The MySQL service must be running. The user is "root" unless XRAY_DB_USER is set beforehand.
rem Only the password is asked. It is typed hidden and is not saved anywhere.
setlocal
cd /d "%~dp0"
if not exist "backend\target\java-xray-local.jar" call "%~dp0build.bat" || exit /b 1
if "%XRAY_DB_USER%"=="" set "XRAY_DB_USER=root"
echo.
echo   Java X-Ray Local with MySQL, signing in as MySQL user "%XRAY_DB_USER%".
echo   Type the MySQL password for that user and press Enter. Nothing is shown while you type.
echo   Then open http://localhost:8080 once "Started JavaXRayApplication" appears.
echo.
powershell -NoProfile -Command "$s = Read-Host 'MySQL password' -AsSecureString; $env:XRAY_DB_PASSWORD = [Net.NetworkCredential]::new('', $s).Password; $env:SPRING_PROFILES_ACTIVE = 'mysql'; & java -jar 'backend\target\java-xray-local.jar'"
