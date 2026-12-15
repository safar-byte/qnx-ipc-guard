#!/bin/sh
# Builds ipc-guard.jar and runs the tests. Needs only a JDK, version 17 or later.
set -e
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes build/test
javac --release 17 -d build/classes src/ipcguard/*.java
jar --create --file ipc-guard.jar --main-class ipcguard.Main -C build/classes .
javac --release 17 -cp build/classes -d build/test test/TestRunner.java
java -cp build/classes:build/test ipcguard.TestRunner
