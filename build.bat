@echo off
rem Builds the React page into the backend, then packages one runnable jar.
setlocal
cd /d "%~dp0"
if exist ".tools\node\node.exe" set "PATH=%~dp0.tools\node;%PATH%"
cd frontend
if not exist node_modules call npm install || exit /b 1
call npm run build || exit /b 1
cd ..\backend
call "%~dp0backend\mvnw.cmd" -q -DskipTests package || exit /b 1
echo Built backend\target\java-xray-local.jar
