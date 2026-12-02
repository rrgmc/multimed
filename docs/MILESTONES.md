# Implementation milestones

The order in which to build [PLAN.md](PLAN.md). Each milestone ends in a signed APK that installs
over the previous one and works on its own; the alarm is reliable before features pile up on it,
because a medicine reminder that does not ring is worse than none. Copy from tdtt wherever the
spec says "as in tdtt", generalized from one dose to many medicines.

Every milestone: unit tests and lint green (`./gradlew testDebugUnitTest lintDebug
assembleRelease`), a changelog fragment for what people notice, checked on a real phone before
it is called done.

## M0 — Project skeleton

- Gradle project at the root: Kotlin, Compose + Material 3, `gradle/libs.versions.toml`, minSdk
  31, targetSdk 35, package `com.rangelreale.multimed`, executable `gradlew`.
- Version from the tag (`-PappVersion`), no hard-coded `versionName` / `versionCode`.
- Release signing from the personal key: local builds read the path in `CLAUDE.local.md`, CI
  reads the `ANDROID_*` secrets of the `release` environment; no keystore in the repository.
- `AppContainer` manual DI, empty Home / Medicines / History / Settings tabs, app icon.
- On-demand CI workflow (`workflow_dispatch`) that runs tests and builds the APK.
- `CLAUDE.md` commands confirmed against the real build.

**Done when** a signed APK installs on the phone and a second build installs over it.

## M1 — Data model and scheduling engine

- Room: `medicines`, `schedule_rules`, `dose_events`; DataStore for global settings.
- `ScheduleLogic` (pure, no Android): TimesOfDay, Interval (anchor, daily window), AfterDose;
  day filters (every day, weekdays, every N days from start); union of rules; start / end date
  and dose-count course end; missed when the next occurrence is due; early window (default
  120 min) satisfying the next fixed occurrence; grouping window (default 5 min).
- Next alarm trigger and next heads-up trigger over all medicines.
- Unit tests for each rule, DST changes, time-zone change, midnight, overlapping rules.

**Done when** the tests cover every rule in the spec's "Medicine and schedule rules".

## M2 — Medicines and Home (no alarms yet)

- Medicines screen: list, add / edit / deactivate a medicine, edit its rules and day filters.
- Home: doses of the next 24 h plus each medicine's next dose, countdown ("in 1h 23m", red near
  the time), overdue on top with Take / Skip, *Take now* for an unscheduled dose.
- Taking records `dose_events` with the real time (editable).

**Done when** medicines can be set up on the phone and Home shows the right doses; usable as a
checklist.

## M3 — Alarms (first release, v0.1.0)

- `ReminderController` as the single entry point, `applyLocked()` rescheduling one exact
  `setAlarmClock` alarm for the earliest trigger.
- `AlarmService` (alarm stream, audio focus, vibration, volume boost), `AlarmActivity` over the
  lock screen, listing every grouped medicine with Take / Skip / Snooze and *Take all* /
  *Snooze all*; overlay fallback and fix-it notification as in tdtt.
- Snooze 5/15/30 (alarm screen) and 5/15 (notification); repeat every `repeatMinutes` while
  ignored; *keep ringing*.
- Global alert settings: sound, vibrate, volume boost, repeat minutes, keep ringing.
- Receivers: boot, app update, time and time-zone change.
- Permissions screen (notifications, exact alarms, full-screen, overlay, battery, DND).
- Robolectric app-flow test (as tdtt's `AppFlowTest`) for alarm, notification and controller.

**Done when** alarms ring reliably for several medicines through a night with the phone locked
and idle, after a reboot, and across a time change. Tag `v0.1.0`.

## M4 — AfterDose parity with tdtt

- Log-dose sheet: duration choices (rule default, ±15 min, recent durations), round to
  :00/:30, explicit clock time, editable *taken at*.
- *Edit next reminder*.
- *Stop for today* per medicine for every rule kind; *effect ends at* on Home.

**Done when** tdtt's daily use works the same in multimed.

## M5 — Heads-up banner and per-medicine overrides

- Heads-up banner `preAlertMinutes` (default 10) before each dose, silent, countdown, once per
  due time, removed when it no longer applies.
- Per-medicine overrides of every alert setting (heads-up minutes, repeat, keep ringing,
  sound, vibrate, volume boost, early window), each *Use default* or a value.
- Alarm sound picker, global and per medicine.

**Done when** two medicines with different overrides ring and pre-alert each with their own
settings.

## M6 — History

- Doses by day, filter by medicine, time since the previous dose of the same medicine.
- Edit time or status, delete, add a forgotten past dose; changes reschedule through the
  controller.

**Done when** every status (taken, skipped, missed, unscheduled) shows and can be corrected.

## M7 — Widget

- Glance widget with as many next doses as fit (`SizeMode.Responsive`), countdown on the first,
  minute ticker while the screen is on, tap opens the app.

**Done when** the widget stays correct through take, snooze and time changes.

## M8 — Backup

- Android Auto Backup for the database and DataStore.
- JSON export / import of medicines, rules, history and settings via the file picker; import
  reschedules everything.

**Done when** an export restored on a fresh install gives the same medicines, history and
alarms.

## M9 — Hardening and v1.0

- Edge cases from real use: long-ignored alarms, many medicines due at once, course ending
  mid-day, phone off over a due time.
- Battery and reliability check on the real phone for a week.
- Tag `v1.0.0`; multimed replaces tdtt on the phone.
