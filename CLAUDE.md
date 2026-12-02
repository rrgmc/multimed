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

## Rules

- This is a medication reminder: alarm reliability beats everything else. Use the strongest
  alerting Android allows; never weaken it without being asked.
- `ReminderController` is the single entry point for every state change, as in the spec.
- UI text is English.
