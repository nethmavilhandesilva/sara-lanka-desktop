#!/bin/bash
# Makes the installer for the computer this runs on, with jpackage.
#
#   JAVA_HOME     JDK 11 with JavaFX: the program runs on it, also on Windows 7
#   JPACKAGE_JDK  JDK 17: only for its jpackage command, which JDK 11 does not have
#
# Run "mvn package" first. The installer is written to target/installer.
set -euo pipefail
cd "$(dirname "$0")/.."

NAME="Sara Lanka Desktop Java"
VERSION="${APP_VERSION:-2.0.0}"
MODULES="java.base,java.desktop,java.logging,java.management,java.naming,java.net.http,java.sql,javafx.controls,javafx.media,jdk.crypto.ec,jdk.httpserver,jdk.unsupported"

# A Java 11 runtime with only the parts the program needs
rm -rf target/runtime target/image target/installer
"$JAVA_HOME/bin/jlink" --add-modules "$MODULES" --strip-debug --no-header-files --no-man-pages --output target/runtime

# The program with its runtime; the launcher comes from JDK 17, everything else from Java 11
"$JPACKAGE_JDK/bin/jpackage" --type app-image --name "$NAME" --app-version "$VERSION" --vendor "Sara Lanka" \
    --runtime-image target/runtime --input target/app --main-jar sara-lanka-desktop.jar --main-class lk.saralanka.desktop.Launcher \
    --java-options -Dfile.encoding=UTF-8 --icon "packaging/${ICON:?}" --dest target/image

case "$(uname -s)" in
    Darwin)
        APP="target/image/$NAME.app"
        mkdir -p target/installer
        # Apple computers only start signed programs; without a paid certificate this is a local signature
        codesign --force --deep --sign - "$APP"
        ditto -ck --keepParent "$APP" "target/installer/$NAME.zip" # for the updater
        "$JPACKAGE_JDK/bin/jpackage" --type dmg --name "$NAME" --app-version "$VERSION" --app-image "$APP" --dest target/installer
        ;;
    *)
        # exe: for people; msi: for the updater. The upgrade id stays the same for ever, so a new version replaces the old one
        for type in exe msi; do
            "$JPACKAGE_JDK/bin/jpackage" --type "$type" --name "$NAME" --app-version "$VERSION" --vendor "Sara Lanka" --app-image "target/image/$NAME" \
                --win-per-user-install --win-menu --win-shortcut --win-upgrade-uuid "${UPGRADE_ID:?}" --dest target/installer
        done
        ;;
esac
ls -l target/installer
