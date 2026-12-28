# Alarmour

> An Android alarm clock that makes you prove you're awake: solve math problems or repeat a block sequence to turn it off.

## Overview

Alarmour is a small Android alarm app built for one phone, the **Samsung Galaxy
S24 Ultra**. Each alarm has its own way to turn it off:

| Mode | How it stops | Difficulty |
| --- | --- | --- |
| **Basic** | Tap *Dismiss* (or *Snooze 10 min*) | — |
| **Math** | Solve 1–10 problems in a row (you choose how many per alarm, default 3). A wrong answer gives you a new problem | Additions only. Easy: two numbers up to 50 (22 + 44) · Medium: three numbers, one above 50 (46 + 53 + 29) · Hard: four numbers, two above 50 (46 + 53 + 29 + 61) |
| **Sequence** | Watch blocks light up, then tap them in the same order. A wrong tap starts a new sequence | Easy: 3×3 grid, 4 steps · Medium: 3×3, 6 steps · Hard: 4×4, 8 steps |

While a challenge alarm rings, Back does nothing and leaving the screen does not
stop the alarm. Only solving the challenge does. *Try it* on the edit screen runs
a challenge silently so you can practise.

**Quiet while you solve.** Any tap or keystroke on a challenge pauses the sound and
vibration. After **30 seconds without a tap** (you may have dozed off) it rings again;
every tap restarts the 30 seconds. Opening the challenge screen by itself does not
pause it, and leaving the screen (Home, screen off) brings the sound back at once.

**Volume per alarm.** Each alarm has its own volume, 10–100 % of the phone's maximum
alarm volume. Release the slider to hear a 2.5-second sample. While an alarm rings,
Alarmour sets the system alarm volume to that level and puts it back afterwards.

**Quick alarms.** The floating **+** button works like a timer: tap *+1*, *+5* and *+10 min*
as often as you like and they add up (10 + 10 + 10 + 5 = 35 min), then *Start*. It rings
exactly that long from now, shows a live countdown in the list, and disappears once
dismissed. Quick alarms are always *Basic* (Dismiss or Snooze).

**Groups.** Put alarms in a group (for example *Weekday mornings*) and the group's
switch turns all of them on or off at once. Each alarm keeps its own switch: when the
group goes back on, exactly the alarms that were on before ring again. If every alarm
in a group is off, switching the group on turns them all on. Deleting a group keeps
its alarms, ungrouped.

**Small and light on battery.**

- About a **100 KB** APK. No libraries beyond the Kotlin standard library, framework
  views only, R8-shrunk, English resources only.
- **No battery use between alarms.** Alarms are armed with
  `AlarmManager.setAlarmClock()`, which fires exactly on time through Doze. Nothing runs
  in the background and nothing polls. A wake lock and a foreground service exist
  only while an alarm is ringing, and it gives up after 30 minutes nobody spends
  working on the challenge.
- Alarms survive reboots, including before the first unlock (direct-boot aware), and
  time or time-zone changes.

## Status

Early / alpha (v0.1). It works end to end, but it has only been tested on emulators,
not on a physical S24 Ultra yet.

## Getting Started

### Install on the phone

