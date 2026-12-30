#!/usr/bin/env bash
# The emulator runner launches each YAML script line in a separate shell.
# Keep the entire test and diagnostic flow in one process and preserve its exit code.
set -eu

adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell input keyevent 82
adb shell settings put global stay_on_while_plugged_in 7

result=0
gradle --no-daemon -PgoblinEnginePilot=true :app:connectedDebugAndroidTest || result=$?
if [ "$result" -ne 0 ]; then
    mkdir -p app/build/emulator-diagnostics || true
    adb logcat -d -t 3000 > app/build/emulator-diagnostics/logcat.txt || true
    adb shell dumpsys activity activities > app/build/emulator-diagnostics/activities.txt || true
    adb shell dumpsys window > app/build/emulator-diagnostics/windows.txt || true
fi
exit "$result"
