# Guide for coding agents

QNX IPC Guard is a Java 17 command-line tool that finds QNX message-passing bugs in C code. Read `README.md` first.

## Commands
- Build and test: `sh build.sh` (Windows: `build.bat`). It must end with `ALL TESTS PASSED`.
- Run: `java -jar ipc-guard.jar --html report.html samples/buggy`
- Expected: 5 findings in `samples/buggy`, none in `samples/fixed`.

## Layout
- `src/ipcguard/SourceFile.java`, `Parser.java`: read C without QNX headers
- `src/ipcguard/ReplyAnalyzer.java`, `State.java`: follow each receive id (IPC001, 002, 003, 006)
- `src/ipcguard/SendGraph.java`: circular sends and unblock pulses (IPC004, 005)
- `src/ipcguard/Reports.java`, `Main.java`: output and command line
- `tests/cases/`: C files where `EXPECT IPCnnn` marks each line that must be reported
- `samples/`: QNX demo programs, built with `qcc`

## Rules
- No third-party libraries. Keep Java 17 compatibility.
- Every behaviour change needs a case in `tests/cases`. Do not delete or weaken a test to make it pass.
- `samples/buggy` is broken on purpose. Do not fix it.
- Do not claim the samples were run on QNX, or add results, unless that really happened.
- Do not publish performance measurements of QNX itself; the non-commercial licence does not allow it.
- Never commit licence keys, passwords, QNX SDK files or system images.
