# multimed

Native Android app that reminds one person to take several medicines, each on its own schedule.
`README.md` is for people who use the project; keep build details here or in `BUILDING.md`.

The `personal-rules` plugin supplies the general rules (worktrees, commits, merging by stage,
releases, changelog). This file holds only what is specific to this repository.

## Commands

The Android project does not exist yet; these are the planned commands (see `docs/PLAN.md`).

- `./gradlew assembleRelease`: build the APK.
- `./gradlew testDebugUnitTest lintDebug`: run the unit tests and lint. Run them before calling a
  change done.

## Layout

- `docs/PLAN.md`: the spec — what to build, and every decision taken so far.
- `docs/MILESTONES.md`: the order to build it in, each milestone with its "done when".
- `app/`: the Android app (planned).

## Rules

- This is a medication reminder: alarm reliability beats everything else. Use the strongest
  alerting Android allows; never weaken it without being asked.
- `ReminderController` is the single entry point for every state change, as in the spec.
- UI text is English.
