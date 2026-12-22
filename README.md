# Inquisition-Termux

Clean-room, flat-RAM Termux-style terminal rebuilt in **Inquisition** (`.inq`), targeting `ARM64`/`aarch64` Android with minimal memory overhead.

## Repository Layout

- `engine/` — pure `.inq` terminal core (zero C++, Java, or Kotlin):
  - `engine/p_roar_ipc.inq` — `AF_UNIX` local socket wire protocol (`KEYS`, `RESIZE`, `GRID`) & fixed ring buffers
  - `engine/p_roar_term_pty.inq` — clean-room PTY constants & `x86_64`/`aarch64` syscall helpers
  - `engine/p_roar_term_vt.inq` — UTF-8 + ANSI/VT100 state machine, fixed scrollback, dirty-row bitmask
  - `engine/p_roar_env_prefix.inq` — `$PREFIX` / `$HOME` layout & environment bounds
  - `engine/p_roar_init_min.inq` — minimal PID 1 / bootstrap phase machine & display selector (`drm`/`fb0`/none)
- `android_ime_bridge/` — razor-thin Android OS UI shim (raw Android SDK only; zero Gradle, zero Kotlin, zero AndroidX):
  - `AndroidManifest.xml` — sets `extractNativeLibs="true"` so Android 10+ allows executing `libinqterm.so`
  - `src/org/inquisition/term/InqTermActivity.java` — launches `InqTermView` and connects `LocalSocket`
  - `src/org/inquisition/term/InqTermView.java` — `InputConnection` IME bridge + Canvas grid painter
- `.github/workflows/build_apk.yml` — builds the `Inquisition` compiler from `Bl00mingR0se/Inquisition-language`, smoke-tests `engine/*.inq`, emits `libinqterm.so` (`arm64-v8a`), and uploads a signed debug `.apk` artifact.

## First Push (Termux, no heredocs)

1. Create an empty repo named **`Inquisition-Termux`** on GitHub under `Bl00mingR0se`.
2. In Termux:
   `mkdir -p ~/Inquisition-Termux && unzip -o Inquisition-Termux-repo-starter-v1.zip -d ~/Inquisition-Termux`
3. `cd ~/Inquisition-Termux && git init -b main && git add . && git commit -m "Initial Inquisition-Termux scaffold"`
4. `git remote add origin https://github.com/Bl00mingR0se/Inquisition-Termux.git && git push -u origin main`

Once pushed, open the **Actions** tab to download `Inquisition-Termux-debug.apk`.
