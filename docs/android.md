# Horizon on Android

An early port: an app that downloads Minecraft, prepares it on the phone and plays single-player worlds with touch
controls. No PC is needed at any step.

## What the app does

1. **Setup** (`SetupActivity` and the program `horizon-android-setup`), once per Minecraft version:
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

It needs a JDK 17 or newer, but no Gradle, Android Studio or Minecraft files. `adb install -r target/android/horizon.apk`
installs it, or open the APK on the phone. Updates need the same signing key: `HORIZON_ANDROID_KEYSTORE`.

| Part | Where |
|---|---|
| The activities and the manifest | `android/app` |
| The game's entry, `android_main` | `android/rust/horizon-android` |
| Setup, a plain program that also runs on a desktop | `android/rust/horizon-android-setup` |
| Touch controls, suspend and resume | `game/interface/android_*.rs`, `window_handler.rs` (`target_os = "android"`) |

The game's files are in the app's private folder: `resources/`, `game/` (saves, `options.txt`) and `home/` (logs).
**Uninstalling the app deletes the worlds.** "Copy log" on the first screen copies the setup's lines and `latest.log`.

## Limits

- **No sign-in, so no multiplayer.** A build that signs players in needs its own Microsoft client ID, approved by Mojang
  ([forking.md](forking.md#microsoft-sign-in-in-a-fork)). Until then the app starts the game with
  `--developer-single-player` and asks the player to confirm that they own Minecraft: Java Edition. Don't distribute it
  without the sign-in and its ownership check.
- **It targets API 28,** because newer targets may not run a downloaded program (the Java runtime). It installs by hand,
  not from Google Play.
- **WebAssembly and native mods don't load:** the guest stack check doesn't know Android, and there is no compiler.
- **Controllers aren't connected yet.** `android_gamepad.rs` reads them, but nothing feeds it.
