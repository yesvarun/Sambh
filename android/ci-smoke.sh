#!/usr/bin/env bash
# Runs inside the CI emulator: installs the APK, starts it in self-test mode and
# checks that the app boots, the reader works, and the bundled libraries + Kosh load.
set -uo pipefail
APK=$(ls apk/*.apk | head -1)
adb install -r "$APK"
adb logcat -c
adb shell am start -n com.sambh.app/.MainActivity --ez selftest true
for i in $(seq 1 30); do
  sleep 3
  adb logcat -d | grep -q "SambhSelfTest: DONE\|SambhSelfTest: ERROR" && break
done
sleep 2
adb exec-out screencap -p > /tmp/screen.png || true
# also check that sharing a link into the app works
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://example.com/" -n com.sambh.app/.MainActivity
sleep 8
adb exec-out screencap -p > /tmp/screen-share.png || true
adb logcat -d > /tmp/logcat.txt
echo "===== self-test"
grep -E "SambhSelfTest" /tmp/logcat.txt | sed 's/.*SambhSelfTest/SambhSelfTest/' | tail -30
echo "===== lifecycle + share"
grep -E "Sambh  *: |I Sambh|SambhShared" /tmp/logcat.txt | tail -10
echo "===== web errors"
grep -E "SambhWeb: ERROR" /tmp/logcat.txt | tail -20
echo "===== crashes"
grep -E "FATAL EXCEPTION|AndroidRuntime: " /tmp/logcat.txt | tail -30
PID=$(adb shell pidof com.sambh.app || true); echo "pid=$PID"
ok=1
[ -n "$PID" ] || { echo "FAIL: app is not running"; ok=0; }
grep -q "SambhSelfTest: DONE" /tmp/logcat.txt || { echo "FAIL: self-test did not finish"; ok=0; }
grep -q "SambhSelfTest: .*FAIL" /tmp/logcat.txt && { echo "FAIL: a self-test check failed"; ok=0; }
grep -q "SambhShared: saved https://example.com" /tmp/logcat.txt || { echo "FAIL: shared link was not saved"; ok=0; }
[ $ok = 1 ] && echo "SMOKE PASSED" || exit 1