1. On the S24 Ultra, open
   **https://github.com/Amitava7/Alarmour/releases/download/latest/alarmour.apk**
   (or the [latest release page](https://github.com/Amitava7/Alarmour/releases/tag/latest)).
2. Open the downloaded file. When asked, allow your browser to *install unknown apps*.
3. Launch Alarmour and allow notifications. If a banner asks for full-screen alerts,
   tap it and allow them: that is what shows the alarm over the lock screen.
4. If a banner asks about battery, tap it and set *Battery* to **Unrestricted**. Also add
   Alarmour to *Settings → Battery → Background usage limits → Never auto sleeping apps*.
   A force stop deletes an app's alarms, and Android gives the app no way to notice until
   it is opened again. Opening Alarmour sets every alarm that is on again.
5. If you use Samsung's **Sleep mode** or *Do Not Disturb*, allow Alarmour (and alarms)
   in that mode's settings.

### If an alarm does not ring

Open Alarmour, then menu → **Alarm history** → **Copy**, and paste it where you're
debugging. It lists every alarm and whether Android really holds it, then the last 500
events: alarms set, changed and taken off, when Android delivered each one, whether
sound was really playing and at what volume, pauses, how it was stopped, Do Not Disturb
and battery settings, missed alarms, and why Android last stopped the app. Alarm labels
and group names are left out. It stays on the phone unless you copy or share it, and
uninstalling deletes it.

### Prerequisites

To build it yourself:

- JDK 17 or newer (CI uses 21)
- Android SDK with platform 36 (`ANDROID_HOME` set, or `sdk.dir` in `local.properties`)
- The Gradle wrapper downloads Gradle 8.14.3 itself

### Installation

```bash
git clone https://github.com/Amitava7/Alarmour.git
cd Alarmour
```

### Running Locally

```bash
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

Without signing secrets the release build is signed with your local debug key.

### Tests

```bash
./gradlew testDebugUnitTest lintRelease   # JVM unit tests + lint
./gradlew connectedDebugAndroidTest       # end-to-end, needs an emulator or device
```

- **Unit tests** (`app/src/test`): next-ring-time calculation (repeat days, week
  wrap-around, daylight saving), group on/off rules, math and sequence challenges, the
  30-second pause rule, volume mapping, and storage round-trips (including alarms saved
  by older versions).
- **End-to-end tests** (`app/src/androidTest`): arm a real alarm, wait for Android to
  fire it, then check through the UI that it rings at the alarm's volume, pauses while
  you solve, rings again after 30 idle seconds, stops only after both of its math
  problems, and restores the phone's volume. They also check that a group's switch
  arms and disarms the system alarm.

## Project Structure

```
.
├── .github/workflows/android.yml   # CI: tests, lint, emulator E2E, APK release
├── app/
│   ├── build.gradle.kts            # minSdk 34, R8, signing from env
│   └── src/
│       ├── main/java/com/alarmour/
│       │   ├── model/              # Alarm, AlarmGroup, AlarmState, Schedule (pure Kotlin)
│       │   ├── challenge/          # MathChallenge, SequenceChallenge (pure Kotlin)
│       │   ├── data/               # JSON codec + device-protected storage
│       │   ├── alarm/              # AlarmManager scheduling, receivers, RingService
│       │   └── ui/                 # MainActivity, EditAlarmActivity, RingActivity
│       ├── test/                   # JVM unit tests
│       └── androidTest/            # emulator end-to-end tests
├── build.gradle.kts
├── settings.gradle.kts
└── README.md                       # this file
```

## Configuration

There is nothing to configure at runtime. Release signing in CI reads these
repository secrets (*Settings → Secrets and variables → Actions*):

| Secret | Purpose |
| --- | --- |
| `ALARMOUR_KEYSTORE_BASE64` | Release keystore, base64-encoded |
| `ALARMOUR_KEYSTORE_PASSWORD` | Keystore password |
| `ALARMOUR_KEY_ALIAS` | Key alias |
| `ALARMOUR_KEY_PASSWORD` | Key password |

All APKs must be signed with the same key so new builds install over old ones. If the
secrets are missing, CI signs with a throwaway debug key and warns. Keystores and
passwords are git-ignored: never commit them.

Every push to `main` (a merged pull request, or a manual *Run workflow*) replaces the
[`latest`](https://github.com/Amitava7/Alarmour/releases/tag/latest) release with the new APK.

## Roadmap

- [x] Define the project scope
- [x] Scaffold the application
- [x] Add a test suite and CI
- [ ] Verify on a physical Galaxy S24 Ultra
- [ ] Choose an alarm sound per alarm (it uses the system default alarm sound for now)
- [x] Volume per alarm
- [ ] Gradually increasing volume
- [ ] Write user-facing documentation

## Contributing

Issues and pull requests are welcome. For anything non-trivial, please open
an issue first to discuss the change.

## License

TODO: Choose a license and add a `LICENSE` file. Without one, the default is
"all rights reserved" — others cannot legally reuse the code.
