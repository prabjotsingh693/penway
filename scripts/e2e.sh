#!/usr/bin/env bash
# Runs Penway's on-device end-to-end tests and collects results, screenshots and logs into e2e-out/.
# Always exits 0; the test outcome is written to e2e-out/exit-code.
set -u
mkdir -p e2e-out
adb shell rm -rf /data/local/tmp/e2e || true
adb logcat -c || true

./gradlew --no-daemon connectedDebugAndroidTest > e2e-out/gradle.log 2>&1
echo $? > e2e-out/exit-code

adb pull /data/local/tmp/e2e e2e-out/shots || true
adb logcat -d -v time > e2e-out/logcat-full.txt || true
grep -E "AndroidRuntime|FATAL|TestRunner|app\.penway| E/" e2e-out/logcat-full.txt | tail -600 > e2e-out/logcat.txt || true
rm -f e2e-out/logcat-full.txt
cp -r app/build/outputs/androidTest-results/connected e2e-out/results 2>/dev/null || true
exit 0
