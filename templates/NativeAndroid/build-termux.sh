#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

cd "$(dirname "$0")"

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$PREFIX/opt/android-sdk}}"
export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"

if ! command -v java >/dev/null 2>&1 || ! command -v javac >/dev/null 2>&1; then
  echo "JDK 21 is required. Install the Termux openjdk-21 package first."
  exit 1
fi
JAVA_MAJOR="$(javac -version 2>&1 | awk '{print $2}' | cut -d. -f1)"
if [ "$JAVA_MAJOR" -lt 21 ]; then
  echo "JDK 21 is required; found Java $JAVA_MAJOR."
  exit 1
fi

if [ ! -f "$SDK_DIR/platforms/android-35/android.jar" ] || [ ! -d "$SDK_DIR/build-tools/35.0.0" ]; then
  SDKMANAGER="$(command -v sdkmanager || true)"
  if [ -z "$SDKMANAGER" ] && [ -x "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" ]; then
    SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
  fi
  if [ -z "$SDKMANAGER" ]; then
    echo "Android SDK 35 / Build Tools 35.0.0 are required, but sdkmanager was not found."
    echo "Install platforms;android-35 and build-tools;35.0.0 with your Android SDK manager, then rerun."
    exit 1
  fi
  set +o pipefail
  yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" "platforms;android-35" "build-tools;35.0.0"
  set -o pipefail
fi

if [ ! -f "$SDK_DIR/platforms/android-35/android.jar" ] || [ ! -d "$SDK_DIR/build-tools/35.0.0" ]; then
  echo "Android SDK platform 35 or Build Tools 35.0.0 are still missing."
  exit 1
fi

if [ ! -x "$PREFIX/bin/aapt2" ]; then
  echo "Termux AAPT2 is missing at $PREFIX/bin/aapt2"
  exit 1
fi

if [ ! -f local.properties ]; then
  printf 'sdk.dir=%s\n' "$SDK_DIR" > local.properties
fi

echo "Building FIXER locally with the Termux AAPT2 override..."
bash ./gradlew --no-daemon assembleDebug

APK="app/build/outputs/apk/debug/app-debug.apk"
if [ ! -f "$APK" ]; then
  echo "Build finished without the expected APK: $APK"
  exit 1
fi

DOWNLOADS="/storage/emulated/0/Download"
if [ -d "$DOWNLOADS" ] || mkdir -p "$DOWNLOADS"; then
  cp "$APK" "$DOWNLOADS/FIXER.apk"
  echo "Ready to install: $DOWNLOADS/FIXER.apk"
else
  echo "APK is available at: $PWD/$APK"
fi
