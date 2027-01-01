# multimed

Native Android app that reminds one person to take several medicines, each on its own schedule.
`README.md` is for people who use the app (with screenshots in `docs/screenshots`); build, signing
and release details go in `BUILDING.md`.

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
  triggers, to save Actions minutes. `.github/workflows/ci.yml` (personal-rules) runs on pull
  requests and `master` and gives the `CI result` check that `master`'s ruleset requires.

## Layout

- `docs/PLAN.md`: the spec — what to build, and every decision taken so far.
- `docs/MILESTONES.md`: the order to build it in, each milestone with its "done when".
- `site/`: the GitHub Pages site (static HTML/CSS); `.github/workflows/pages.yml` adds
  `docs/screenshots` and `docs/icon.png` and publishes it when they change on `master`. Keep it in
  step with the README's features and install steps; `site/index.html` (English) and
  `site/pt-br/index.html` change together, like the app's strings. So do the two `privacy.html`
  (linked in the app): keep them true to what the app stores, shows and backs up, with a new date.
- `play/`: texts, pictures and form answers for Google Play; see `play/README.md`. Keep them true to
  the app, its permissions and the privacy policy, both languages together, with no medical claims.
- `app/`: the Android app (`com.rangelreale.multimed`; Kotlin, Compose, minSdk 31,
  targetSdk 36). `MultimedApp` holds the `AppContainer` (manual DI, `context.appContainer`).

## Architecture

Packages under `app/src/main/java/com/rangelreale/multimed/`:

- `data/`: Room (`AppDatabase`; `medicines`, `schedule_rules`, `dose_events` with their DAOs;
  schema exported to `app/schemas`, add a migration for every version bump and cover it in
  `MigrationTest`, which builds the old version from its schema JSON) and the DataStore
  `SettingsRepository` (global `GlobalSettings` plus per-medicine `MedicineAlertState`:
  snooze, stop for today, last alert, heads-up shown). `resolveAlertSettings` applies a
  medicine's overrides (null column = use global): heads-up minutes, keep ringing, sound and
  early window. Repeat, vibrate and volume boost are global only (no column since database
  version 2). `Medicine.followsDose` / `DoseEvent.shiftMinutes` (database version 5): following
  the time taken; each dated event keeps the offset its due time used. `Medicine.variableDose` /
  `DoseEvent.amount` (database version 6): the optional amount asked when logging a dose.
  `DoseAmount` (pure, tested; database version 7): `DoseUnit` (the dose type, null = free text;
  stored by name), `DoseQuantity` (reads and writes "1/2", "1½", "2.5") and `DoseInput` (what a field
  accepts and offers). Read a dose through `Medicine.usualDose` / `DoseEvent.taken`, never `doseText`
  or `amount`, and show it with `DoseAmount.format` (`ui/DoseText`); enter it with `ui/AmountField`. `Backup` / `BackupCodec`: the versioned JSON backup (medicines, rules, history,
  settings, recent durations; ids kept, alert state left out); a new column or setting goes in
  the codec too, readable from older files. `BackupDao` snapshots and replaces all tables in one
  transaction.
