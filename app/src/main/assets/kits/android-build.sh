#!/bin/bash
# Builds an APK from a plain project, no Gradle:  android-build.sh <project> [out.apk]
#   AndroidManifest.xml   package, versionCode and versionName inside
#   src/                  .java files        res/     resources (optional)
#   assets/               files (optional)   libs/    .jar libraries (optional)
set -e
P=$(cd "${1:?usage: android-build.sh <project> [out.apk]}" && pwd)
K="${CL0UDLY_KITS:-$HOME/.cl0udly/kits}/android"
OUT="${2:-$P/app.apk}"; case "$OUT" in /*) ;; *) OUT="$PWD/$OUT";; esac
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -n "$SDK" ]; then B=$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1); [ -n "$B" ] && PATH="$B:$PATH"; fi
[ -f "$K/r8.jar" ] && [ -f "$K/android.jar" ] || { echo "Run android-setup.sh first"; exit 1; }
[ -f "$P/AndroidManifest.xml" ] || { echo "No AndroidManifest.xml in $P"; exit 1; }
MIN=${MIN_SDK:-24}; TARGET=${TARGET_SDK:-34}
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p "$W/gen" "$W/classes" "$W/dex"
args=(-I "$K/android.jar" --manifest "$P/AndroidManifest.xml" --java "$W/gen" --min-sdk-version "$MIN" --target-sdk-version "$TARGET" --auto-add-overlay -o "$W/base.apk")
[ -d "$P/assets" ] && args+=(-A "$P/assets")
if [ -d "$P/res" ]; then echo "Resources"; aapt2 compile --dir "$P/res" -o "$W/res.zip"; args+=("$W/res.zip"); fi
aapt2 link "${args[@]}"
echo "Java"
find "$P/src" "$W/gen" -name '*.java' > "$W/files"
[ -s "$W/files" ] || { echo "No .java files in $P/src"; exit 1; }
sed -i 's/.*/"&"/' "$W/files"
libs=$(find "$P/libs" -name '*.jar' 2>/dev/null | tr '\n' ':')
javac -nowarn -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$K/android.jar" -classpath "$libs" -d "$W/classes" "@$W/files"
echo "Dex"
find "$W/classes" -name '*.class' > "$W/list"; find "$P/libs" -name '*.jar' >> "$W/list" 2>/dev/null || true
java -Xmx${JAVA_MEM:-512m} -cp "$K/r8.jar" com.android.tools.r8.D8 --release --min-api "$MIN" --lib "$K/android.jar" --output "$W/dex" "@$W/list"
(cd "$W/dex" && jar ufM "$W/base.apk" classes*.dex)
zipalign -f -p 4 "$W/base.apk" "$W/aligned.apk"
# one key for all your apps, kept: an update installs over the old version only when it is signed with the same one
KEY="$K/key.jks"
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias app -keyalg RSA -keysize 2048 -validity 20000 -dname "CN=cl0udly" >/dev/null 2>&1
apksigner sign --ks "$KEY" --ks-pass pass:android --min-sdk-version "$MIN" --out "$W/signed.apk" "$W/aligned.apk"
apksigner verify --min-sdk-version "$MIN" "$W/signed.apk"
mkdir -p "$(dirname "$OUT")"; mv "$W/signed.apk" "$OUT"
echo "Done: $OUT ($(du -h "$OUT" | cut -f1))"
