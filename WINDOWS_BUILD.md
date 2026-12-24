# Build the native runtime on Windows (new touch controls, your own dump)

The touch controls, their new icons and the adaptive behaviour are in the fork's native C source
(`runtime/android/nnpad_android.c`, `runtime/nvn_vk_draw.c`, `runtime/android/android_main.c`,
`runtime/gfx_options.c`, `runtime/android/android_perf.c`). They are part of `libsmo.so`, and `libsmo.so` is
linked together with the lifted game code (`build/lift/main`, 257 objects) and the generated tables
(`build/android/gen`). Those are made from your own game dump and are not in this repository, so the CI APK
cannot contain the new controls. Build on your PC with your own dump to get them.

Everything below is run in **Git Bash** on Windows 11. Use paths without spaces (a junction like `C:\smo`).
The commands are the same as `BUILDING.md`, shortened for this fork.

## 1. Install the tools

| Tool | Version / notes |
|---|---|
| Git for Windows | gives you Git Bash |
| Python 3.12 (64-bit) | tick "Add python.exe to PATH" |
| Temurin JDK 17 | set `JAVA_HOME` to its folder (for example `C:\smo\toolchain\jdk`) |
| Android SDK command-line tools | install `platform-tools`, `platforms;android-35`, `build-tools;35.0.0`, `ndk;28.2.13676358` (set `ANDROID_HOME` to the SDK folder) |

Put the SDK and the game dump under paths without spaces. Example: `C:\smo\toolchain\sdk`,
`C:\smo\dump` (your base game 1.0.0 `.nsp` with `[0100000000010000]` in its name, and your `prod.keys`).

## 2. Get the fork and the Python packages

```bash
cd /c/smo
git clone https://github.com/skoped/SMO-android-port.git smo-android
cd smo-android
py -3.12 -m venv .venv
.venv/Scripts/python -m pip install --upgrade pip
.venv/Scripts/python -m pip install pycryptodome lz4 zstandard capstone unicorn numpy Pillow PyYAML
```

Set the Android paths (use your own folders):

```bash
export ANDROID_HOME='C:/smo/toolchain/sdk'
export ANDROID_NDK='C:/smo/toolchain/sdk/ndk/28.2.13676358'
export JAVA_HOME='C:/smo/toolchain/jdk'
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
```

## 3. Make the lifted game code from your dump (about 1 hour, once)

`D` is the folder with your dump files, `K` is your `prod.keys` file.

```bash
D='C:/smo/dump'; K='C:/smo/dump/prod.keys'
.venv/Scripts/python scripts/setup.py --dump "$D" --keys "$K" --only extract
.venv/Scripts/python scripts/setup.py --dump "$D" --keys "$K" --only romfs
.venv/Scripts/python scripts/setup.py --dump "$D" --keys "$K" --only functions
export SMO_LAYOUT=android
.venv/Scripts/python tools/lifter/recomp.py full
.venv/Scripts/python tools/lifter/gen_tables.py
.venv/Scripts/python tools/lifter/gen_sdktest.py
.venv/Scripts/python tools/lifter/sdklift.py gen
```

`--only romfs` copies about 5 GB into `build/romfs`; it is only needed if you also want to push game files
with `push_data.py` (the app can import them itself instead).

## 4. Compile and link the game with the fork's native runtime (about 40 to 60 minutes)

```bash
.venv/Scripts/python tools/android/build_shaderc.py
.venv/Scripts/python tools/android/build_game.py 6 --abi arm64-v8a
.venv/Scripts/python tools/android/build_runtime.py --abi arm64-v8a
.venv/Scripts/python tools/android/build_apk.py --abi arm64-v8a
```

The APK is `build/android/smo-arm64-v8a.apk`. `build_runtime.py` must print `runtime: ... 0 failed` and
`linked build/android/arm64-v8a/lib/libsmo.so`. That `libsmo.so` now has the fork's controls and icons.

Optional: custom Vulkan drivers (Turnip) need `libadrenotools` built once from source into
`../external/libadrenotools` before `build_runtime.py` (see `BUILDING.md`, "Optional: a custom Vulkan
driver"). Skip it if you only want the phone's own driver.

## 5. Install it on the phone

Connect the phone by USB with USB debugging on, then:

```bash
.venv/Scripts/python tools/android/build_apk.py --abi arm64-v8a --install
```

Or copy the APK to the phone and open it. The debug build is signed with a new key on your PC, so uninstall
the old app first if Android says "App not installed". Uninstalling deletes the imported game files, so
import `prod.keys` and the game again in the app (or push files with
`.venv/Scripts/python tools/android/push_data.py` if you ran the `romfs` step).

Check on the phone: open the app, press Play, and look at the touch controls: the new illustrated icons,
the new thumb layout, no controls on the loading screen or in the in-game menu, ZL/ZR held swaps the
A/B and X/Y icons.
