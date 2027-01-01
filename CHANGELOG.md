# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project
adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.5.0] - 2027-01-01

### Added

- A medicine can have a **dose type** (pill, capsule, drop, puff, sachet, patch, ml, mg, mcg, g or IU) and a usual dose picked with one tap. **Allow fractions** adds ¼, ⅓, ½, ⅔, ¾ and 1½ for a dose that can be split. Medicines you already have keep their written dose.
- When a dose varies each time, logging it offers the same quantities, starting at the usual dose.
- The sheet that **Take** opens also has **Stop for today without a dose**.

## [1.4.1] - 2027-01-01

### Added

- Releases also have a bundle (`.aab`) for Google Play. To install MultiMed yourself, keep using the `.apk`.

## [1.4.0] - 2027-01-01

### Added

- Settings → About has the privacy policy, the licenses of the libraries in the app, and a note to ask your doctor or pharmacist about your medicines. The note also shows while you have no medicines yet.

### Changed

- The app targets Android 16.
- **Unrestricted battery** in Settings → Permissions opens Android's list of apps, where you choose MultiMed, instead of a direct question. Reminders ring without it too.

### Fixed

- The README and the site now say that Android's own backup, when it is on, saves a copy of your medicines and history in your Google account.
- Taking or skipping the last dose on the alarm screen could leave the alarm ringing until the next reminder, although the dose was logged. It now always stops.

## [1.3.0] - 2026-12-20

### Added

- A dose of an "after each dose" medicine taken while the previous one is still active no longer hides it: Home and the **One medicine** widget list every active dose and when each one ends. The reminder still follows the latest dose.

## [1.2.1] - 2026-12-17

### Added

- A medicine can be set to *Dose varies each time*: logging a dose then asks how much you took (optional), and History shows it and lets you change it.

### Fixed

- History no longer labels the doses of a medicine taken on demand ("after each dose") as extra.

## [1.2.0] - 2026-12-15

### Added

- The medicine editor has an **Active** switch: turn it off to stop a medicine's reminders and take it off Next and the widgets, without deleting it.
- **Log and stop for today** when logging a dose of an "after each dose" medicine: for one taken once a day, the next dose only marks when the effect ends and nothing rings until the next dose.
- **Stop for today** on the alarm notification of a single medicine, in place of Snooze 15.

### Changed

- A medicine stopped for today on Home shows its time, a short label and the countdown, like the other entries, instead of a sentence that wrapped over several lines, and no longer has its own Resume button (tap it: the popup has Resume). Its popup says the effect "ended" once that time has passed.

### Removed

- The buttons that rounded the next dose to :00 / :30 when logging a dose.

## [1.1.0] - 2026-12-06

### Added

- *Follow the time I take it*: a medicine with fixed times can follow the time you really take
  it (taken at 10:00 instead of 08:00, the next dose is due at 10:00); a few minutes late does not
  move it, and taking it near the usual time brings it back. Home shows the usual time next to a
  moved one.
- *Postpone to…*: the next dose can be postponed, before it is due, by any duration or to a clock
  time; the postponed time shows its day.

## [1.0.0] - 2026-12-05

### Changed

- First stable release: the same app as 0.10.0, now version 1.0.0.

## [0.10.0] - 2026-12-05

### Added

- The alarm screen shows each medicine's notes.
- A medicine has a Memo field for longer text kept for the record, shown only in the editor.
- Leaving the medicine editor with unsaved changes asks before discarding them.

### Fixed

- With large fonts, a medicine's name no longer shrinks to a sliver beside a long time or status on Home and the alarm screen, and the Overdue buttons wrap instead of breaking words.

## [0.9.0] - 2026-12-03

### Added

- Tapping an entry on the Next tab opens a popup with its details and every action that applies:
  take now, skip or postpone the next dose, snooze, stop for today or resume, edit next reminder
  and edit medicine.
- A second home-screen widget, **One medicine**, follows a single medicine: before its first dose
  it offers to start it; then it shows the time left until the next dose with a progress bar, the
  last dose and the course, with more details the bigger you make it.

### Removed

- The ⋮ menu on the Next tab's entries; its actions are in the new popup.
- The Next tab's Take now button: tap an entry instead (Take now is in its popup), or Start on a
  medicine with no dose scheduled yet.

## [0.8.1] - 2026-12-02

### Added

- A medicine can be left out of the home-screen widget: untick *Show in widget* in its editor. The
  app's Home list still shows it.

## [0.8.0] - 2026-12-02

### Added

- Settings → Backup exports medicines, schedules, history and settings to a JSON file and imports
  one back, replacing everything and setting the alarms again.

