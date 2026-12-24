the one official source of this port, anywhere else is NOT done by me
## Fork notes (skoped/SMO-android-port)

This is a fork of [Deez-coder/SMO-android-port](https://github.com/Deez-coder/SMO-android-port) at beta 0.6. All upstream credit and the GPL-3.0 licence stay; this fork adds the changes below on top of it. This fork still holds no game code, no game assets, no keys and no firmware: you need your own copy of the game.

### 1. Material 3 Expressive launcher

`android/java/com/mobileodyssey/game/LauncherActivity.java` is redesigned:
- Deep plum surfaces, coral primary colour, mint and gold accents, big rounded tonal cards, bold weights.
- Pill tab chips that slide horizontally, and a short rise-and-fade when a page opens.
- A large "Play" card on the Game page with four status chips (game files, graphics driver, FPS limit, CPU boost).
- Settings use segmented pill button groups, sliders with a value pill, and switches with a clear on/off track.
- Every upstream feature is still there: keys import and remove, NSP/XCI import, folder import, saves export/import, driver install/remove, logs export, benchmark, controller bindings, layout editor. The in-game menu uses the same colours; button text turns dark on light buttons.

### 2. Performance and heat (native source changes)

- **CPU boost now defaults to `auto`** (`runtime/gfx_options.c`: `DEF_BOOST "auto"`). On Android the default warm path used to be "Always", which kept CPU clocks high all the time. One-time migration in the launcher: an existing `graphics.ini` that still has `boost = on` (the old default) is moved to `auto` once; if you choose "Always" later, that choice is kept.
- **Thermal guard** (`runtime/android/android_perf.c`): while boost is on, it pauses the boost spin when Android reports thermal status >= moderate (2) or battery temperature >= 43.0 °C, and resumes when the phone is cool. Set `SMO_BOOST_THERMAL=0` to turn it off.
- The launcher shows the new boost mode on the Game page and the Graphics page warning still appears when boost is not Off.

### 3. Real touch controls and icon set (native source changes)

- New flat illustrated SDF icons drawn by the present-pass shader (`runtime/nvn_vk_draw.c`, glyph ids 20-38): Mario jump, Cappy throw with wind lines, Cappy return, Cappy spin, ground pound, dive, roll, long jump, crouch, T-Rex roar, Bullet Bill, Cheep Cheep, frog (green accent), camera reset (L/R), map (-), pause (+), first-person eye (R3), menu (EXIT). D-pad arrows keep ids 12-15.
- New thumb layout in `runtime/android/nnpad_android.c` (`k_buttons`, `k_stick`) and the same defaults in `LayoutEditorActivity.DEF`: bigger A and B on the right side, X/Y around them, ZL/ZR at the top corners, L/R below them, sticks at bottom left and centre. The custom layout editor and one-handed option keep working.
- Glyph meanings are stored in the `TouchShape.icon` field (`runtime/android/android_host.h`).

### 4. Mods page

The Mods tab now lets you:
- **Add a mod file (.zip)** or **Add a mod folder** (system file picker).
- See every installed mod with its file count and size, a **path card** showing the mod folder (`.../files/mods`), an **on/off switch** and a **Remove** button (with confirmation).
- Mods are read when the game starts; changing a switch writes `config/mods.ini` (`<name> = off`).

Mod format (same as upstream `runtime/nnfs.c` `mods_load`): each mod is a folder under `mods/`, for example `mods/MyMod/romfs/...` or `mods/MyMod/<path>`. A mod `.zip` that holds one top folder is flattened when installed, so both `MyMod/romfs/...` and `romfs/...` at the zip root work. Mods load in alphabetical order; for the same file the first mod by name wins.

### 5. Adaptive controls (native source changes)

`android_controls_set_game(int state)` (0 normal, 1 Cappy away, 2 T-Rex, 3 Bullet Bill, 4 Cheep Cheep, 5 frog) and `android_controls_set_hidden(int)`:
- **Always on:** buttons that do nothing are hidden when controls are hidden (loading screen via `GameActivity`, in-game menu via `nativeMenuOpen`/`native_hold`). ZL/ZR held swaps A/B to the long jump icon and X/Y to the roll icon. When Cappy is away, X/Y switch to the Cappy return icon; on a capture, X/Y are hidden and A/B show the capture icon.
- **Best effort:** the capture-state detection reads the player nerve name in `runtime/smo_nerve.c`. It needs the function list TSV (`SMO_FUNCTIONS`, default `..\functions\main_functions.tsv`), which `tools/android/push_data.py` does not push. If the list is missing, the tracker stays off silently and only the always-on states above apply. `SMO_ADAPTIVE=0` turns the adaptive behaviour off.

### 6b. GameBanana mod browser (0.6.2)

The Mods tab also lists Super Mario Odyssey mods from [GameBanana](https://gamebanana.com/games/6376) (game id 6376, checked with the public API `Util/Game/NameMatch`).
- Each row shows the cover picture, the mod name, the author, the category and the download count.
- **Download** asks the GameBanana API for the mod's file list, downloads the chosen `.zip` and installs it into `mods/` with the same code as the manual `.zip` install (flat files or one top folder). The installed mod then shows in the installed list with its on/off switch and Remove.
- If a mod has more than one file, a dialog lets you pick one; the mod is then stored as `mods/<mod name> - <file name>/`.
- The mod list and cover pictures are cached in `files/cache/` for offline use. Manual install (zip and folder) stays.
- Mods belong to their authors; GameBanana is credited on the page with an **Open GameBanana** button.
- The app now asks for the `INTERNET` permission for this page and the Drivers page.

### 6e. GameBanana search, Load more, lighter download counts (0.6.3)
- **Search box:** type words and tap **Search** (or the keyboard's search key) to search all Super Mario Odyssey mods on GameBanana, not only the newest 15. It uses `Util/Search/Results?_sModelName=Mod&_sSearchString=…&_idGameRow=6376`. An empty box and Search go back to the newest mods.
- **Load more:** each tap loads the next page of 15 from `Game/6376/Subfeed` and adds it to the list below (duplicate mods are skipped). The button hides when GameBanana says the last page was reached (`_aMetadata._bIsComplete`).
- **Search and pages are cached:** `files/cache/gb_mods.json` holds the list and `files/cache/gb_mods_meta.json` the search text, page and "more" flag, so the page reopens as you left it (also offline).
- **Lighter download counts:** one `api.gamebanana.com/Core/Item/Data` call per page returns the download count of every mod on the page (up to 15 in one request). Before, each mod needed its own `Mod/{id}/ProfilePage` request. If the count call fails, the rows show "downloads: —" and the list still loads.

### 6c. Turnip driver manager from GitHub (0.6.2)

The port already has the hook: `runtime/android/android_driver.c` loads a custom Vulkan driver from `files/driver` (a `meta.json` plus the driver `.so`) through libadrenotools when `graphics.ini` has `driver = custom`. The new **Drivers** tab builds on it:
- **Mesa Turnip builds (GitHub)** lists Adreno 8xx builds from `The412Banner/Banners-Turnip` (A8xx, Banners-AIO; README lists Adreno 810-840 and 850), `K11MCH1/AdrenoToolsDrivers` (`turnip_a8xx.zip`) and `StevenMXZ/Adreno-Tools-Drivers` (Gen8). All three were checked to cover Adreno 840 in the Snapdragon 8 Elite Gen 5 (SM8850). The page shows your chip (`Build.SOC_MODEL`).
- **Get** downloads the zip and unpacks it under `files/drivers/<name>/`. The list of builds and downloads is cached for offline use.
- **Use** copies that driver to `files/driver` and sets `driver = custom`. **Switch to the phone's own driver (stock)** sets `driver = system`. A driver change takes effect at the next game start.
- Manual driver package install and removal stay on the same page.

### 6d. UI fixes (0.6.2)
- **Export save… button:** the text colour now follows the button state: dark text on the mint pill when enabled, pale text on a dark grey pill when disabled. The same rule applies to every button, including Play.
- **Tab row:** all six tabs (Game, Graphics, Controls, Advanced, Mods, Drivers) share the screen width and shrink their text a little when the font is large, so "Advanced" is no longer clipped at the right edge.

### 6f. Themed icon: Cappy (0.6.3)
- The attached Cappy picture (Super Mario Odyssey) was redrawn as clean vector art and saved as `tools/android/ic_launcher_monochrome.svg`: one flat black path on a transparent background, viewBox 108 x 108, fitted to the 66 dp safe circle.
- `tools/android/make_icon.py` now writes `drawable/ic_launcher_monochrome.xml` (Android vector drawable with the same path) and adds `<monochrome android:drawable="@drawable/ic_launcher_monochrome" />` to `mipmap-anydpi-v26/ic_launcher.xml`. Android 13+ launchers use it for **Themed icons** and tint it with the wallpaper colours. The normal (non-themed) icon is unchanged.

### 6. App icon

`tools/android/make_icon.py` draws a clean, flat placeholder: a bold coral ring and a mint dot on a deep plum field. It is a normal adaptive icon: one background PNG + one foreground PNG per density (`mipmap-mdpi` ... `mipmap-xxxhdpi`), the themed layer (`drawable/ic_launcher_monochrome.xml`, from the Cappy SVG) and `mipmap-anydpi-v26/ic_launcher.xml`. To swap the normal icon, edit the colours/drawing in `background()` and `foreground()`, or set `SMO_ICON=/path/picture.png` (with transparency) to put your own picture in the middle. Manifest version bumped to 0.6.4 (69).

### 7. 0.6.4: game launch crash fix, custom driver guard

The game closed right after it started on the OnePlus CPH2747 (SM8850, Android 17) with the v0.6.2 build. From the code, the only v0.6.2 change that reaches the game process is the new Drivers tab: **Use** copies a Turnip driver to `files/driver` and writes `graphics.ini driver = custom`. The runtime (`runtime/android/android_driver.c`) then loads that driver instead of the phone's own driver. The Turnip builds on that page are experimental on this phone, so the game gets a black picture (the 60 fps counter and the touch controls still draw) and closes. The other v0.6.2 changes cannot break the startup: the `INTERNET` permission, the tab row and the button colours are UI only.

Guard added in the launcher (`LauncherActivity.java`, `GameActivity.java`):
- **Unusable package off (stock):** before every game start the package in `files/driver` is checked. `meta.json` `libraryName` (or the first `.so`) must name a real AArch64 (64-bit ARM) shared library, at least 64 KB, and `minApi` must not be newer than the phone. A bad package is switched off (`graphics.ini driver = system`) and the phone's own driver is used.
- **Automatic fallback:** every game start with a custom driver writes a trial marker. `GameActivity` writes a clean-exit marker when the player leaves through Exit or Restart. If the game ends early (under 3 minutes) without that marker, the app switches to `driver = system`, shows "Switched back to the phone's own driver", and the next Play uses stock.
- **No bad activations:** Get, Use and Install a driver package (.zip) check the package before making it active. The Drivers tab shows why a package is not used, and the last driver that failed to start.
- **Fresh installs:** the boost `on` to `auto` migration now waits until the runtime has written `graphics.ini` on the first game start, so it also applies to a new install.
- Diagnostics are in the exported logs too (`info.txt`: `custom driver`, `graphics driver`, `driver failed`).

If the game still closes with the phone's own driver, send the `Advanced` -> `Export logs...` zip: `info.txt`, `log.txt` and `logcat.txt` name the cause.

### What the CI APK contains (important)

**The new touch controls and icon set cannot be built on CI. They are in the fork's native C source (`runtime/android/nnpad_android.c`, `runtime/nvn_vk_draw.c`, `runtime/android/android_main.c`) and are part of `libsmo.so`. `libsmo.so` must be linked together with the lifted game code (`build/lift/main`, 257 objects) and the generated tables (`build/android/gen`), which come from your own game dump. So the CI APK keeps the upstream 0.6 `libsmo.so` and its old round white controls. WINDOWS_BUILD.md gives the exact steps to build the native runtime on your own PC with your dump.**

The lifted game code that `libsmo.so` is built from (`build/android/lift/main/*.c`, `build/android/gen/*`) is made from a game dump the builder owns and is not in this repository. So the GitHub Actions build (`.github/workflows/build-apk.yml`):
1. downloads the upstream release `b0.6` asset `odyssey-0.6.apk`,
2. takes its `lib/arm64-v8a/*.so` (native runtime + libadrenotools hooks),
3. builds the fork's launcher with `tools/android/build_apk.py --abi arm64-v8a`,
4. publishes `app-debug.apk` as a GitHub release (tag `v0.6.4`) and as a workflow artifact.

**Therefore the CI APK has the new launcher, Mods page, Material 3 screens, driver guard, boost migration in the launcher and the new icon, but the native runtime is the upstream 0.6 one.** The old round white controls in the CI APK are expected. The native C changes (icon set, new thumb layout, adaptive controls, boost default in the runtime, thermal guard) are in the source only and become active when you build the native runtime yourself with your own game dump: follow WINDOWS_BUILD.md (also `BUILDING.md` and `tools/android/build_runtime.py`; `tools/android/build_apk.py` then uses your `libsmo.so`).

The CI APK is **debug-signed with a newly generated key on every run**. It cannot install over the upstream release (which has its own key) or over another CI build. Uninstall the old app first — this deletes imported game files and cache. If you want update-in-place, build with your own stable key.

### Test on your phone (OnePlus CPH2747, Android 17)

Not verified here: no phone and no emulator were available. Please check:
- Game start (the urgent fix): with v0.6.4 installed over the old build (or fresh), open the Drivers tab and tap **Switch to the phone's own driver (stock)**, then Play. The game should start. If the previous graphics.ini had `driver = custom` and a Turnip driver, the app now turns that off by itself when it cannot start.
- Driver fallback: with a Turnip driver active, press Play. If the game closes within 3 minutes without Exit, the launcher must show "Switched back to the phone's own driver"; tap Play again and it starts on stock.
- Drivers tab: shows the active driver, why a bad package is not used, and the last driver that failed.
- Launcher: all six tabs open; every old button works; text is readable; nothing under the status bar or navigation bar.
- Mods: install a mod .zip, switch on/off, remove; search and Load more work.
- Controls: the CI APK still shows the old round white controls (upstream `libsmo.so`). The new illustrated icons, thumb layout and adaptive controls only show after the native build from WINDOWS_BUILD.md with your own dump.
# SMO Android Port

*Super Mario Odyssey* (version 1.0.0) running natively on Android, built on the static recompilation from
[smo-recomp](https://github.com/Coz-0/smo-recomp).

The game runs natively. Its ARM64 code is translated to C ahead of time and compiled for Android with the NDK, with no CPU interpreter, JIT or compatibility layer in between, and this project's runtime takes care of the rest: the console's system libraries, NVN graphics (on Vulkan), shaders, audio, input and the file system.

There's no game code, no game assets, no keys and no firmware in this repo. You need your own copy of the game and keys dumped from your own console.

Made with AI. Most of the code was written by Claude, Anthropic's AI assistant (through Claude Code), with the project's creator directing it, reviewing it and testing it on a real phone. Expect some rough edges, and if something breaks, please send logs (see below).

Community: join the [Discord server](https://discord.gg/b9GN2Ypktw) to talk about the port, get help and share how it runs on your phone.

## Status: beta 0.6

The game boots, plays and saves. Here's how it runs on the dev's phone, on the phone's own driver.

Galaxy S24 Ultra (Snapdragon 8 Gen 3 / Adreno 750): about 58 to 60 fps in Cascade at 100% scale.

More device benchmarks will be added here as more logs come in.

Your results will likely be different. Speed depends a lot on the phone's chip, its GPU driver, how warm it gets and your settings, so we'd love to hear how yours does. Custom drivers are optional. The first start builds the graphics for your phone behind a progress bar, which takes a few minutes, but only once (and again after an update that changes the shaders). When you update, install the new APK over the old one. Uninstalling deletes those built graphics and your game files, and the next start has to build everything again.

New in 0.6: two players (the touch controls as player 2 beside a controller), widescreen on by default, fewer loading stutters on Mali and PowerVR phones, fixes for a black picture on some Mali phones and a black screen at start, and a check for damaged game dumps at import. The full list is in [CHANGELOG.md](CHANGELOG.md).

## What you get

Game. Import your own game right in the app: your `prod.keys`, then your NSP or XCI of 1.0.0 (base game, no update). The keys stay in the app's private storage until you remove them. Steady game speed keeps the game at its normal speed even below 60 fps, and the FPS limit goes from 20 to 60. Saves can be exported and imported as a .zip (your current save is kept as a backup). RomFS mods can be turned on and off in the app.

Graphics. A Vulkan 1.3 renderer with docked (1080p) or handheld (720p) resolution, scale presets or your own resolution scale, upscalers (bilinear, bicubic and more) for any scale under 100%, FXAA, sharpening and anisotropic filtering, plus an FPS counter and a performance overlay (average fps, 1% low, frame time). On phones wider than 16:9 the game fills the screen (widescreen, on by default). It uses your phone's own Vulkan driver by default. On Snapdragon you can also load custom AdrenoTools driver packages (like Mesa Turnip).

Frame generation (beta). One extra frame is made after each real one, so the game shows 60 frames a second while running at 30. It looks smoother, and the controls react like at 30 fps. Set it to Off, On or Auto in the app or the in-game menu. Auto turns it on only while your phone can't hold 60 but can keep up with frame generation. Quality High gives Mario, enemies and other moving objects their own motion, and Fast follows only the camera for slower GPUs.

CPU boost. Keeps the phone's CPU clocks up so heavy scenes hold the frame rate, set to Auto, Always or Off. It does what you set, and the app shows a note about its heat and battery cost while it is on.

Controls. On-screen touch controls with Switch-style button icons, and a layout editor to move and resize every button and stick. Any controller Android sees as a gamepad works, with button rebinding in the app. The house button on the touch controls (or the controller's Home button, rebindable) opens the in-game menu, where you can change settings while the game is paused, restart, or exit. Exit waits for any save in progress, then takes you back to the app's menu. Motion controls use your phone's sensors, and the sensors stay off while motion controls are off. For the game's two-player mode, the touch controls can be player 2 (Cappy) while a controller is player 1 (Mario), or two controllers can play.

When something goes wrong. Advanced, then Export logs, makes a .zip with the game's logs, a crash log, your settings and your phone model. Every 10 seconds the log notes the fps, 1% low, CPU clocks, heat, frame generation's state, and where each frame's time went (GPU, game logic, shader building), and it also notes your phone's RAM and memory use, so a slowdown or a stutter on your phone can be tracked down. No saves, keys or game files in there.

## What you need

Android 11 or newer on 64-bit ARM. Phones with an ARMv8.2 processor or newer use the main APK, and older ARMv8.0 or 8.1 phones (like Snapdragon 680 / 665 / 662) use the `-armv8.0` APK. The app tells you if you need it.

Vulkan 1.3 (the app warns you if your phone's driver is older), about 8 GB of free space for the game files, and your own *Super Mario Odyssey* 1.0.0 dump and `prod.keys` from your own console.

## Getting started

Install the APK and open it. On the Game tab, use Import prod.keys, then Import from NSP / XCI. Then press Play.

The settings live on the Graphics, Controls, Advanced and Mods tabs.

## Building it yourself

The full steps are in [BUILDING.md](BUILDING.md). In short: extract your dump with `scripts/setup.py` (your own keys and game), lift the game's code to C with `tools/lifter` using `SMO_LAYOUT=android`, then compile and package it with `tools/android/build_game.py`, `build_runtime.py` and `build_apk.py` (`--release` gives you a signed release APK). Set `SMO_ARCH=armv8.0` for the ARMv8.0 build.

The lifted code is made from your own copy of the game, so an APK built this way contains code derived from the game.

## Found a problem?

Please report it here on GitHub: open an [issue](https://github.com/Deez-coder/SMO-android-port/issues) with your phone model, what happened, and the .zip from Advanced, Export logs. Reports from phones other than the S24 Ultra help the most, especially Mali and Exynos ones.

You can also ask for help on the [Discord server](https://discord.gg/b9GN2Ypktw).

## Notice

SMO Android Port is made by holdup.lethimcook (quandaile on Reddit), with code written by Claude (Anthropic's AI assistant) under their direction. It builds on the static recompilation from [smo-recomp](https://github.com/Coz-0/smo-recomp) by Coz-0.

The source is licensed under GPL-3.0-or-later. If you copy, fork or redistribute this project or a modified version of it, you must keep this notice and the license, say that your version is based on SMO Android Port (with a link to this repository), and mark what you changed.

The official source is https://github.com/Deez-coder/SMO-android-port. Builds from anywhere else are not made by us.

## Legal

This project is not affiliated with, endorsed or sponsored by Nintendo. *Super Mario Odyssey* and *Nintendo Switch* are trademarks of Nintendo and are named only to say what this software works with. This repository contains only source code and documentation under GPL-3.0-or-later (see [LICENSE](LICENSE)). It contains no game code, binaries, assets, keys or firmware, and it does not help anyone obtain them. You must own the game and dump it yourself.

## Credits

Big thanks to everyone here.

holdup.lethimcook (Discord), quandaile (reddit): creator of the Android port. Direction, design, testing and play-testing.

u/CAPELINI_W (reddit): extensive testing on Mali, and patience with me.

Claude (Anthropic's AI assistant, used through Claude Code): co-developer. Wrote much of the Android port's code (the Android host, the Vulkan renderer's work for phones, the launcher, frame generation, the graphics options) and the measurements in PROGRESS.md.

[smo-recomp](https://github.com/Coz-0/smo-recomp) by Coz-0: the static recompilation of Super Mario Odyssey (the lifter, the runtime, the NVN-to-Vulkan renderer and the shader translator) that this port is built on.

[ssbu-recomp](https://github.com/Denkishi/ssbu-recomp) by Denkishi: the design and runtime smo-recomp builds on.

[SuperMarioWonderRecomp](https://github.com/hesanaltdoesgithub/SuperMarioWonderRecomp): the reference for the Android host (NativeActivity, a fixed guest mapping, an APK built without Gradle).

[LAS Recomp](https://github.com/peiikai/LASRecomp) by peiikai (MIT): read for its phone GPU findings. Chunked submissions and the split pass barriers come from there.

[Power Moon Recomp](https://gitlab.com/zzzarathustra-dev/power-moon-recomp) by u/zzzarathustra-dev (MIT): the optimizations and findings borrowed for this port, including the strict vertex math and the game's GPU timers in Switch ticks. Licence in `docs/licenses/`.

[Super Odyssey PC Recomp](https://github.com/Simon3Sarkis/super-odyssey-pc-recomp) (MIT, by its contributors and those of LAS Recomp and Power Moon Recomp): frame generation's camera motion vectors follow its camera reading and motion vector shader.

[nxnative](https://github.com/seedds/nxnative): its issue tracker explained the see-through triangle in the Cascade waterfall mist. Read for ideas only, none of its code is included.

[OdysseyDecomp](https://github.com/MonsterDruide1/OdysseyDecomp) by MonsterDruide1 and contributors: the decompilation project, used as a reference only. None of its code is included.

[libadrenotools](https://github.com/bylaws/libadrenotools) by bylaws (BSD-2-Clause): loads custom Vulkan drivers.

[Mesa](https://mesa3d.org/)'s Turnip driver and K11MCH1's [AdrenoToolsDrivers](https://github.com/K11MCH1/AdrenoToolsDrivers) builds: the custom driver tested.

The Eden, yuzu/suyu and Ryujinx emulators: their sources and documentation were consulted for console behaviour, Maxwell shader instructions and how emulators handle drivers, pipelines and resolution. Where used, they are cited in the code, and their code is not copied.

[shaderc / glslang](https://github.com/google/shaderc) (Google, Khronos): GLSL to SPIR-V on the phone.

[stb_truetype](https://github.com/nothings/stb) by Sean Barrett: font rendering.

[Unicorn](https://www.unicorn-engine.org/) and [Capstone](https://www.capstone-engine.org/): reference CPU emulation and disassembly for testing the lifter.

[SDL3](https://github.com/libsdl-org/SDL): controllers in the Windows build.

FXAA after Timothy Lottes (NVIDIA). The sharpening follows the idea of AMD FidelityFX Contrast Adaptive Sharpening.

The Android NDK and SDK, and the Vulkan SDK.

The Windows project's own README is kept in [docs/PC_README.md](docs/PC_README.md).
