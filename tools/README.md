# Inquisition-Termux Tools (`inqbox`) — GPL-3.0

Ported core Termux / POSIX / DOS-style CLI utilities written in pure **Inquisition** (`.inq`), compiled directly to a single tiny native **ARM64 (`aarch64`)** multi-call binary (`libinqbox.so`).

## License Split
- **`Bl00mingR0se/Inquisition-language`** (compiler, spec, P-Roar bootstrap): **Apache-2.0**
- **`Bl00mingR0se/Inquisition-Termux` (`tools/`)**: **GPL-3.0** (matching upstream `termux/termux-tools`)

## Why a Single `libinqbox.so` Multi-Call Binary?
- **Android 10+ W^X compliance**: Executing binaries from writable `$PREFIX/bin` is blocked on modern unrooted Android. Bundling `libinqbox.so` inside `lib/arm64-v8a/` executes cleanly from Android's read-only `nativeLibraryDir`.
- **Ultra-low RAM footprint**: One static **64 KiB `mmap` arena**, **zero libc**, **zero heap**, **zero GC**.
- **Seccomp safe**: Uses only safe Linux AArch64 syscalls (`getcwd=17`, `mkdirat=34`, `unlinkat=35`, `openat=56`, `close=57`, `getdents64=61`, `read=63`, `write=64`, `exit_group=94`, `uname=160`, `munmap=215`, `mmap=222`).

## Commands Included (14)
| Command | Description |
| :--- | :--- |
| `help` | List commands and usage |
| `info` | `termux-info` equivalent (`uname`, paths, license, RAM model) |
| `pwd` | Print working directory |
| `ls [-a] [-F] [path]` | List directory entries via `getdents64` |
| `cat [file...]` | Stream file(s) or stdin to stdout |
| `head [-n N] [file]` | Print first `N` lines (default 10) |
| `wc [file]` | Count lines, words, and bytes |
| `echo [-n] [args...]` | Print arguments |
| `mkdir <dir>` | Create directory (`0755`) |
| `rm [-d] <path>` | Remove file or empty directory (`-d`) |
| `touch <file>` | Create empty file (`0644`) |
| `cp <src> <dst>` | Copy file byte-for-byte |
| `env` | Print `/proc/self/environ` |
| `clear` | Emit ANSI `\x1b[2J\x1b[H` |

## Wiring Into `.github/workflows/build_apk.yml`
1. In the ARM64 compile step, add:
```bash
"$INQ" --emit-arm64 "tools/inqbox.inq" "out/lib/arm64-v8a/libinqbox.so"
test -s "out/lib/arm64-v8a/libinqbox.so"
```
2. In the APK packaging step (right next to `cp out/lib/arm64-v8a/libinqterm.so ...`), add:
```bash
cp out/lib/arm64-v8a/libinqbox.so out/pkg/lib/arm64-v8a/libinqbox.so
```
3. Inside `InqTerm`, run:
```sh
"$INQBOX" info
```
(or source `tools/inqbox_aliases.sh` to get `inq-ls`, `inq-info`, `termux-info`, etc.)
