#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Builds the pinned ARM64 runtime locally. Never installs an APK.
set -euo pipefail
SOURCE_ROOT="${1:-/mnt/c/Proyectos/indigo-recomp}"
JOBS="${2:-12}"
VARIANT="${3:-debug}"
PREFIX=/opt/indigo
[[ "$JOBS" =~ ^[1-9][0-9]*$ ]] || { echo 'Jobs must be a positive integer.' >&2; exit 2; }
[[ "$(uname -s)" == Linux && "$EUID" == 0 ]] || { echo 'Run as root inside the dedicated Ubuntu WSL distribution.' >&2; exit 2; }
[[ -f "$SOURCE_ROOT/native-dependencies.lock.json" ]] || { echo 'Project lock not found.' >&2; exit 2; }
[[ -x "$PREFIX/host-ruby/bin/ruby" ]] || { echo 'Run bootstrap-runtime.sh first.' >&2; exit 2; }
case "$VARIANT" in
    debug) GRADLE_TASK=assembleDebug ;;
    release|baseline) GRADLE_TASK=assembleRelease ;;
    *) echo 'Unknown ARM64 build variant.' >&2; exit 2 ;;
esac
mkdir -p "$PREFIX/cache"
exec 9>"$PREFIX/cache/runtime-build.lock"
flock -x 9
mkdir -p "$SOURCE_ROOT/.local/build-logs"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
exec > >(tee -a "$SOURCE_ROOT/.local/build-logs/build-$STAMP.log") 2>&1
trap 'echo "Build failed at line $LINENO. No APK has been installed." >&2' ERR
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME="$PREFIX/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/25.2.9519653"
export GRADLE_USER_HOME="$PREFIX/gradle-home"
export ARCH=linux-x86_64
export PATH="$PREFIX/host-ruby/bin:$JAVA_HOME/bin:$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$ARCH/bin:$PATH"
HELPER="$SOURCE_ROOT/tools/runtime-build.py"
PROJECT_CONFIG=()
if [[ "$VARIANT" != debug ]]; then
    VERSION="$(python3 "$HELPER" --source-root "$SOURCE_ROOT" release-version --variant "$VARIANT")"
    read -r VERSION_CODE VERSION_NAME <<< "$VERSION"
    PROJECT_CONFIG=(-PindigoReleaseCode="$VERSION_CODE" -PindigoReleaseName="$VERSION_NAME")
fi
python3 "$HELPER" --source-root "$SOURCE_ROOT" patch
python3 "$HELPER" --source-root "$SOURCE_ROOT" verify
python3 "$HELPER" --source-root "$SOURCE_ROOT" sdk-verify
[[ "$(ruby -e 'print RUBY_VERSION')" == 3.1.6 ]] || { echo 'Host Ruby version mismatch.' >&2; exit 1; }
cd "$PREFIX/runtime"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
(
  cd app/jni/mkxp-z
  sh make_xxd.sh
)
(
  cd app/jni
  make ABI=arm64-v8a NPROC="$JOBS"
)
python3 "$HELPER" --source-root "$SOURCE_ROOT" stage-setup-assets
bash ./gradlew ":app:$GRADLE_TASK" --no-daemon --stacktrace --max-workers="$JOBS" \
  -PmkxpAbis=arm64-v8a -PindigoJobs="$JOBS" \
  -PindigoAndroidSources="$SOURCE_ROOT/android/companion/java" \
  -PindigoPartyAssets="$SOURCE_ROOT/android/adapter" \
  -PindigoSetupAssets="$PREFIX/cache/setup-assets" \
  -PindigoLauncherSources="$SOURCE_ROOT/android/app/java" \
  -PindigoReleaseOverlay="$SOURCE_ROOT/android/app/release" \
  "${PROJECT_CONFIG[@]}"
python3 "$HELPER" --source-root "$SOURCE_ROOT" report --stamp "$STAMP" --jobs "$JOBS" --variant "$VARIANT"
echo 'APK compiled and checked locally. Device tests are separate.'
