# MultiMed — multi-medicine reminder (Android)

## Overview

A native Android app that reminds one person to take several medicines, each with its own
schedule, with combinable schedule rules, alarm-clock-grade alerting, a heads-up banner,
snooze, repeat-if-ignored, history and a home-screen widget. Reliability of the
alarm beats everything else: use the strongest alerting Android allows.

## Goals

- Many medicines, each with one or more schedule rules that combine.
- Rules cover: N times per day at specific times, every N days, every X hours, and a
  "next dose chosen when the dose is taken" style (with *effect ends* and *stop for today*).
- A fixed schedule can follow the time a dose was really taken ("every day at 08:00, but if
  I take it at 10:00, tomorrow at 10:00").
- Main screen lists the next doses due: medicine, due time, and time left ("in 1h 23m").
- Alarm-grade reminders (alarm stream, full-screen over the lock screen, exact scheduling)
  with snooze, repeat-every-N-minutes if ignored, optional keep ringing, configurable sound
  and "make sure it is audible" (volume boost, DND override).
- Heads-up banner N minutes before a dose (default 10), global with a per-medicine override.
- Alert settings global; heads-up minutes, keep ringing, sound and early window are also
  overridable per medicine, each override showing *Use default* or a value. Repeat minutes,
  vibrate and volume boost are global only, the same for every medicine.
- History of every dose: taken (with actual time), skipped, missed.
- Home-screen widget listing the next medicines due.
- Survives reboot, app update, clock and time-zone changes.

## Non-goals

- Multiple people / profiles.
- Cloud sync or accounts.
- Play Store distribution (sideloaded APK).
- Drug database, interaction checks.
- Stock / pill count and refill reminders (maybe later).

## Design

Kotlin, Jetpack Compose + Material 3, minSdk 31, targetSdk 36,
manual DI through an `AppContainer`. Package `com.rangelreale.multimed`. UI text in English (en-US,
the default) and Brazilian Portuguese (pt-BR), following the system language or the one chosen in
Settings (per-app language on Android 13+).

### Medicine and schedule rules

**Dose type** — what a dose is counted in (pill, capsule, drop, puff, sachet, patch) or measured in
(ml, mg, mcg, g, IU), or *Free text* (the default), where the dose is the written dose text. With a
type, the *usual dose* is a quantity, stored as a number and shown in the app's language. A counted
type takes whole numbers unless *Allow fractions* is on (off by default): without it a fraction is
refused, never rounded. Measured types always take decimals. Quantities are typed ("1/2", "1½", "2.5") or
picked with one tap: 1 to 5 for a counted type, ¼ ⅓ ½ ⅔ ¾ 1 1½ 2 3 with fractions, or half, one, one
and a half and two times the usual dose for a measured type. A number that may have a thousands
separator ("1,000" in English) is refused. Without a usual dose, the old dose text stays shown.

**Variable dose** — *Dose varies each time* (off by default): logging a dose of the medicine
(take sheet, *Add past dose*) has an optional *Dose taken* field, a quantity of the dose type
(starting at the usual dose) or free text, kept with the dose and shown in History instead of the
medicine's usual dose. A dose keeps the unit it was logged in. History's *Change dose* corrects it. Its Take
on the alarm screen opens the take sheet, as for AfterDose. *Take all* logs no amount.

A `Medicine` has a name, an optional dose (see above), notes (also shown on the
alarm screen), a memo (longer text for the record, shown only in the editor), a color, a
*Dose varies each time* switch (see below), an active flag, an optional start and end date, alert overrides (see Settings), and a list of
`ScheduleRule`s. Rule kinds:

- **TimesOfDay** — a list of clock times (08:00, 14:00, 20:00) on the days allowed by a
  day filter.
- **Interval** — every X hours (and minutes) from an anchor clock time, optionally limited
  to a daily window (e.g. 07:00–23:00), on the days allowed by a day filter.
- **AfterDose** — the next dose is
  due a chosen duration after the previous one was taken. When logging, the user picks a
  duration (default = the rule's interval, ±15 min steps, recently used durations as quick
  choices) or an explicit clock time, and can set the real *taken at* time. *Edit next
  reminder* changes it later. Supports *stop for today* and shows *effect ends at* while
  stopped; *Log and stop for today* does both at once, for a medicine taken once a day whose
  next dose only marks when the effect ends. A dose taken before an earlier one ended runs
  alongside it: every dose still in effect is **listed** (taken, ends, time left), but the reminder,
  *effect ends*, *Edit next reminder* and missed doses follow the latest dose only. The list is
  derived from history (`ScheduleLogic.overlappingDoses`) and shows only when a dose other than
  the latest is still active.

Day filter: every day, specific weekdays, or every N days counted from the start date.

**Follow the time taken** — a per-medicine switch, *Follow the time I take it* (off by
default), shown in the editor when the medicine has a TimesOfDay or Interval rule. The rules'
times become the *usual* times, and the medicine keeps one **offset** that moves all of them:
every due time is its usual local date-time plus the offset (so 22:00 + 3h is 01:00 the next
day, a day filter applies to the usual day, an Interval window moves with its times, and the
wall clock holds across DST). AfterDose rules are not affected.

- Only a taken dose that answers a due time changes the offset; skipped and missed doses
  keep it. With `T` = 30 min (fixed, no setting), `due` the due time it answered and `usual`
  that due time without the offset:
  - taken within `T` of `due`: the offset stays (an alarm answered a few minutes late does
    not creep later every day);
  - otherwise taken within `T` of `usual`: the offset becomes 0 (back to the usual time);
  - otherwise: the offset becomes `takenAt − usual`.
- Which due time a dose answers: the pending one as usual; otherwise the next one, even
  beyond the early window, as long as the dose is closer to it than to the previous due time
  of the medicine (a dose closer to the one already answered stays an extra dose).
- The offset is derived from history (the latest taken dose that answered a due time), never
  stored on its own, so editing or deleting that dose (Undo included) moves the schedule back.
  Each dose event keeps the offset its due time was computed with, so the engine can tell
  which usual due times are already answered.
- Home and the dose popup show *usual 08:00* next to a due time that is moved; the rule
  summary adds *follows the time taken*.

Example (every day at 08:00): taken at 08:10 → tomorrow 08:00; taken at 10:00 → tomorrow
10:00, and 10:20 the day after keeps 10:00; taken at 08:15 that day → back to 08:00.

A course can end on an optional end date or after an optional total number of taken doses;
the medicine then becomes inactive automatically (it can be reactivated).

The rules of one medicine combine as the union of their due times (merged when two rules
give the same time). There are no exclusion or boolean rules: each rule carries its own day
filter and, for Interval, its daily window.

*Stop for today* works per medicine for every rule kind: an AfterDose medicine stays stopped
until its next dose is logged; a fixed-schedule medicine resumes at its first occurrence of
the next day. While stopped, Home shows *effect ends at* (the planned next dose) for
AfterDose medicines; Resume is in the entry's popup, not on the card.

An overdue dose becomes **missed** (recorded in history) as soon as the next occurrence of
the same medicine comes due; only the latest occurrence stays pending, so doses never stack.

Taking a dose early: for TimesOfDay / Interval rules, a dose taken within
`earlyWindowMinutes` (default 120, per-medicine override) before the next occurrence
satisfies that occurrence, which then does not ring; the grid does not move. Earlier than
that it is recorded as an extra, unscheduled dose. For AfterDose the next due time always
counts from the real *taken at*. A medicine that follows the time taken moves its grid
instead (see above).

### Scheduling engine

Pure functions in `reminder/ScheduleLogic` (unit-tested):
given the medicines, their rules and the dose history, compute every upcoming due
occurrence (`DueDose(medicineId, dueAt)`), the next alarm trigger and the next heads-up
trigger. Nothing is pre-generated in the database; occurrences are derived on demand.

`ReminderController` stays the single entry point for every state change (take, skip,
snooze, stop for today, alarm fired, reschedule); each change ends in `applyLocked()`,
which reschedules the one exact `setAlarmClock` alarm for the earliest trigger over all
medicines, schedules the heads-up alarm, dismisses alerts that no longer apply and refreshes
the widget.

### Alerting

- `AlarmService` foreground service rings on the alarm stream with audio focus, alarm
  vibration and optional volume boost; `AlarmActivity` full-screen over the lock screen,
  started directly when "Display over other apps" is granted (Android 14+ revokes
  full-screen intent for sideloaded apps); fix-it notification when neither works.
- Doses due within a grouping window (`groupWindowMinutes`, default 5) of each other ring as
  one alarm at the earliest of their times. The alarm screen lists each medicine with Take /
  Skip / Snooze, plus *Take all* and *Snooze all*.
- Snooze 5/15/30 from the alarm screen. The notification has Take, Snooze 5 and Stop for
  today for one medicine, or Take, Snooze 5 and Snooze 15 for a group (Android shows three
  actions at most).
- Repeat while ignored every `repeatMinutes`, derived from `lastAlertAt`; "keep ringing"
  loops the sound until answered, otherwise each ring lasts one minute.
- Heads-up banner: silent, dismissible lock-screen notification with a countdown,
  `preAlertMinutes` before a dose, once per due time.
- Permissions screen (notifications, exact alarms, full-screen, overlay,
  unrestricted battery, DND override).

### Sensitive permissions

Google's rules as read on 2027-01-01. They decide what the manifest may ask for; read them again
before a submission to Google Play.

| Permission | Use in the app | Why it stays |
|---|---|---|
| `USE_EXACT_ALARM` (`SCHEDULE_EXACT_ALARM` up to Android 12L) | `AlarmScheduler`: the dose alarm and the heads-up banner | Google allows it for an [alarm app](https://support.google.com/googleplay/android-developer/answer/16558241), and ringing at the exact time is the app's purpose |
| `USE_FULL_SCREEN_INTENT` | `Notifications.buildAlarm`: the alarm screen over the lock screen | Same page: setting an alarm is one of the allowed uses |
| `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | `AlarmService` while it rings | [Android](https://developer.android.com/develop/background-work/services/fgs/service-types) allows it to apps holding an exact alarm permission; `mediaPlayback` is for playback the user started |
| `SYSTEM_ALERT_WINDOW` | `AlarmService` opens the alarm screen when the full-screen alarm is blocked; the app draws no overlay | Android can turn the full-screen alarm off for installs from outside Google Play. Optional, and granted only on Android's own settings screen |
| `ACCESS_NOTIFICATION_POLICY` | `Notifications.createChannels` keeps Override Do Not Disturb on the alarm channels; the app never changes the Do Not Disturb mode | Without it the alarm screen and notification can stay hidden during Do Not Disturb. Optional, and granted only on Android's own settings screen |

`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` is not used: Google Play restricts it to
[a few kinds of app](https://developer.android.com/training/monitoring-device-state/doze-standby),
and alarm apps are not listed. The permissions screen opens Android's battery list instead.
`setAlarmClock` alarms ring in battery saving without the exemption.

### Screens

- **Home** — every dose due in the next 24 hours, plus each active medicine's next dose if
  it is further away (medicine, dose text, due time, "in 1h 23m", red near the time);
  overdue doses on top with Take / Skip / Snooze; stopped medicines show *effect ends at*.
  Tapping an entry opens its popup, whose *Take now* logs an early dose; a medicine with
  nothing scheduled is listed with *Start* (logs its first dose). No separate Take now button.
  An AfterDose medicine whose doses overlap lists them on its entry (once: the overdue or next
  one, or its stopped / unscheduled card) and in the popup.
- **Medicines** — list, add/edit medicine and its rules, alert overrides.
- **History** — doses grouped by day, filterable by medicine, time since previous dose of
  the same medicine; edit time, dose taken or status, delete, add a forgotten past dose. A taken
  dose that answered no due time shows as *Extra* only for a medicine with a fixed rule; one
  taken on demand (only AfterDose rules) shows as *Taken*.
- **Settings** — global alert defaults, permissions, backup (export / import JSON), language, and About: the medical note, the privacy policy (a page of the site) and the libraries' licenses.

### Widget

Glance widget listing the next doses due, as many as fit its size (`SizeMode.Responsive`;
medicine and time, countdown on the first),
refreshed each minute while the screen is on (`WidgetTicker`); tap opens the app.
Each medicine has a *Show in widget* checkbox in its editor (on by default); an unchecked
medicine is left out of the widget but still listed on Home.

A second widget, **One medicine** (`MedicineWidget`), follows a single medicine picked when it is
placed (`MedicineWidgetConfigActivity`, reconfigurable). It shows the state for its kind of
schedule: AfterDose not started (tap logs the first dose), time left until the planned next dose
with a progress bar from the last dose, *effect ends* while stopped; fixed rules: the next dose,
late / snoozed, *resumes*. Also its last dose ("2h 10m ago") and the course count. Layout by
size: one cell (name and time left), one row (status and due time), two rows (plus next time,
progress, last dose), taller (plus course and a Take / Start button). Overlapping doses take the
last dose's place: when each ends on two rows, a line per dose when taller (up to three). Tap: the take sheet when a
dose is due or it waits to be started, else Home; a deleted medicine asks for another one.

## API

None (standalone app). Internal entry points: `ReminderController` methods.

## Data

Room database:

- `medicines` — id, name, doseText, notes, memo (database version 4), color, active, startDate,
  endDate, alert overrides (nullable columns: null = use global): preAlertMinutes, keepRinging, alarmSound,
  earlyWindowMinutes. Repeat, vibrate and volume boost have no column (global only; dropped in
  database version 2). followsDose (database version 5): *Follow the time I take it*.
  variableDose (database version 6): *Dose varies each time*. doseUnit, doseQuantity and
  allowFractions (database version 7): the dose type (null = free text, in doseText), the usual dose
  and *Allow fractions*.
- `schedule_rules` — id, medicineId, kind, JSON or columns for the rule's parameters.
- `dose_events` — id, medicineId, dueAt (null for unscheduled), takenAt, status
  (taken / skipped / missed), nextDueAt + intervalMinutes for AfterDose rules, shiftMinutes
  (database version 5; the offset `dueAt` was computed with, null when the medicine does not
  follow the time taken). amount (database version 6; the amount taken of a variable dose, null
  when not given). quantity and unit (database version 7): the same for a medicine with a dose type.

The backup carries followsDose and shiftMinutes; older files read as off / null.

DataStore for global settings and transient alert state (snoozedUntil per medicine,
lastAlertAt, preAlertShownFor, stopped-for-today per medicine).

Backup: Android Auto Backup on (database + DataStore), and a manual JSON export / import of
medicines, rules, history and settings through the system file picker.

## Errors

- Alarm cannot show full-screen: start the alarm screen over other apps and post a fix-it notification.
- Exact alarm permission revoked: warn on Home and in a notification.
- Clock / time-zone change, reboot, update: reschedule from `Receivers`.

## Rollout

New repository; the app ships as a sideloaded APK. Every APK, local or CI, is signed with the
owner's personal release key, so each build installs over the previous one keeping data. The
key and its password stay out of the repository: local builds read them from the path in
`CLAUDE.local.md` (gitignored), the release workflow (`.github/workflows/release.yml`, on
`v*` tags) from the `ANDROID_*` secrets of the GitHub environment `release`. No keystore is
committed.

- `.github/personal-rules.yml` with `stage: early`: work on feature branches, merged locally.
- CI: one `workflow_dispatch`-only workflow that runs unit tests and builds the release APK
  (saves Actions minutes).
- Build check: `./gradlew testDebugUnitTest lintDebug assembleRelease`; a Robolectric
  app-flow test (`AppFlowTest`) covers alarm, notification and controller code.

## Open questions

- Follow the time taken: a *Back to usual time* action, and moving every later dose at once
  for these medicines, would need a stored offset instead of one derived from history; left
  out until real use asks for them (taking the dose near the usual time already resets it, and
  *Postpone to…* plus taking the dose then moves the following days).

## Decisions

- Rules of a medicine combine as a union; day filters and windows live inside each rule (simple to edit on a phone; asked 2026-12-01)
- Both Interval (fixed clock grid) and AfterDose (counts from the dose taken) rule kinds (no drift for fixed meds; asked 2026-12-01)
- An overdue dose becomes missed when the next one of the same medicine is due (avoids double doses; asked 2026-12-01)
- Doses due within a window (default 5 min) ring as one grouped alarm with per-medicine and "all" actions (less noise; asked 2026-12-01)
- Stop for today is per medicine, for every rule kind (asked 2026-12-01)
- No stock / refill tracking in v1 (scope; asked 2026-12-01)
- Early dose within a window (default 2h) satisfies the next fixed occurrence without moving the grid; AfterDose counts from real time (asked 2026-12-01)
- Home lists the next 24h plus each medicine's next dose; widget shows as many as fit (no medicine hidden; asked 2026-12-01; amended 2026-12-02: a medicine can opt out of the widget, see below)
- Per-medicine *Show in widget*, on by default; Home is unaffected (asked 2026-12-02)
- A second widget for one chosen medicine, showing what fits its kind of schedule (mainly AfterDose: not started, time left with progress, effect ends) and more details as it grows (asked 2026-12-03)
- Tapping a Home entry opens a popup with its details and only the actions that apply (take, skip or postpone the next dose, snooze an overdue one, stop for today / resume, edit next reminder, edit medicine); no ⋮ menu. Postpone moves the next dose's alarm later from its due time (asked 2026-12-03)
- *Postpone to…* postpones the next dose, before it is due, by any duration from its due time or to a clock time, with the take sheet's picker; only that dose moves (a medicine that follows the time taken moves the next days when it is taken; asked 2026-12-06)
- History: edit time/status, delete, add past doses; JSON export/import and Android Auto Backup; no CSV (asked 2026-12-01)
- Per-medicine *Dose varies each time*: logging a dose asks for the amount, optional (asked 2026-12-17)
- A dose type separate from the quantity, *Allow fractions* per medicine, and quantities picked with one tap; free text stays the default so existing medicines do not change (asked 2027-01-01)
- The take sheet offers *Stop for today without a dose* for a medicine with a dose scheduled: Take on the alarm screen leads there, and it had only *Log and stop for today* (asked 2027-01-01)
- History labels an unscheduled dose *Extra* only for medicines with fixed times; doses of medicines taken on demand (AfterDose only) are plain *Taken* (asked 2026-12-17)
- A course ends by optional end date or dose count, then the medicine deactivates (covers antibiotics; asked 2026-12-01)
- AfterDose is complete: duration picker, edit next reminder, stop for today, effect ends (asked 2026-12-01)
- Overlapping doses of an AfterDose medicine are all shown but ring once, for the latest dose: a reminder at the end of an earlier one would suggest taking more while a dose is active (asked 2026-12-20)
- The log-dose sheet of an AfterDose medicine also has *Log and stop for today*; the next-dose picker has no rounding to :00/:30, which was never used (asked 2026-12-15)
- The stopped card on Home shows time, a short label and countdown like the other entries, with no Resume button (the popup has it) (asked 2026-12-15)
- The alarm notification of one medicine offers Stop for today in place of Snooze 15, so it can be stopped without opening the app; a group keeps Snooze 15 (asked 2026-12-15)
- Every alert setting is overridable per medicine (one generic override UI; asked 2026-12-01; amended 2026-12-02: repeat, vibrate and volume boost became global only, see below)
- Repeat interval, vibrate and volume boost are global only; the other alert settings stay overridable per medicine (asked 2026-12-02)
- A fixed schedule that follows the time taken is a per-medicine switch moving the fixed rules by one offset from the last taken dose, with a fixed 30 min tolerance; not a new rule kind, and not AfterDose with 24h (keeps one-tap take, missed doses, day filters and the early window; asked 2026-12-06)
- Repository at stage early, on-demand CI APK build (asked 2026-12-01)
- Sign every APK with the owner's personal release key, never a committed debug keystore (key stays private; asked 2026-12-01)
- Android's cloud backup stays on as it is, also on phones that cannot encrypt it; the README and the site say that it copies the data to the Google account (asked 2027-01-01)
- The permissions screen opens Android's battery list, without the restricted direct request; the oldest version stays Android 12, tested there only with Robolectric (asked 2027-01-01)
- Google Play only with a personal account: no release there if Google refuses one. The store material is in `play/` (asked 2027-01-01)

## Original request

Create an android native application to manage remembering to take multiple medicines.

Each medicine might have different rules, amount of times per day, or maybe every N days, at specific times, or every X hours. A combination of these rules must be possible, they being possible.

Reminders must be set with the highest Android priotity, has this is for taking medicine.

The main window should show a list of the next medicies to be taken, how long until the time, and the time itself.

Medicine alarms should allow snoozing.

History should be stored.

A setting on how long, in minutes, that a heads up notification should show before the medicide time, default 10 minutes. It should be possible to override it per medicine.

Setting to repet if ignored every N minutes. Setting to keep ringing until you respond. Alarm sound configurable, global and overridable per medicine. Setting to make sure it is audible.

It must have an Android widget to show the next medicines due.

The medicine configuration must allow a medicine whose next dose is chosen when it is taken (effect ends, stop for today, etc)
