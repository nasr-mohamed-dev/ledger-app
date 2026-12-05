@echo off
REM Runs the backend tests inside Docker (no Java or Maven install needed).
cd /d "%~dp0"
echo Running backend tests in Docker... first run downloads Maven, please wait.
docker run --rm -v "%cd%:/app" -v ledger-m2:/root/.m2 -w /app maven:3.9-eclipse-temurin-17 mvn test
echo.
pause
