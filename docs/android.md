# Horizon on Android

An early port: the launcher as an app that downloads Minecraft, prepares it on the phone and plays single-player worlds
with touch controls. No PC is needed at any step.

## What the app does

The app is the desktop launcher in its [Glass](design-system.md#glass) look: instances, worlds, packs, screenshots, saved
servers, the mod browser, settings. `MainActivity` and its pages draw it; everything they show and do is the launcher's own
code, run as a program (`horizon-android-launcher`, [the commands](launcher-commands.md) with `--json`).

1. **Setup** (`Setup` and the program `horizon-android-setup`), once per Minecraft version:
   - downloads the version `research-lock.json` pins from Mojang's servers: the jars, the libraries and the assets,
     each checked against its SHA-1. The APK holds none of Mojang's files;
   - downloads a Java 25 runtime for Android
     ([AngelAuraMC's build](https://github.com/AngelAuraMC/angelauramc-openjdk-build), the one PojavLauncher's successor
     installs), checked against the SHA-256 in `main.rs`;
   - runs `horizon-prepare` with it, the same preparation as on a desktop, then deletes Java and the downloads.
     A stopped setup keeps the files it finished.
2. **The game** (`GameActivity` and `libhorizon_android.so`): the native Rust client on Vulkan, or OpenGL ES. No Java
   runs in it.

PojavLauncher runs the Java game itself through a desktop OpenGL layer. Here Java is only a tool for step 1.

## Build it

```sh
rustup target add aarch64-linux-android
export ANDROID_HOME=...          # with build-tools, a platform and an ndk
android/build.sh                 # target/android/horizon.apk, for phones
android/build.sh x86_64          # for the emulator
```

It needs a JDK 17 or newer, but no Gradle, Android Studio or Minecraft files. `HORIZON_ANDROID_GAME` takes an already built
`libhorizon_android.so`, for work on the app alone. `adb install -r target/android/horizon.apk`
installs it, or open the APK on the phone. Updates need the same signing key: `HORIZON_ANDROID_KEYSTORE`.

| Part | Where |
|---|---|
| The activities and the manifest | `android/app` |
| The game's entry, `android_main` | `android/rust/horizon-android` |
| The launcher's commands, a program without its window | `android/rust/horizon-android-launcher`, `launcher/src/cli.rs` |
| Setup, a plain program that also runs on a desktop | `android/rust/horizon-android-setup` |
| Touch controls, suspend and resume | `game/interface/android_*.rs`, `window_handler.rs` (`target_os = "android"`) |

The game's files are in the app's private folder: `resources/`, `game/` (saves, `options.txt`) and `home/` (logs).
`launcher/` is the
launcher's data folder, with a `trash/` of its own: Android has none. An instance plays from `play/<id>/`, links to the
resources, its own folder and `home/`. **Uninstalling the app deletes the worlds** (a world's menu backs it up to a file).
"Copy log" on the Log tab copies the setup's lines and `latest.log`.

## Limits

- **No sign-in, so no multiplayer.** A build that signs players in needs its own Microsoft client ID, approved by Mojang
  ([forking.md](forking.md#microsoft-sign-in-in-a-fork)). Until then the app starts the game with
  `--developer-single-player` and asks the player to confirm that they own Minecraft: Java Edition. Don't distribute it
  without the sign-in and its ownership check.
- **It targets API 28,** because newer targets may not run a downloaded program (the Java runtime). It installs by hand,
  not from Google Play.
- **Native mods don't load yet:** they need a compiler on the phone. The mod browser marks them and doesn't install them.
  `tools/prebuilt_android/` is the start of a mod SDK for phones. WebAssembly mods are compiled by the setup program
  (`HORIZON_ANDROID_COMPILER`); that has not run on a phone yet.
- **No hosted servers, Java instances or game versions to choose:** the game is part of the app and updates with it.
- **Controllers aren't connected yet.** `android_gamepad.rs` reads them, but nothing feeds it.
