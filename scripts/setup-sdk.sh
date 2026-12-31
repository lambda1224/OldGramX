#!/bin/bash
set -e
# shellcheck source=set-env.sh
source "$(dirname "$0")"/set-env.sh "$1"

# Fetching SDK
echo "Checking Android SDK: ${ANDROID_SDK_ROOT}..." && (test -d "$ANDROID_SDK_ROOT" || mkdir -p "$ANDROID_SDK_ROOT")

# Fetching cmdline-tools
CMDLINE_VERSION=$(read-property.sh version.properties version.cmdline_tools)

pushd "$ANDROID_SDK_ROOT"
if [ ! -d "$ANDROID_SDK_ROOT/cmdline-tools/latest" ]; then
  # region @MadeByLLM("gpt-5", id = "windows-sdk-archive")
  if [ ! -f cmdline-tools.zip ]; then
    echo "Downloading cmdline-tools..."
    archive="commandlinetools-${PLATFORM/windows/win}-${CMDLINE_VERSION}_latest.zip"
    wget -O cmdline-tools.zip "https://dl.google.com/android/repository/$archive"
  fi
  # endregion
  echo "Installing cmdline-tools..."
  unzip cmdline-tools.zip -d cmdline-tools
  mv -f cmdline-tools/cmdline-tools cmdline-tools/latest
fi
popd

# Downloading packages
BUILD_TOOLS_VERSION=$(read-property.sh version.properties version.build_tools)
SDK_PACKAGE=$(read-property.sh version.properties version.sdk_package)
CMAKE_VERSION=$(read-property.sh version.properties version.cmake)
ANDROID_NDK_VERSION_PRIMARY=$(read-property.sh version.properties version.ndk_primary)
ANDROID_NDK_VERSION_LEGACY=$(read-property.sh version.properties version.ndk_legacy)

# region @MadeByLLM("gpt-5", id = "windows-sdk-manager")
SDK_MANAGER="$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
if [ "$PLATFORM" = windows ]; then
  SDK_MANAGER+=.bat
fi

yes | "$SDK_MANAGER" --licenses
yes | "$SDK_MANAGER" --update
yes | "$SDK_MANAGER" --install \
  "platforms;$SDK_PACKAGE" \
  "build-tools;$BUILD_TOOLS_VERSION" \
  "ndk;$ANDROID_NDK_VERSION_PRIMARY" \
  "ndk;$ANDROID_NDK_VERSION_LEGACY" \
  "cmake;$CMAKE_VERSION"
# endregion

test -d "$ANDROID_SDK_ROOT" || { echo "ANDROID_SDK_ROOT ($ANDROID_SDK_ROOT) not found!" >&2; exit 1; }
test -d "$ANDROID_SDK_ROOT/ndk/$ANDROID_NDK_VERSION_PRIMARY" || { echo "ANDROID_NDK ($ANDROID_NDK_VERSION_PRIMARY) not found!" >&2; exit 1; }
test -d "$ANDROID_SDK_ROOT/ndk/$ANDROID_NDK_VERSION_LEGACY" || { echo "ANDROID_NDK ($ANDROID_NDK_VERSION_LEGACY) not found!" >&2; exit 1; }

echo "SDK setup is now complete!"
echo "build-tools: ${BUILD_TOOLS_VERSION}, ndk_primary: ${ANDROID_NDK_VERSION_PRIMARY}, ndk_legacy: ${ANDROID_NDK_VERSION_LEGACY}"
