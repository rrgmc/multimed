# MultiMed

An Android app that reminds you to take your medicines, each on its own schedule. Reminders ring
like an alarm clock, even when the phone is locked or on Do Not Disturb, and keep coming back
until you answer them.

**Website:** <https://rrgmc.github.io/multimed/> ([em português](https://rrgmc.github.io/multimed/pt-br/))

<p>
  <img src="docs/screenshots/home.png" width="240" alt="The Next tab: an overdue dose on top, then the doses coming up with a countdown">
  <img src="docs/screenshots/alarm.png" width="240" alt="The alarm screen with Take, Skip, Snooze and Stop for today">
  <img src="docs/screenshots/medicines.png" width="240" alt="The Medicines tab listing each medicine with its schedule">
</p>

- **Any schedule**: set times of day, every few hours within a daily window, every N days, on
  chosen weekdays, or a set time after you take each dose ("every 6 hours after the last one").
  A medicine can combine several of these.
- **Alarm-grade reminders**: rings on the alarm volume, shows over the lock screen, repeats every
  few minutes while ignored, and can raise the volume so you hear it.
- **Heads-up banner** a few minutes before each dose, with a countdown.
- **History** of every dose taken, skipped or missed, which you can correct.
- **Home-screen widgets**: the next doses due, or one medicine with the time left until its
  next dose.
- **Courses** that end on a date or after a number of doses.
- **Backup** to a file you keep, and in English or Brazilian Portuguese.