- `reminder/ScheduleLogic`: the pure scheduling engine (no Android, no clock; every function
  takes `now` and a `ZoneId`). Occurrences are derived on demand, never stored. It answers
  pending / missed / next per medicine (`evaluate`), how a logged dose fits (`matchDose`),
  the Home list (`upcoming`), the grouped next alarm (`nextAlarm`), the doses ringing now
  (`ringing`: the alarm's group), the next heads-up (`nextHeadsUp`) and the doses a shown
  banner still applies to (`headsUpShown`), course end (`shouldDeactivate`) and the due time a
  past dose answered (`suggestDueAt`). Following the time taken: `currentShift` derives the
  offset from the latest taken dose (never stored on its own), every function generates usual
  times + offset, answered due times are compared without it (`usualBound`), and `shiftFor` is
  the offset to store with a new event. `overlappingDoses`: the AfterDose doses still in effect
  when an earlier one outlasts a newer one's start, for display only (Home, popup, `MedicineWidget`);
  reminders follow the latest dose (`plannedDose`). Keep logic here, tested on the JVM.
- `reminder/ReminderController`: the single entry point for state changes (`takeDose`,
  `takeAll`, `skipDose`, `snooze`, `snoozeAll`, `postpone` / `postponeUntil` (the next dose, from its due time or to a chosen time), `stopForToday`, `resume`, `editNextReminder`,
  `onAlarmFired`, `onHeadsUp`, `hideHeadsUp`, `reschedule`, `refresh`, `updateSettings`,
  `exportBackup` / `importBackup` (replaces everything, then reschedules), medicine
  edits, history corrections), one mutex, each
  ending in `applyLocked()`. History corrections (`editTakenTime`, `changeStatus`, `deleteDose` /
  `restoreDose` for Undo, `addPastDose`) run through `correctLocked`: the usual missed / course-end
  sync, a dose they make due again counts as rung now (reminds after the repeat interval, never
  at once), and a course they take back below `totalDoses` (deactivated by it, end date not
  past) is reactivated from now. Deleting an entry makes its due time unanswered again under the
  normal rules (pending if latest, missed if superseded, ignored past the 7-day cutoff), so a
  missed entry is corrected (taken / skipped), never deleted. Stop for today: a medicine with only an AfterDose rule resumes when
  a dose is logged; fixed rules stay stopped until the next day, and `resume` records the doses
  the stop hid as skipped. Chosen AfterDose durations are kept per medicine
  (`SettingsRepository.recentIntervals`, `RecentIntervals`). Android side
  effects go through the `AlertEffects` interface (`AndroidAlerts` on the device, `FakeAlerts`
  in tests); its `refreshWidget` redraws the widget.
- `ui/`: Compose screens with `StateFlow` view models (`AndroidViewModel`, dependencies from
  `appContainer`). `ui/home` (Home list, Take dose sheet, `DoseActionsDialog`: the popup of a tapped entry), `ui/medicines` (list, editor, rule
  dialog; `MedicineDraft` / `RuleDraft` hold the editor state and its validation,
  `RuleSummary` the one-line rule text), `ui/alarm` (alarm screen state), `ui/settings`
  (alert defaults, `Permissions`, `Licenses` / `LicensesScreen`: the libraries' licenses, which the
  oss-licenses plugin writes into `res/raw` in release builds only), `ui/medicines/AlertOverridesSection` (per-medicine overrides,
  `AlertOverrides` in the draft: null = *Use default*), `SoundPicker` (system alarm-sound picker
  shared by Settings and the editor), `Countdown` the pure "in 1h 23m" formatting,
  `NextReminderPicker` (the next-dose picker, used by the take sheet and *Edit next
  reminder*) with its pure rules in `NextReminderMath`, `ui/history` (History tab: rows,
  day grouping, time since previous and the actions per status in the pure `HistoryLogic`;
  messages such as Undo go through `HistoryViewModel.messages`). An AfterDose medicine's Take on the alarm
  screen silences the service, unlocks and opens the take sheet (`MainActivity.takeIntent`); the
  dose stays due and repeats until logged.
  Pure parts are unit-tested; keep them free of Compose.
- `widget/`: the Glance home-screen widget (`DoseWidget`, `DoseWidgetReceiver`). `WidgetLogic` (pure,
  tested) turns `HomeViewModel.buildState` into the widget's rows (Home's list and order; stopped
  medicines and those with `Medicine.showInWidget` off left out), how many fit (`SizeMode.Responsive`: compact below 100dp tall), the first
  row's label and the next refresh. The widget only reads the data. `WidgetTicker`:
  `refreshWidget` → `refreshAsync` redraws every instance after each controller change (so also on
  the reschedule receiver paths) and never throws into the alarm path; a non-wakeup
  `AlarmManager.RTC` alarm redraws it each minute while the screen is on, cancelled when no widget
  is placed. A refresh restarts a still-open Glance session's flows, so a time-zone change shows
  at once. Tapping it opens Home; an overdue row opens that medicine's take sheet.
  `MedicineWidget`: one medicine, chosen in `MedicineWidgetConfigActivity` and kept in the
  widget's Glance state (`PreferencesGlanceStateDefinition`); `MedicineWidgetLogic` (pure, tested)
  gives its status by schedule kind, AfterDose progress, layout by size (`MedicineLayout`) and
  next refresh. Both kinds build from one `WidgetData` read, and the ticker serves both.
- `i18n/`: the app's language (Settings → Language). `AppLanguage` (pure, tested) lists the
  languages and matches tags; `AppLocales` keeps the choice in the system's per-app language on
  Android 13+ and in shared preferences on Android 12, where `AppLocales.wrap` in
  `attachBaseContext` (application, both activities, `AlarmService`) applies it. A new entry point
  with its own context needs that hook too.
