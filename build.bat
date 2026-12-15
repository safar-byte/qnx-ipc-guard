@echo off
rem Builds ipc-guard.jar and runs the tests. Needs only a JDK, version 17 or later.
cd /d "%~dp0"
if exist build rmdir /s /q build
mkdir build\classes build\test
javac --release 17 -d build\classes src\ipcguard\*.java || exit /b 1
jar --create --file ipc-guard.jar --main-class ipcguard.Main -C build\classes . || exit /b 1
javac --release 17 -cp build\classes -d build\test test\TestRunner.java || exit /b 1
java -cp build\classes;build\test ipcguard.TestRunner
