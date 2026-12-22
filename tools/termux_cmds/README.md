# Termux Built-In Commands (`tools/termux_cmds/`) — GPL-3.0

Ports of the Termux-specific helper commands (modeled on `termux/termux-tools`, **GPL-3.0**) tailored for **Inquisition-Termux** (`org.inquisition.term`).

| Command | Purpose |
| :--- | :--- |
| `termux-setup-storage` | Creates `~/storage/{shared,downloads,dcim,pictures,music,movies,documents}` symlinks |
| `termux-open <path/url>` | Opens a file or URL via Android `am start -a VIEW` |
| `termux-open-url <url>` | Opens a URL in the default browser |
| `xdg-open <path/url>` | Forwards to `termux-open` |
| `termux-fix-shebang <file>` | Rewrites `#!/bin/...` & `#!/usr/bin/...` shebangs to `$PREFIX/bin/...` or `/system/bin/sh` |
| `termux-info` | Prints arch, kernel, Android release/SDK, device model, paths, and license split |
| `termux-reload-settings` | Signals `~/.inqterm/reload` and checks `~/.inqterm/keys.txt` |
| `termux-wake-lock` / `termux-wake-unlock` | Sets/clears `~/.inqterm/wakelock` flag |
| `termux-backup <out.tar.gz>` | Archives `$HOME` |
| `termux-restore <in.tar.gz>` | Restores `$HOME` from archive |
| `termux-change-repo [main\|cf\|URL]` | Writes `$PREFIX/etc/apt/sources.list` |
| `pkg <cmd>` | Termux `pkg` wrapper (forwards to `$PREFIX/bin/apt` once installed) |

### Usage in InqTerm
```sh
. ~/Inquisition-Termux/tools/install_termux_cmds.sh
termux-info
termux-setup-storage
```
