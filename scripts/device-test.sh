#!/usr/bin/env bash
# What a real night does to alarms, on an emulator with adb root:
#   1. a force stop deletes them; opening the app must set them again
#   2. an alarm must ring with the app not in memory, screen off, phone in deep idle
#   3. they must be set again after a reboot, before anyone unlocks the phone
# usage: scripts/device-test.sh <debug apk>
set -u
P=com.alarmour
DIR=/data/user_de/0/$P/shared_prefs
fails=0
check() { if [ "$2" = "$3" ]; then echo "PASS  $1 ($2)"; else echo "FAIL  $1: expected $3, got $2"; fails=$((fails + 1)); fi; }
armed() { adb shell dumpsys alarm | tr -d '\r' | grep -cE "^ +RTC_WAKEUP #[0-9]+: Alarm\{.* $P\}"; }
until_armed() { for _ in $(seq 1 20); do [ "$(armed)" = "$1" ] && break; sleep 1; done; armed; }
ringing() { adb shell dumpsys activity services $P | grep -q "isForeground=true" && echo yes || echo no; }

# alarms <hour:minute>...: writes daily alarms in one group straight into the app's storage
alarms() {
  local json='{"v":1,"groups":[{"id":1,"name":"Mornings","enabled":true}],"alarms":[' id=0 t
  for t in "$@"; do
    id=$((id + 1))
    json+="{\"id\":$id,\"hour\":$((10#${t%:*})),\"minute\":$((10#${t#*:})),\"days\":127,\"enabled\":true,\"group\":1,\"mode\":\"MATH\"},"
  done
  adb shell am force-stop $P
  echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"state\">$(sed 's/"/\&quot;/g' <<<"${json%,}]}")</string></map>" > /tmp/alarmour.xml
  adb shell mkdir -p $DIR
  adb push /tmp/alarmour.xml $DIR/alarmour.xml > /dev/null
  adb shell "chown -R $OWNER:$OWNER $DIR && restorecon -R $DIR" 2> /dev/null
  adb shell am start -W -n $P/.ui.MainActivity > /dev/null
  adb shell am broadcast -a android.intent.action.TIME_SET -n $P/.alarm.RescheduleReceiver > /dev/null
}

adb root > /dev/null; adb wait-for-device; sleep 2
adb install -r -g "$1" > /dev/null || exit 1
OWNER=$(adb shell stat -c %u /data/user_de/0/$P | tr -d '\r')
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r')"

alarms 06:10 06:20 06:30
check "three alarms are set" "$(until_armed 3)" 3
adb shell am force-stop $P
check "a force stop deletes them (Android's own behaviour)" "$(until_armed 0)" 0
adb shell am start -W -n $P/.ui.MainActivity > /dev/null
check "opening the app after a force stop sets them again" "$(until_armed 3)" 3

newest() { adb shell cat $DIR/alarmour_log.xml | tr -d '\r' | sed 's/&#10;/\n/g' | grep -oE 'Phone restarted|Android had dropped' | tail -1; }
check "history blames the stopped app, not a restart" "$(newest)" "Android had dropped"

alarms "$(adb shell "date -d @\$((\$(date +%s) + 100)) +%H:%M" | tr -d '\r')"
check "one alarm set about a minute ahead" "$(until_armed 1)" 1
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell input keyevent KEYCODE_SLEEP; sleep 1
adb shell am kill $P
adb shell cmd notification set_dnd priority # as a sleep mode does; alarms are allowed by default
adb shell dumpsys battery unplug
adb shell dumpsys deviceidle force-idle | tail -1
check "app is not in memory" "$(adb shell pidof $P | tr -d '\r')" ""
for _ in $(seq 1 110); do [ "$(ringing)" = yes ] && break; sleep 1; done
check "it rings from deep idle with the app not in memory" "$(ringing)" yes
sleep 3
check "the screen is woken up" "$(adb shell dumpsys power | tr -d '\r' | grep -m1 -oE 'mWakefulness=\w+')" "mWakefulness=Awake"
check "history has the Do Not Disturb state" "$(adb shell cat $DIR/alarmour_log.xml | grep ringing | grep -c 'Do Not Disturb on (alarms allowed)')" 1
adb shell cmd notification set_dnd off
adb shell dumpsys deviceidle unforce > /dev/null; adb shell dumpsys battery reset

alarms 06:10 06:20 06:30
until_armed 3 > /dev/null
adb reboot; sleep 5; adb wait-for-device
for _ in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ] && break; sleep 1; done
adb root > /dev/null; adb wait-for-device
check "alarms are set again after a reboot, app never opened" "$(until_armed 3)" 3

check "history says the phone restarted" "$(newest)" "Phone restarted"

echo "--- alarm history"; adb shell cat $DIR/alarmour_log.xml 2> /dev/null | grep -vE '^<|name="armed'
echo "$fails failed"; [ "$fails" = 0 ]
