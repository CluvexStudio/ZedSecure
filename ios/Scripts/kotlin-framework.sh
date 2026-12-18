#!/bin/sh
set -eu

DEST="$SRCROOT/Build/Kotlin/$CONFIGURATION/$SDK_NAME"
PREBUILT="$SRCROOT/Prebuilt/$PLATFORM_NAME/ZedShared.framework"
RESOURCES="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/compose-resources"

mkdir -p "$DEST"
rm -rf "$DEST/ZedShared.framework"

if [ -d "$PREBUILT" ]; then
  cp -R "$PREBUILT" "$DEST/"
  if [ -d "$SRCROOT/Prebuilt/compose-resources" ]; then
    rm -rf "$RESOURCES"
    mkdir -p "$(dirname "$RESOURCES")"
    cp -R "$SRCROOT/Prebuilt/compose-resources" "$RESOURCES"
  fi
  exit 0
fi

if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home 2>/dev/null || true)"
  export JAVA_HOME
fi

cd "$SRCROOT/.."
./gradlew --no-daemon --no-configuration-cache :shared:embedAndSignAppleFrameworkForXcode -Pzedsecure.ios=true
cp -R "shared/build/xcode-frameworks/$CONFIGURATION/$SDK_NAME/ZedShared.framework" "$DEST/"
