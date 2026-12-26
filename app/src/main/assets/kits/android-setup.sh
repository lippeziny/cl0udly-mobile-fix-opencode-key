#!/bin/bash
# What it takes to build a small Android app without Android Studio or Gradle: Java, Google's R8 and the Android API.
# On the phone (Ubuntu for ARM, where Google has no build tools) aapt2, zipalign and apksigner come from Ubuntu.
# Safe to run again: only what is missing is fetched.
set -e
K="${CL0UDLY_KITS:-$HOME/.cl0udly/kits}/android"
mkdir -p "$K"
need=""
command -v javac >/dev/null || need="$need openjdk-17-jdk-headless"
command -v aapt2 >/dev/null || need="$need aapt"
command -v zipalign >/dev/null || need="$need zipalign"
command -v apksigner >/dev/null || need="$need apksigner"
for t in curl unzip; do command -v $t >/dev/null || need="$need $t"; done
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
# a computer with the Android SDK has all but Java already
if [ -n "$SDK" ] && ls "$SDK"/build-tools/*/aapt2 >/dev/null 2>&1; then need=$(echo "$need" | sed 's/ aapt\b//; s/ zipalign\b//; s/ apksigner\b//'); fi
if [ -n "$need" ]; then
  if [ "$(id -u)" != 0 ] || ! command -v apt-get >/dev/null; then echo "Missing:$need. Install them (or the Android SDK and set ANDROID_HOME), then run this again."; exit 1; fi
  echo "Installing:$need"
  dpkg --configure -a || true
  apt-get update
  DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ca-certificates $need
  apt-get clean
fi
get() { # url file sha1
  if [ -f "$2" ] && echo "$3  $2" | sha1sum -c --status; then return; fi
  echo "Downloading $(basename "$2")"
  curl -fL --retry 3 -C - -o "$2.part" "$1" || { rm -f "$2.part"; curl -fL --retry 3 -o "$2.part" "$1"; }
  echo "$3  $2.part" | sha1sum -c --status || { rm -f "$2.part"; echo "The download is damaged, run this again"; exit 1; }
  mv "$2.part" "$2"
}
get https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.7.18/r8-8.7.18.jar "$K/r8.jar" c005831622e05397a450d640a016ab66c0c64342
if [ ! -f "$K/android.jar" ]; then
  # Google's Android SDK platform 34, under the Android SDK License (developer.android.com/studio/terms)
  get https://dl.google.com/android/repository/platform-34-ext7_r03.zip "$K/platform.zip" 1f2e9478d6a7601425ceaa553311dc43191f103d
  in=$(unzip -Z1 "$K/platform.zip" | grep -E '^[^/]+/android\.jar$')
  unzip -p "$K/platform.zip" "$in" > "$K/android.jar.part" && mv "$K/android.jar.part" "$K/android.jar"
  rm -f "$K/platform.zip"
fi
echo ok > "$K/ready"
echo "Ready: apps can be built with android-build.sh"