### Fixed

- Android 12: the app's language is now included in the phone's automatic backup.

## [0.5.0] - 2026-12-02

### Added

- The app is available in Brazilian Portuguese as well as English. It follows the phone's language, or the language chosen for MultiMed in Android's app language settings (Android 13 and later).
- Settings has a Language option to pick English or Brazilian Portuguese for the app, or to follow the phone's language.

### Changed

- Repeat interval, vibration and "Make sure it is audible" are now set only in Settings, for every medicine; the medicine editor no longer overrides them, and values set per medicine are dropped.

### Fixed

- The next-dose picker keeps its buttons in shape with a large font: -15m and +15m stay on one line at equal width, and the round-to buttons move to the next line instead of being squeezed empty.
- The tab labels at the bottom stay on one line with a large system font: a label that does not fit shrinks instead of wrapping ("Medicine / s").

## [0.1.0] - 2026-12-02

### Added

- History tab: every dose by day, newest first, as taken (with the time it was taken and its
  planned time when they differ), skipped, missed or extra, with the time since the previous
  dose of the same medicine. Filter by medicine.
- Correct the history: tap an entry to change its time, mark it taken, skipped or missed, or
  delete it (with Undo); add a forgotten past dose, counted as the scheduled dose it answered.
  Reminders follow the corrected history: a dose made due again reminds after the repeat
  interval, and a course a deleted dose had completed starts again.
- A heads-up banner a few minutes before each dose (10 by default, 0 turns it off): silent,
  shown on the lock screen with a countdown to the dose, with Take and Hide. Medicines due close
  together share one banner; a hidden banner does not come back, and the banner goes away once
  the dose is logged, snoozed, stopped or starts ringing.
- Every alert setting can be overridden per medicine in its editor's Alerts section: heads-up
  minutes, repeat, keep ringing, alarm sound (the default, the system default or a chosen
  sound), vibrate, volume boost and early dose window. Each shows "Use default" with the global
  value, or the chosen value with a way back to the default.
- Due times inside sentences read naturally, e.g. "Resumes tomorrow at 3:35 AM".
- Medicines can be added and edited with their schedule: fixed times, every few hours within a
  daily window, or a set time after each dose, on every day, chosen weekdays or every N days,
  with an optional start date, end date or number of doses.
- The Next tab lists the doses coming up with a countdown, overdue doses on top with Take and
  Skip, and Take now logs a dose of any medicine at the time it was really taken.
- Taking a dose of an after-dose medicine chooses when the next one is due: quick
  durations (the medicine's default and the last ones used), 15-minute steps, one tap to round to
  :00 or :30, or a clock time, with the taken time editable. This works from the Next tab, Take
  now, the alarm notification and the alarm screen, where Take silences the alarm and the dose
  stays due until it is logged.
- Edit next reminder changes when an after-dose medicine is due next.
- Stop for today, per medicine, from the Next tab or the alarm screen: an after-dose medicine
  stays stopped until its next dose is logged, a fixed schedule resumes the next day. Stopped
  medicines show in their own section with when their effect ends, or when they resume, and a
  Resume button.
- Home-screen widget with the next doses due, as many as fit its size (overdue first, as on the
  Next tab), and a countdown to the first one: red near the time, "Due now" or "5m late" once due,
  the snooze time when snoozed. Stopped medicines are left out. It updates at once after a dose is
  taken, skipped or snoozed and after clock or time-zone changes, and each minute while the
  screen is on. Tap it to open the app; tap an overdue dose to log it.
- Medicines ring like an alarm clock when a dose is due: on the alarm volume, with vibration,
  full screen over the lock screen, and again every few minutes while ignored. Doses due within a
  few minutes of each other ring together as one alarm.
- The alarm screen lists every medicine due with Take, Skip and Snooze (5, 15 or 30 minutes), plus
  Take all and Snooze all; the alarm notification has Take and Snooze 5 or 15 minutes.
- Overdue doses on the Next tab can be snoozed.
- The Settings tab sets the alarm defaults (repeat interval, keep ringing, sound, vibration, volume
  boost, heads-up minutes, early dose window, ring-together window) and shows which permissions the
  alarms need, with a button to allow each. The Next tab warns when alarms cannot ring on time.
- Alarms are restored after a restart, an app update, and clock or time-zone changes.

### Fixed

- The medicine editor keeps its scroll position after closing a dialog that used the keyboard.
- Take from the alarm, the heads-up banner or an overdue widget row now always opens the take sheet, even right after a medicine was changed on another tab (it could open Home without it).
