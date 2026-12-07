#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Local Ubuntu/WSL preparation. Does not build or install an Android APK.
set -euo pipefail
SOURCE_ROOT="${1:-/mnt/c/Proyectos/indigo-recomp}"
PREFIX=/opt/indigo
JOBS="${INDIGO_JOBS:-12}"
[[ "$JOBS" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid INDIGO_JOBS' >&2; exit 2; }
[[ "$(uname -s)" == Linux && "$EUID" == 0 ]] || { echo 'Run as root inside the dedicated Ubuntu WSL distribution.' >&2; exit 2; }
[[ -f "$SOURCE_ROOT/native-dependencies.lock.json" && -f "$SOURCE_ROOT/runtime.lock.json" ]] || { echo 'Project locks not found.' >&2; exit 2; }
source /etc/os-release
[[ "$ID" == ubuntu && "$VERSION_ID" == 24.04 ]] || { echo 'Ubuntu 24.04 is required.' >&2; exit 2; }
mkdir -p "$SOURCE_ROOT/.local/build-logs" "$PREFIX/cache"
exec 9>"$PREFIX/cache/runtime-build.lock"
flock -x 9
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
exec > >(tee -a "$SOURCE_ROOT/.local/build-logs/bootstrap-$STAMP.log") 2>&1
trap 'echo "Bootstrap failed at line $LINENO; no APK was built or installed." >&2' ERR

export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y --no-install-recommends \
  build-essential cmake autoconf automake libtool pkg-config bison xxd \
  wget curl git unzip zip python3 ca-certificates openjdk-21-jdk-headless \
  libssl-dev libyaml-dev zlib1g-dev libffi-dev libreadline-dev

HELPER="$SOURCE_ROOT/tools/runtime-build.py"
python3 "$HELPER" --source-root "$SOURCE_ROOT" prepare
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME="$PREFIX/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/25.2.9519653"
export GRADLE_USER_HOME="$PREFIX/gradle-home"
export RUBY_BUILD_CACHE_PATH="$PREFIX/cache"
export PATH="$PREFIX/host-ruby/bin:$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/indigo-13114758/bin:$PATH"

if [[ -x "$PREFIX/host-ruby/bin/ruby" ]]; then
  [[ "$("$PREFIX/host-ruby/bin/ruby" -e 'print RUBY_VERSION')" == 3.1.6 ]] || { echo 'Existing host Ruby has another version; preserving it and stopping.' >&2; exit 1; }
else
  RUBY_CONFIGURE_OPTS='--with-openssl-dir=/usr --disable-install-doc' \
  MAKE_OPTS="-j$JOBS" RUBY_BUILD_SKIP_MIRROR=1 \
    "$PREFIX/ruby-build/bin/ruby-build" 3.1.6 "$PREFIX/host-ruby"
fi

# Reject repository drift before sdkmanager selects an SDK revision.
python3 "$HELPER" --source-root "$SOURCE_ROOT" sdk-catalog
sdkmanager --sdk_root="$ANDROID_HOME" --licenses < <(printf 'y\n%.0s' {1..100})
sdkmanager --sdk_root="$ANDROID_HOME" --install \
  'platforms;android-37.0' 'build-tools;36.0.0' 'ndk;25.2.9519653' 'platform-tools'
python3 "$HELPER" --source-root "$SOURCE_ROOT" sdk-verify

mkdir -p "$PREFIX/keys"
chmod 700 "$PREFIX/keys"
if [[ ! -f "$PREFIX/keys/indigo-diagnostic.jks" ]]; then
  (
    umask 077
    keytool -genkeypair -keystore "$PREFIX/keys/indigo-diagnostic.jks" \
      -storetype JKS -storepass android -keypass android \
      -alias indigodiagnostic -keyalg RSA -keysize 3072 -validity 10000 \
      -dname 'CN=Indigo Diagnostics,O=Indigo Android,C=ES'
  )
fi
keytool -list -keystore "$PREFIX/keys/indigo-diagnostic.jks" \
  -storepass android -alias indigodiagnostic >/dev/null
python3 "$HELPER" --source-root "$SOURCE_ROOT" patch
python3 "$HELPER" --source-root "$SOURCE_ROOT" verify
echo 'Local bootstrap prepared. No APK has been compiled or installed. Run build-runtime.sh separately.'
