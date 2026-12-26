#!/usr/bin/env bash
# Before a release: the phone over USB, the build on it, the things that break most often.
#   tools/phone_check.sh [some.apk]
# Installs the APK if given (keeps the data), opens the app cold, waits for the OpenCode server, and checks
# that nothing crashed. Sends no messages: what costs a limit is in the list at the end, by hand.
set -u
PKG=app.ocmobile
PORT=14096
ok=0; bad=0
pass() { echo "  ok    $1"; ok=$((ok + 1)); }
fail() { echo "  FAIL  $1"; bad=$((bad + 1)); }

adb get-state >/dev/null 2>&1 || { echo "No phone: connect it over USB and allow debugging."; exit 1; }
echo "Phone: $(adb shell getprop ro.product.model | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r')"

if [ $# -ge 1 ]; then
    adb install -r "$1" >/dev/null && pass "installed $(basename "$1")" || { fail "install $1"; exit 1; }
fi
echo "Version: $(adb shell dumpsys package $PKG | grep -m1 versionName | sed 's/.*=//' | tr -d '\r')"

# a cold start, as after an update
adb logcat -c
adb shell am force-stop $PKG
start=$(adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 2>&1)
case "$start" in *"No activities"*|*"aborted"*) fail "launch";; *) pass "launched";; esac

# the server inside the app: up within a minute (401 means up, it wants its password)
adb forward tcp:$PORT tcp:4096 >/dev/null
code=000
for _ in $(seq 1 30); do
    code=$(curl -s -o /dev/null -m 2 -w '%{http_code}' http://127.0.0.1:$PORT/global/health)
    [ "$code" = 200 ] || [ "$code" = 401 ] && break
    sleep 2
done
[ "$code" = 200 ] || [ "$code" = 401 ] && pass "OpenCode server answers ($code)" || fail "OpenCode server doesn't answer (on a computer connection that's expected)"
adb forward --remove tcp:$PORT >/dev/null 2>&1

sleep 5
adb shell pidof $PKG >/dev/null && pass "app still running" || fail "app is not running"
crash=$(adb logcat -d -b crash 2>/dev/null | grep -A8 "Process: $PKG" | head -20)
[ -z "$crash" ] && pass "no crashes" || { fail "crashed:"; echo "$crash" | sed 's/^/        /'; }
anr=$(adb logcat -d | grep -m3 "ANR in $PKG")
[ -z "$anr" ] && pass "no freezes (ANR)" || { fail "froze:"; echo "$anr" | sed 's/^/        /'; }

echo
echo "$ok ok, $bad failed."
echo
echo "By hand, a minute (these spend a little of a limit):"
echo "  [ ] send \"hi\" in a new chat, the reply comes"
echo "  [ ] switch the model, send again"
echo "  [ ] the side menu opens with a swipe, the chat list is there"
echo "  [ ] after an update: What's new shows once"
echo "  [ ] Settings, Language: switch and back"
[ $bad -eq 0 ]
