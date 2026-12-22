@echo off
rem Switch the console to UTF-8 so that Cyrillic log messages stay readable.
chcp 65001 >nul
cd /d "%~dp0"
mvn spring-boot:run %*
