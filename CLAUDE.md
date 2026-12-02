# multimed

Native Android app that reminds one person to take several medicines, each on its own schedule.
`README.md` is for people who use the project; keep build details here or in `BUILDING.md`.

The `personal-rules` plugin supplies the general rules (worktrees, commits, merging by stage,
releases, changelog). This file holds only what is specific to this repository.

## Commands

Build with JDK 21 (`JAVA_HOME`); the SDK comes from `ANDROID_HOME` or `local.properties`.

- `./gradlew testDebugUnitTest lintDebug assembleRelease`: tests, lint (warnings are errors) and
  the release APK (`app/build/outputs/apk/release/app-release.apk`). Run it before calling a
  change done.
- Release signing: CI sets `SIGNING_*`; locally a gitignored `keystore.properties`
  (`storeFile`, `storePasswordFile`, `keyAlias`) points to the personal key. Without either,
  release falls back to the debug key, which cannot update a release-signed install.
- Version: `-PappVersion=X.Y.Z` (CI passes the tag); never edit `versionName`/`versionCode`.
- `.github/workflows/build.yml` runs on demand only (`workflow_dispatch`): never add push or PR
  triggers, to save Actions minutes.

## Layout

- `docs/PLAN.md`: the spec — what to build, and every decision taken so far.
- `docs/MILESTONES.md`: the order to build it in, each milestone with its "done when".
- `app/`: the Android app (`com.rangelreale.multimed`; Kotlin, Compose, minSdk 31,
  targetSdk 35). `MultimedApp` holds the `AppContainer` (manual DI, `context.appContainer`).

## Architecture

Packages under `app/src/main/java/com/rangelreale/multimed/`:

- `data/`: Room (`AppDatabase`; `medicines`, `schedule_rules`, `dose_events` with their DAOs;
  schema exported to `app/schemas`, add a migration for every version bump) and the DataStore
  `SettingsRepository` (global `GlobalSettings` plus per-medicine `MedicineAlertState`:
  snooze, stop for today, last alert, heads-up shown). `resolveAlertSettings` applies a
  medicine's overrides (null column = use global).
- `reminder/ScheduleLogic`: the pure scheduling engine (no Android, no clock; every function
  takes `now` and a `ZoneId`). Occurrences are derived on demand, never stored. It answers
  pending / missed / next per medicine (`evaluate`), how a logged dose fits (`matchDose`),
  the Home list (`upcoming`), the grouped next alarm (`nextAlarm`), the next heads-up
  (`nextHeadsUp`) and course end (`shouldDeactivate`). Keep logic here, tested on the JVM.
- `reminder/ReminderController`: the single entry point for state changes (`takeDose`,
  `skipDose`, `saveMedicine`, `setActive`, `deleteMedicine`, `refresh`), one mutex, each
  ending in `applyLocked()` (empty until M3 schedules alarms there).
- `ui/`: Compose screens with `StateFlow` view models (`AndroidViewModel`, dependencies from
  `appContainer`). `ui/home` (Home list, Take dose sheet), `ui/medicines` (list, editor, rule
  dialog; `MedicineDraft` / `RuleDraft` hold the editor state and its validation,
  `RuleSummary` the one-line rule text), `Countdown` the pure "in 1h 23m" formatting.
  Pure parts are unit-tested; keep them free of Compose.
- `MultimedApp`: `AppContainer` (manual DI) holds the database, DAOs, settings and controller.

Every state change (take, skip, snooze, stop for today, alarm fired, reschedule, recording
missed doses, deactivating an ended course) goes through `ReminderController`, which asks
`ScheduleLogic` what to do and ends in `applyLocked()`. UI, receivers and the widget never
write the database or the alert state directly.

## Rules

- This is a medication reminder: alarm reliability beats everything else. Use the strongest
  alerting Android allows; never weaken it without being asked.
- `ReminderController` is the single entry point for every state change, as in the spec.
- UI text is English.
