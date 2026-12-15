# QNX IPC Guard

**Finds QNX message-passing bugs in C code before they hang a device.**

On QNX, programs talk by sending a message and then waiting, blocked, until the other side replies.
That makes timing predictable, but it also means one forgotten `MsgReply()` can freeze a healthy program.
The compiler cannot see this mistake, and it often hides on a path that only runs when something has already gone wrong.

IPC Guard reads your source, follows every path after `MsgReceive()`, and shows the exact steps that lead to the problem.
It is a host tool for Windows and Linux. It needs only a JDK: no QNX headers, no target and no other libraries.

![Report for the buggy samples](docs/report.png)

## What it finds

| Rule | Level | Problem |
|---|---|---|
| IPC001 | error | A path where the client never gets a reply and stays REPLY-blocked |
| IPC002 | error | Replying when `rcvid` is 0, which is a pulse and has no client |
| IPC003 | warning | Replying after the receive failed |
| IPC004 | warning | `_NTO_CHF_UNBLOCK` is set but `_PULSE_CODE_UNBLOCK` is never handled |
| IPC005 | error | Programs that send to each other in a circle and can deadlock |
| IPC006 | error | Replying to the same client twice |

## Try it

You need a JDK, version 17 or later.

```sh
sh build.sh                      # Windows: build.bat. Builds ipc-guard.jar and runs the tests
java -jar ipc-guard.jar --html report.html samples/buggy
java -jar ipc-guard.jar samples/fixed
```

The first check reports 5 problems and exits with code 1. The second is clean and exits with 0.

Part of the output:

```
samples/buggy/pump.c:21: error: Client never gets a reply [IPC001]
    The message received on line 43 is not answered on this path, so the client stays REPLY-blocked when the server waits for the next message.
      pump:43  MsgReceive() stores the receive id in 'rcvid'
      pump:44  'rcvid == -1' is false
      pump:50  case MSG_SET_RATE
      pump:51  'rcvid' is passed to set_rate()
      pump:21  'rate < 0 || rate > MAX_RATE' is true
      pump:43  the server waits for the next message with no reply to 'rcvid'
    Fix: Call MsgReply() or MsgError() on this path before receiving again or returning.
```

Options: `--html`, `--sarif` and `--json` write reports, and `--fail-on error|warning|never` sets when the exit code is 1.
To accept a finding, put `/* ipc-guard: ignore IPC001 */` on the line or just above it.

### In GitHub Actions

```yaml
- uses: actions/checkout@v4
- uses: safar-byte/qnx-ipc-guard@main
  with: { path: src }
```

## Why QNX

The rules come from how the QNX kernel behaves, so they mean nothing on another OS: send/receive/reply blocking,
receive ids, pulses, channel flags, and names registered with `name_attach()`.

| QNX concept | Where it is modelled |
|---|---|
| `MsgReceive` results: -1, 0 for a pulse, or a client | `State.Id`, `ReplyAnalyzer.compare()` |
| `MsgReply`, `MsgError` and variants releasing the client | `ReplyAnalyzer.reply()` |
| Receive ids passed to helpers or kept for a later reply | `ReplyAnalyzer.follow()`, `handOff()` |
| `name_attach`, `name_open` and `MsgSend` between programs | `SendGraph.build()`, `cycles()` |
| `_NTO_CHF_UNBLOCK` and `_PULSE_CODE_UNBLOCK` | `SendGraph.unblock()` |

## The demo: an infusion pump

`samples/` holds four small QNX programs, in buggy and fixed versions. A nurse station asks a pump for a new rate.
A safe rate works. An unsafe rate is rejected, but in the buggy version the nurse station is never told, and the pump and alarm
service wait for each other.

**Build and run on QNX**

- QNX version: QNX SDP 8.0
- Toolchain: `qcc`, target `gcc_ntox86_64`
- Target: QNX 8.0 x86_64 virtual machine (QEMU, VMware or VirtualBox). For a Raspberry Pi, add `TARGET=gcc_ntoaarch64le`

```sh
source ~/qnx800/qnxsdp-env.sh
cd samples && make
# copy out/gcc_ntox86_64/* and run_demo.sh to the target, then on the target, as root:
sh run_demo.sh buggy
sh run_demo.sh fixed
```

`run_demo.sh` prints the thread states with `pidin`, so you can see who is blocked and on whom.

### Run on QNX 8.0

The samples were built with `qcc` and run as root on a QNX 8.0 x86_64 virtual machine (`mkqnximage --type=vbox`, VirtualBox).
The full, unedited output is in [docs/qnx-run.txt](docs/qnx-run.txt).

Buggy version, two seconds after the unsafe request:

```
     pid tid name                         prio STATE          Blocked
  532504   1 ./buggy/pump                  10r REPLY          544793
  544793   1 ./buggy/alarm                 10r SEND           532504
  565274   1 ./buggy/nurse                 10r REPLY          532504
```

The nurse station waits on the pump for a reply that never comes (IPC001), while the pump and the alarm wait on each other (IPC005).
In the fixed version the nurse station prints `pump refused` and exits, and the pump and alarm go back to `RECEIVE`.

## How it works

1. A small C reader splits each file into functions and statements. It ignores unknown types, so it works without QNX headers.
2. Each receive id carries the set of things it could be: an error, a pulse, a waiting client, an answered client, or one handed to other code.
3. Conditions narrow that set, replies change it, and loops repeat until nothing changes. Calls to your own functions are followed.
4. If a waiting client can reach the next receive or the end of the function, that path is reported.
5. Separately, names and sends are joined into a graph of programs, which is searched for circles.

## Tests

`build.sh` checks every `EXPECT` comment in `tests/cases`. A missed problem or an extra report fails the build.
It also feeds the tool 400 damaged files to confirm it never crashes.

The tool was also run on the public [qnx-ports/build-files](https://github.com/qnx-ports/build-files) repository.
That exposed two false alarms on a pulse-only channel in the Weston port. Both are fixed and the pattern is now a test.

## Limits

- It is a bug finder, not a proof. A clean result does not mean the code is free of deadlocks.
- A receive id that is stored or passed to unknown code is assumed to be answered later.
- A receive hidden inside your own wrapper function is not tracked.
- For each `MsgReceive()`, one example of each problem is shown. Fix it and run again.
- Function-like macros are not expanded, and only the first branch of `#if` blocks is read.
- Circles are found between programs that use `name_attach()` and `name_open()` with fixed names.
- Resource managers built on `resmgr_attach()` are not checked yet.

## AI assistance

This project was built with help from Claude, an AI assistant by Anthropic.

## License

MIT. See [LICENSE](LICENSE). QNX is a trademark of BlackBerry Limited. This project is not affiliated with or endorsed by BlackBerry.
