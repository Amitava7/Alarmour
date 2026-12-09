# Alarmour

> An Android alarm clock that makes you prove you're awake: solve math problems or repeat a block sequence to turn it off.

## Overview

Alarmour is a small Android alarm app built for one phone, the **Samsung Galaxy
S24 Ultra**. Each alarm has its own way to turn it off:

| Mode | How it stops | Difficulty |
| --- | --- | --- |
| **Basic** | Tap *Dismiss* (or *Snooze 10 min*) | — |
| **Math** | Solve problems in a row. A wrong answer gives you a new problem | Easy: 1 × `a + b` · Medium: 2 × `a × b + c` · Hard: 3 × `a × b − c` |
| **Sequence** | Watch blocks light up, then tap them in the same order. A wrong tap starts a new sequence | Easy: 3×3 grid, 4 steps · Medium: 3×3, 6 steps · Hard: 4×4, 8 steps |

While a challenge alarm rings, Back does nothing and leaving the screen does not
stop the sound. Only solving the challenge does. *Try it* on the edit screen runs
a challenge silently so you can practise.

**Groups.** Put alarms in a group (for example *Weekday mornings*) and the group's
switch turns all of them on or off at once. Each alarm keeps its own switch: when the
group goes back on, exactly the alarms that were on before ring again. If every alarm
in a group is off, switching the group on turns them all on. Deleting a group keeps
its alarms, ungrouped.

**Small and light on battery.**

- About **80 KB** installed. No libraries beyond the Kotlin standard library, framework
  views only, R8-shrunk, English resources only.
- **No battery use between alarms.** Alarms are armed with
  `AlarmManager.setAlarmClock()`, which fires exactly on time through Doze. Nothing runs
  in the background and there are no wake locks or polling. A foreground service exists
  only while an alarm is ringing, and it gives up after 30 minutes.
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
4. Recommended: *Settings → Battery → Background usage limits*: make sure Alarmour is
   **not** under *Deep sleeping apps*.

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
  wrap-around, daylight saving), group on/off rules, math and sequence challenges, and
  storage round-trips.
- **End-to-end tests** (`app/src/androidTest`): arm a real alarm, wait for Android to
  fire it, solve its math challenge through the UI and check the ringing stops. They
  also check that a group's switch arms and disarms the system alarm.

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

Every push to the default branch (or a manual *Run workflow*) replaces the
[`latest`](https://github.com/Amitava7/Alarmour/releases/tag/latest) release with the new APK.

## Roadmap

- [x] Define the project scope
- [x] Scaffold the application
- [x] Add a test suite and CI
- [ ] Verify on a physical Galaxy S24 Ultra
- [ ] Choose an alarm sound per alarm (it uses the system default alarm sound for now)
- [ ] Gradually increasing volume
- [ ] Write user-facing documentation

## Contributing

Issues and pull requests are welcome. For anything non-trivial, please open
an issue first to discuss the change.

## License

TODO: Choose a license and add a `LICENSE` file. Without one, the default is
"all rights reserved" — others cannot legally reuse the code.