- `MultimedApp`: `AppContainer` (manual DI) holds the database, DAOs, settings, `AlarmScheduler`,
  `Notifications` and the controller, and the `clock` / `zone` they read (tests fix them); it
  creates the notification channels at start.

Alarm pipeline (keep its hard-won details):

- `applyLocked()` schedules one exact `AlarmManager.setAlarmClock` alarm (`AlarmScheduler`) for
  the earliest trigger over all medicines (due, snooze end, or repeat while ignored, from
  `lastAlertAt` + `repeatMinutes`), updates the alarm notification when its group shrinks and
  dismisses it when nothing rings. `AlarmReceiver` → `onAlarmFired()` ignores stale alarms,
  stores `lastAlertAt` for the whole group (so a dose rung early with its group does not ring
  again at its own time) and starts `AlarmService` with the group and its strongest settings
  (`combineAlerts`: keep ringing if any, first medicine's sound; repeat, vibrate and volume
  boost are global, the same for every medicine).
- `AlarmService` is a `systemExempted` foreground service (the type Android allows to apps holding an
  exact alarm permission; no type before Android 14) ringing on the alarm
  stream with audio focus, `USAGE_ALARM` vibration and the optional volume boost; "keep ringing" loops until
  answered, otherwise it rings one minute and the repeat alarm starts it again. Its notification
  uses a silent channel; `Notifications.ring` falls back to a sounding channel if the service
  cannot start. Channel settings are immutable once created: use a new channel id to change
  them. With Do Not Disturb access (`ACCESS_NOTIFICATION_POLICY`), `createChannels()` (re-run on
  resume) keeps Override Do Not Disturb on the alarm channels.
- `AlarmActivity` (over the lock screen) lists `ScheduleLogic.ringing` and finishes itself once
  it is empty. Android 14+ revokes `USE_FULL_SCREEN_INTENT` for sideloaded apps (notably on
  updates), so `AlarmService` also starts `AlarmActivity` directly when "Display over other
  apps" is granted, and `Notifications.updateSetupWarnings()` posts a fix-it notification when
  neither works (and when exact alarms are not allowed).
- Heads-up banner (pre-alert): `applyLocked()` also schedules an exact
  `setExactAndAllowWhileIdle` alarm (never `setAlarmClock`, so the status bar keeps the dose's
  alarm) at the next `dueAt - preAlertMinutes` (per medicine, 0 = off) → `HeadsUpReceiver` →
  `onHeadsUp()`, which marks the doses `preAlertShownFor` (once per due time) and posts a silent,
  public notification on its own channel with a countdown chronometer, Take
  (`MainActivity.takeIntent(..., silenceAlarm = false)`, Home for a group) and Hide
  (`hideHeadsUp`). Doses whose banners fall within the group window share one; a later banner
  joins a visible one (the medicine ids ride in the notification's extras) but a hidden one never
  comes back (`HeadsUpBanner.merge` / `restrict`). Every `applyLocked()` shrinks or removes it
  once it no longer applies (logged, snoozed, stopped, due or rung early with its group).
- `RescheduleReceiver` calls `reschedule()` on boot, app update, time set, time-zone change and
  exact-alarm permission grant; `MainActivity` does too when it starts (a force stop clears
  alarms). Never start the ringing service from these: an overdue dose gets an alarm in the
  past, which fires at once with the alarm's background-start exemption.

Every state change (take, skip, snooze, stop for today, alarm fired, reschedule, recording
missed doses, deactivating an ended course) goes through `ReminderController`, which asks
`ScheduleLogic` what to do and ends in `applyLocked()`. UI, receivers and the widget never
write the database or the alert state directly. Each change runs through `locked`, which finishes it
even when its caller is canceled (the alarm screen closes as soon as the dose is logged).

## Rules

- This is a medication reminder: alarm reliability beats everything else. Use the strongest
  alerting Android allows; never weaken it without being asked.
- `ReminderController` is the single entry point for every state change, as in the spec.
- UI text in `res/values/strings.xml` (English, the default) and `res/values-pt-rBR/strings.xml`:
  change both in the same change. A new language also goes in `res/xml/locales_config.xml` and
  `localeFilters` in `app/build.gradle.kts`, and in `AppLanguage`.
