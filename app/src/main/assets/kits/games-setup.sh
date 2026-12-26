#!/bin/bash
# Game libraries kept on the device, so games work without the internet: Phaser 3 (2D) and three.js (3D), both MIT.
set -e
K="${CL0UDLY_KITS:-$HOME/.cl0udly/kits}/games"
mkdir -p "$K"
get() { # url file sha256
  if [ -f "$2" ] && echo "$3  $2" | sha256sum -c --status; then return; fi
  echo "Downloading $(basename "$2")"
  curl -fL --retry 3 -o "$2.part" "$1"
  echo "$3  $2.part" | sha256sum -c --status || { rm -f "$2.part"; echo "The download is damaged, run this again"; exit 1; }
  mv "$2.part" "$2"
}
get https://cdn.jsdelivr.net/npm/phaser@3.90.0/dist/phaser.min.js "$K/phaser.min.js" e92ddef111ba42e92d316979c732311757093688ea1810591cb7aa2858eba7a7
get https://cdn.jsdelivr.net/npm/three@0.180.0/build/three.module.min.js "$K/three.module.min.js" e2b5ee6bccd38fd6d8a2428546b83c5f2426d84b152ef82be8055556e3b40eb6
get https://cdn.jsdelivr.net/npm/three@0.180.0/build/three.core.min.js "$K/three.core.min.js" 61ba0df005b05991361d040d8ff670e1aadfd0ce7aeebd1fdb0725957a8957de
echo ok > "$K/ready"
echo "Ready: phaser.min.js, three.module.min.js and three.core.min.js are in $K"