MultiMed needs no account, never connects to the internet itself and sends your data to nobody. If
Android's own backup is on, Android saves a copy of the app's data in your Google account. The
[privacy policy](https://rrgmc.github.io/multimed/privacy.html) has the details.

MultiMed is a reminder, not medical advice. For questions about your medicines, ask your doctor or
pharmacist.

## Install

MultiMed needs Android 12 or later. It is not on the Play Store.

1. On the phone, open the [latest release](https://github.com/rrgmc/multimed/releases/latest) and
   download `multimed-vX.Y.Z.apk`. (The `.aab` file is for Google Play and cannot be installed.)
2. Open the downloaded file. Android asks you to allow your browser (or file manager) to install
   apps: allow it, go back and tap **Install**.
3. To update later, install the newer APK the same way. Your medicines and history are kept.

## First start: let it ring

A medicine reminder that does not ring is worse than none, so give MultiMed what it asks for. Open
**Settings → Permissions** and make sure each item says **Allowed**:

| Permission | Why |
|---|---|
| Notifications | To show the alarm and the heads-up banner. |
| Exact alarms | To ring at the exact minute, not "around" it. |
| Full-screen alarm | To show the alarm over the lock screen. |
| Display over other apps | To open the alarm screen if Android blocks the full-screen alarm (it often does on Android 14 and later for apps installed outside the Play Store). |
| Unrestricted battery | So battery saving does not delay or kill reminders. Android opens a list of apps: choose MultiMed there and allow unrestricted use. |
| Override Do Not Disturb | So reminders ring during Do Not Disturb. |

Tap an item that is not allowed to go to the Android screen that allows it. If something
important is missing, MultiMed also posts a notification telling you what to fix.

## Add your medicines

<img src="docs/screenshots/editor.png" width="240" align="right" alt="The medicine editor">

In the **Medicines** tab, tap **+**. Give the medicine a name, optionally a dose, notes (shown on the
alarm screen) and a color, then add one or more **schedule rules**:

- **Times of day**: fixed times such as 08:00, 16:00 and 00:00.
- **Every few hours**: for example every 4 hours from 07:00, only between 07:00 and 23:00.
- **After each dose**: the next dose is due a set time after you take the last one. When you take
  it you can pick a different interval, or a clock time, for that one dose.

Each rule can apply every day, on chosen weekdays, or every N days.

**Dose type** says what the dose is counted or measured in: pills, capsules, drops, puffs, sachets,
patches, ml, mg, mcg, g or IU. Then tap the **usual dose**, or type it. For a counted type, turn on
**Allow fractions** if the dose can be split: the choices then include ¼, ⅓, ½, ⅔, ¾ and 1½. With
**Free text** you write the dose yourself.

Turn on **Dose varies each time** for a medicine whose amount changes from dose to dose: logging
a dose then asks how much you took, starting at the usual dose (you can leave it empty), and History
shows it.

With times of day or every few hours, **Follow the time I take it** makes the schedule follow
you: take the 08:00 dose at 10:00 and the next one is due at 10:00 too. A dose taken a few minutes
late (up to 30) does not move it, and taking one near the usual time brings it back. The **Next**
tab shows the usual time ("usual 08:00") next to a moved one.

Under **Course** you can set a
start date, an end date or a total number of doses; when the course ends the medicine stops
reminding you (you can turn it back on). **Memo** holds longer text for your records, such as who
prescribed it or when to refill; it shows only in the editor.

To pause a medicine without deleting it, open it and turn off **Active** (or choose
**Deactivate** in its ⋮ menu): it stops reminding you and leaves the **Next** tab and the widgets,
keeping its history, until you turn it back on.

Leaving the editor with unsaved changes asks before discarding them.

Under **Alerts**, a medicine can have its own heads-up time, alarm sound, keep-ringing setting and
early-dose window instead of the defaults from Settings.

<br clear="right">

## Day to day

### The Next tab

Lists the doses coming up with a countdown ("in 2h 19m"). Overdue doses are on top with **Take**,
**Skip** and **Snooze**. Tap any entry for its details (due time, countdown, last dose, notes)
and what you can do with it: take it now, skip or postpone the next dose (15, 30 or 60 minutes,
or **Postpone to…** any duration or clock time), snooze an overdue one,
**Stop for today** (or **Resume**), **Edit next reminder** for "after each dose" medicines and
**Edit medicine**. **Take now** there logs a dose early. A medicine with no dose scheduled (an
"after each dose" one not started yet) is listed too: tap it and **Start** to log its first dose.

You can log a new dose of an "after each dose" medicine while the previous one is still active. Its
entry then lists every active dose: when you took it, when it ends and how long is left. The
reminder counts only from the latest dose, so nothing rings when an earlier one ends.

### When it rings

<img src="docs/screenshots/take.png" width="240" align="right" alt="Logging a dose of a medicine taken every 6 hours">

The alarm screen lists every dose due at that moment (doses due within a few minutes of each other
ring together), with the medicine's notes. For each one:

- **Take** logs it. For an "after each dose" medicine you then choose when the next one is due:
  the usual interval, a recent one, ±15 minutes or an exact clock time. You can also say you took
  it earlier than now. **Log and stop for today** is for a medicine you take once a day: the next
  dose only marks when the effect ends, and nothing rings until you log another dose. To take none,
  **Stop for today without a dose** logs nothing and stops the medicine for today.
- **Skip** records it as skipped.
- **Snooze** rings again in 5, 15 or 30 minutes.
- **Stop for today** silences the medicine until tomorrow (or, for "after each dose", until you
  log the next dose).

By default the alarm keeps ringing until you answer. With **Keep ringing** off, it rings for a
minute and starts again a few minutes later, until you answer. A dose you never answer is recorded as **missed** when the next one comes due, so doses
never pile up.

Taking a dose up to two hours early (adjustable) counts as that scheduled dose, which then does
not ring. A medicine that follows the time taken counts any dose closer to the next scheduled one
than to the last as that next dose.

<br clear="right">

### Heads-up banner

Ten minutes before a dose (adjustable, or off), a silent notification appears on the lock screen
with a countdown, **Take** and **Hide**.

### History

<img src="docs/screenshots/history.png" width="240" align="right" alt="The History tab">

Every dose by day, newest first: taken (with the time you took it), skipped, missed or extra (taken
outside the schedule of a medicine with set times; an "after each dose" medicine's doses are never
extra), and how long since the previous dose of the same medicine. Filter by medicine at the top.

Tap an entry to fix it: change the time or the dose taken, mark it taken, skipped or missed, or
delete it (with Undo). **Add past dose** records one you forgot to log. Reminders follow the corrected history.

<br clear="right">

### Widget

<img src="docs/screenshots/widget.png" width="320" alt="The home-screen widget">

Long-press the home screen, choose **Widgets** and add **MultiMed**. It shows the next doses with
a countdown to the first; tap it to open the app, or tap an overdue dose to log it. To keep a
medicine off the widget, untick **Show in widget** in its editor; Home still lists it.

The second MultiMed widget, **One medicine**, follows a single medicine, chosen when you add it
(long-press it and tap the pencil to pick another). It suits a medicine whose next dose you choose as you take one:
before the first dose it says **Not started** and a tap logs it; then it shows the time left, a
bar filling up until the next dose, and when you took the last one. For a fixed schedule it shows
the next dose. It shows more as you make it bigger: one cell has the name and the time left, a
row adds the time of the next dose, two rows add the last dose and the bar, and a taller one the
course (*3 of 10 doses*) and a **Take now** button. When doses overlap, from two rows up it shows when
each one ends in place of the last dose. Tapping it logs the dose when one is due.

## Settings

<img src="docs/screenshots/settings.png" width="240" align="right" alt="The alarm settings">

- **Alarms**: how often to repeat while ignored, keep ringing until answered, alarm sound,
  vibrate, **Make sure it is audible** (raises the alarm volume while ringing, then restores it),
  heads-up time, early-dose window and how close together doses ring as one alarm.
- **Permissions**: see [First start](#first-start-let-it-ring).
- **Backup**: **Export backup** saves your medicines, history and settings to a file;
  **Import backup** replaces everything in the app with a backup file. If Android's own phone
  backup is on, it also copies medicines, history and settings to your Google account, and restores
  them on a new phone. To stop that, turn off backup in Android's settings. Moving directly from your
  old phone to a new one copies them too.
- **Language**: English, Brazilian Portuguese, or the phone's language.
- **About**: the privacy policy and the licenses of the libraries in the app.

<br clear="right">

## If a reminder does not ring

- Check that every item in **Settings → Permissions** says **Allowed**.
- Some phones (Xiaomi, Huawei, Samsung and others) have their own battery or "auto-start"
  restrictions on top of Android's: allow MultiMed to run in the background there too.
- Make sure the alarm volume is up, or turn on **Make sure it is audible**.
- Force-stopping the app cancels its alarms until you open it again.

## Building from source

See [BUILDING.md](BUILDING.md).

## License

[MIT](LICENSE)

## Author

Rangel Reale <realerangel@gmail.com>
