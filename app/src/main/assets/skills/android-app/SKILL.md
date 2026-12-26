---
name: android-app
description: "Build a real Android app (an APK the user installs) right here, without Android Studio: a native Java app, or a web page or HTML game wrapped as an app. Use when the user asks for an APK, an Android app, or to turn a page or game into an app."
---

# Android app

The build kit is in `~/.cl0udly/kits`: shell scripts that need no Gradle and little memory.

## 1. Set up once

If `~/.cl0udly/kits/android/ready` is missing, tell the user it takes a download of a few hundred megabytes (Java, and
Android's API from Google under the Android SDK License, developer.android.com/studio/terms) and ask before starting. Then:

```bash
nohup bash ~/.cl0udly/kits/android-setup.sh > /tmp/android-setup.log 2>&1 &
```

Look at the log with `tail` until it says `Ready` or stops with an error.

## 2. Choose the way

- **A page or a game** (most ideas): write it as HTML, CSS and JavaScript in one folder with `index.html`, all files local, no CDN. Then:
  `bash ~/.cl0udly/kits/android-web.sh <web folder> <project> "<Name>" com.me.name [portrait|landscape|any]`
- **A native app** (notifications, widgets, sensors, background work): Java with the plain Android API. A project is
  `AndroidManifest.xml` (with `package`, `versionCode`, `versionName`; every launcher activity `android:exported="true"`),
  `src/`, `res/`, and optionally `assets/` and `libs/*.jar`. Java 8 syntax, no Kotlin, no AndroidX or Compose, no `R` from libraries:
  build the interface with framework views (`LinearLayout`, `RecyclerView` is not available, use `ListView`) and `Theme.Material`.

## 3. Build

```bash
bash ~/.cl0udly/kits/android-build.sh <project> /root/outbox/<name>.apk
```

(On a computer put the APK in the project's folder instead of `/root/outbox`.) Read the errors, fix, build again until it
prints `Done`. For an update raise `versionCode` in the manifest: it installs over the old one because all your apps are signed with the
same key, `~/.cl0udly/kits/android/key.jks`. Never delete that file.

## 4. Make it look finished

- An icon of its own: `res/drawable/icon.xml` (a vector, 108 by 108, the shape inside the middle 66) or `icon.png` (delete the other one).
- A short name, up to 12 characters, so it fits under the icon.
- Ask only for the permissions the app really uses. A page that never goes online doesn't need `INTERNET`.

## 5. Hand it over

Give the APK as a link on its own line. Tell the user: tap it, Android asks once to allow installing from this app. Say
honestly that you built it and checked the signature but could not run it, unless the user has tried it.

Large projects with Gradle, Kotlin or Compose need several gigabytes of memory and are not for a phone: say so and offer
GitHub Actions, which builds them for free in the user's own repository.
