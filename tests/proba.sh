#!/bin/sh
mkdir -p ekrany; adb install -r app/build/outputs/apk/release/app-release.apk
adb shell input keyevent KEYCODE_WAKEUP; adb shell settings put global stay_on_while_plugged_in 15; sleep 60
adb shell am force-stop com.google.android.wearable.setupwizard
adb shell getprop ro.build.version.sdk; adb shell wm size
ruchy() {
  for ruch in "tap $1 $2" "swipe $1 $2 $1 $2 600" "swipe $1 $2 $1 $(($2-120)) 600" "swipe $1 $2 $1 $2 1800"; do
    otworz; adb shell log -t PROBA "'== $3, $ruch'"; adb shell input $ruch; sleep 2; done; }
set -- $(adb shell wm size | tr -d '\r' | sed 's/.*: //; s/x/ /'); X=$(($1/2)); Y=$(($2*70/100))
otworz() { adb shell am force-stop pl.lector.suplawear; adb shell am start -W -n pl.lector.suplawear/.MainActivity --es demo channel/1 >/dev/null; sleep 6; }
otworz; otworz
for s in 0 0.5 1 2; do adb shell settings put global animator_duration_scale $s; otworz; ruchy $X $Y "skala $s"; done
adb shell settings put global animator_duration_scale 0; sleep 2; ruchy $X $Y "zmiana na 0 w trakcie"
adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -i 'otw' | sed 's/^/UKLAD /'
adb exec-out screencap -p > ekrany/a.png
adb logcat -d -s PROBA:I | cut -c7-200
