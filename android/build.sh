#!/bin/sh
# Builds the Android app: target/android/horizon.apk (docs/android.md). No Gradle or Android Studio.
#   android/build.sh [arm64-v8a|x86_64]     x86_64 is for the emulator
# Needs ANDROID_HOME (build-tools, a platform, an ndk), a JDK 17 or newer, and the Rust target.
# HORIZON_ANDROID_KEYSTORE signs with your own key (alias "horizon", password in
# HORIZON_ANDROID_KEYSTORE_PASSWORD); without it, a debug key made once in ~/.android.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
abi=${1:-arm64-v8a}
case "$abi" in
    arm64-v8a) triple=aarch64-linux-android ;;
    x86_64) triple=x86_64-linux-android ;;
    *) echo "unknown ABI $abi" >&2; exit 2 ;;
esac
min_sdk=28
# See AndroidManifest.xml.
target_sdk=28

newest() { ls -d "$1"/* | sort -V | tail -1; }
: "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK}"
tools=$(newest "$ANDROID_HOME/build-tools")
platform=$(newest "$ANDROID_HOME/platforms")/android.jar
ndk=${ANDROID_NDK_HOME:-$(newest "$ANDROID_HOME/ndk")}
llvm=$(ls -d "$ndk"/toolchains/llvm/prebuilt/*)

variable=$(echo "$triple" | tr - _)
upper=$(echo "$variable" | tr '[:lower:]' '[:upper:]')
export "CC_$variable=$llvm/bin/$triple$min_sdk-clang"
export "CXX_$variable=$llvm/bin/$triple$min_sdk-clang++"
export "AR_$variable=$llvm/bin/llvm-ar"
export "CARGO_TARGET_${upper}_LINKER=$llvm/bin/$triple$min_sdk-clang"
# Phones with 16 KiB pages load only libraries aligned for them.
export "CARGO_TARGET_${upper}_RUSTFLAGS=-Clink-arg=-Wl,-z,max-page-size=16384"
cargo build --locked --profile fast --target "$triple" -p horizon-android -p horizon-android-setup

out="$root/target/android"
built="$root/target/$triple/fast"
stage="$out/stage"
rm -rf "$stage"
mkdir -p "$stage/apk/lib/$abi" "$stage/res/mipmap-xxxhdpi" "$stage/classes" "$stage/gen"
strip="$llvm/bin/llvm-strip"
"$strip" -o "$stage/apk/lib/$abi/libhorizon_android.so" "$built/libhorizon_android.so"
# A program, named as a library so that Android unpacks it where it may be run.
"$strip" -o "$stage/apk/lib/$abi/libhorizon_setup.so" "$built/horizon-android-setup"
cp "$llvm/sysroot/usr/lib/$triple/libc++_shared.so" "$stage/apk/lib/$abi/"

# The version folder that setup prepares from: Horizon's own files only.
parity=mods/horizon/src/test/java/dev/horizonlab/parity
mkdir -p "$stage/apk/assets/setup/$parity"
cp research-lock.json "$stage/apk/assets/setup/"
cp "$parity"/*.java "$stage/apk/assets/setup/$parity/"

cp -R android/app/res/. "$stage/res/"
cp docs/media/icon-256.png "$stage/res/mipmap-xxxhdpi/icon.png"
"$tools/aapt2" compile --dir "$stage/res" -o "$stage/res.zip"
"$tools/aapt2" link -I "$platform" --manifest android/app/AndroidManifest.xml \
    --min-sdk-version "$min_sdk" --target-sdk-version "$target_sdk" \
    --version-code "$(($(git log -1 --format=%ct) / 60))" --version-name "$(git describe --always --dirty)" \
    --java "$stage/gen" -o "$stage/unsigned.apk" "$stage/res.zip"
find android/app/java "$stage/gen" -name '*.java' > "$stage/sources"
javac -nowarn -Xlint:-options --release 11 -cp "$platform" -d "$stage/classes" @"$stage/sources"
find "$stage/classes" -name '*.class' > "$stage/class-files"
"$tools/d8" --release --min-api "$min_sdk" --lib "$platform" --output "$stage/apk" \
    @"$stage/class-files"
(cd "$stage/apk" && zip -qr "$stage/unsigned.apk" .)

password=${HORIZON_ANDROID_KEYSTORE_PASSWORD:-android}
keystore=${HORIZON_ANDROID_KEYSTORE:-}
if [ -z "$keystore" ]; then
    keystore="$HOME/.android/horizon-debug.keystore"
    mkdir -p "$HOME/.android"
    [ -f "$keystore" ] || keytool -genkeypair -keystore "$keystore" -alias horizon \
        -storepass "$password" -keypass "$password" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Horizon debug"
fi
"$tools/zipalign" -f 4 "$stage/unsigned.apk" "$stage/aligned.apk"
HORIZON_KS_PASS=$password "$tools/apksigner" sign --ks "$keystore" --ks-key-alias horizon \
    --ks-pass env:HORIZON_KS_PASS --out "$out/horizon.apk" "$stage/aligned.apk"
echo "$out/horizon.apk"
