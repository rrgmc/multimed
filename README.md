# multimed

A native Android app that reminds you to take several medicines, each with its own schedule:
set times of day, every N days, every X hours, or a next dose counted from when you took the
last one. Reminders ring like an alarm clock, with snooze, repeats when ignored, a heads-up
banner before each dose, a dose history and a home-screen widget showing the next doses due.

Status: in design, see [docs/PLAN.md](docs/PLAN.md).

## Install

Download the APK from the latest GitHub release and install it on the phone (allow installing
from unknown sources).

## Build

```sh
./gradlew assembleRelease
```
