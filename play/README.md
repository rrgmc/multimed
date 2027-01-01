# MultiMed on Google Play

What the owner needs to create the app in Play Console: the listing's texts and pictures, and the answers for its forms.
Google's rules are as read on 2027-01-01; read the linked pages again before a submission. The draft in Play Console was
filled in on the same day, without a bundle; the answers below say what its forms asked.

## Before the submission

- **The account may be refused.** Google asks for an
  [organization account](https://support.google.com/googleplay/android-developer/answer/13634885) for "health apps, such as
  medical apps", and lists medication reminders under
  [Medical](https://support.google.com/googleplay/android-developer/answer/14738291). MultiMed is submitted from a personal
  account. If Google refuses it, the app stays on GitHub only.
- **Testers.** A personal account created after November 13, 2023 must first run a closed test with
  [12 testers for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465).

## The bundle and its key

- Upload `multimed-v<version>.aab` from the GitHub release. The release workflow builds it with the same version and key
  as the APK, and fails if the certificates differ. Version 1.4.0 and older have no bundle.
- **Use the existing signing key.** Google Play signs every app with a key that Google keeps. On the app signing page,
  choose to use an existing key, and give Google a copy of the release key the way the page explains. Do this before the
  first public release. If Google makes a new key instead, copies from Google Play and from GitHub cannot update each
  other.
- The version code comes from the version: 1.2.3 is 10203. Google Play takes each code once, and a pre-release such as
  1.2.3-rc.1 has the same code as 1.2.3. Upload only one of them.
- The app never looks for updates, so nothing has to be turned off in a copy from Google Play.

## Listing

The texts are in [`listing/`](listing), one folder per language, each text in a file of its own.

| Field | File | Most characters |
|---|---|---|
| App name | `title.txt` | 30 |
| Short description | `short-description.txt` | 80 |
| Full description | `full-description.txt` | 4,000 |

To check the lengths after a change, from this folder:

```sh
python3 - <<'PY'
import pathlib
limits = {"title": 30, "short-description": 80, "full-description": 4000}
for path in sorted(pathlib.Path("listing").glob("*/*.txt")):
    length = len(path.read_text(encoding="utf-8").strip())
    print(path, length, "OK" if length <= limits[path.stem] else "TOO LONG")
PY
```

The full description must keep its second paragraph. Google's
[health policy](https://support.google.com/googleplay/android-developer/answer/16679511) asks for that disclaimer, and for
the advice to ask a healthcare professional. Make no medical claims, such as better health or never missing a dose.

| Picture | File |
|---|---|
| App icon, 512 × 512 | `icon-512.png`, the same picture as `docs/icon.png` |
| Feature graphic, 1024 × 500 | `feature-graphic.png` |
| Phone screenshots, 1080 × 1920 | `screenshots/en-US/` and `screenshots/pt-BR/` |

`feature-graphic.png` is made from `feature-graphic.svg`. The screenshots show the real app on the Android emulator. Their
medicines are invented: `python3 play/demo.py <language> <file> <now> <time zone>` writes them as a backup that the app can
import.

Suggested category: app, Medical. The listing also needs a contact email address, which Google Play shows to everyone.

## Forms

| Form | Answer | Reason |
|---|---|---|
| Privacy policy | <https://rrgmc.github.io/multimed/privacy.html> | It is in English and Portuguese, and the app links to it in Settings > About. For questions it names the GitHub issues: Google asks for a contact or [a way to ask](https://support.google.com/googleplay/android-developer/answer/10144311). |
| App access | All functions are available without special access. | There are no accounts, and nothing is locked. |
| Ads | No ads. | The app has no advertising code. |
| Advertising ID | Not used. | The manifest does not ask for `AD_ID`. |
| Content rating | Category: all other app types. On drugs: Yes > Medical Drugs > Reference > Often. No to everything else. | The app is about medicines, which people enter themselves; it sells and recommends none. It has no other such content, no purchases, no online content and no contact between users. The result was all ages in Brazil, Everyone in North America, PEGI 3, USK 0 and 3+ elsewhere. |
| Target audience | The groups 13-15, 16-17, and 18 and over. | See [below](#target-audience). |
| Data safety | No data collected, no data shared. | See [below](#data-safety). |
| Health apps | Medication and Treatment Management. Not a regulated medical device. | See [below](#health-apps). |
| Exact alarms (`USE_EXACT_ALARM`), [not seen yet](#forms-not-seen-yet) | The app is an alarm app: its core function is to ring at the time of each dose. | `AlarmScheduler` sets the dose alarm and the banner before it. Google allows the permission for [alarm apps](https://support.google.com/googleplay/android-developer/answer/16558241). |
| Full-screen alarm (`USE_FULL_SCREEN_INTENT`), [not seen yet](#forms-not-seen-yet) | The core function is setting an alarm. | `Notifications.buildAlarm` opens the alarm screen over the lock screen. Nothing else uses it: the banner before a dose does not. |
| Foreground service, [not seen yet](#forms-not-seen-yet) | `systemExempted`, if the form lists it. | See [below](#foreground-service). |
| News, government, financial features | No to all. | The app only reminds people of their medicines. |

Two more permissions have no form on the pages read: `SYSTEM_ALERT_WINDOW` and `ACCESS_NOTIFICATION_POLICY`. Both are
optional, and the person allows them on Android's own settings screen. The reasons are in
[`docs/PLAN.md`](../docs/PLAN.md#sensitive-permissions), for the case that Google asks.

### Forms not seen yet

The draft did not show the forms for exact alarms, the full-screen alarm and the foreground service. They probably come
after the first bundle is uploaded. Their answers here follow Google's pages, not the forms themselves.

### Health apps

- The category is the one Google [describes](https://support.google.com/googleplay/android-developer/answer/14738291) with
  medication reminders. Answering that the app has no health features would be false.
- The form asked for no documents and no organization account. The review may still ask for them.
- It is not declared as a medical device: it only rings at times the person enters. It does not calculate doses, check
  medicines against each other or judge anyone's health.
- The disclaimer is in the full description. The app shows the medical note on the first screen until a medicine is
  added, and always in Settings > About.

### Data safety

Google counts data as [collected](https://support.google.com/googleplay/android-developer/answer/10787469) when the app
sends it off the device. MultiMed cannot: it has no `INTERNET` permission, not even from a library. `ACCESS_NETWORK_STATE`
comes from a library (WorkManager) and only tells whether there is a network.

- The medicines and the history are health information, but they stay in the app's private storage.
- An exported backup goes only where the person saves it, by their own action.
- Android's backup is on (`allowBackup`). It is a function of the phone that the person controls, not a transfer by the
  app to its author. Google's page does not mention it. The privacy policy, the listing and the README say what it
  copies.

### Target audience

The privacy policy says 13 and over. Google
[says](https://support.google.com/googleplay/android-developer/answer/9867159) that the group 13-15 counts as children in
some places, and that an app for children must follow the Families Policy. The form asked nothing more about children for these
groups. If the review does, choose only 16-17 and 18 and over, or only 18 and over, and change the age in both privacy
policies to match.

### Foreground service

`AlarmService` runs only while an alarm rings. Google's
[page on the form](https://support.google.com/googleplay/android-developer/answer/13392821) does not mention the type
`systemExempted`. Android
[allows it](https://developer.android.com/develop/background-work/services/fgs/service-types) to apps that hold
`USE_EXACT_ALARM`. If the form asks:

- **What it does:** plays the alarm sound and vibrates when a dose is due, until the person answers or the ring ends.
- **If Android delays or interrupts it:** the alarm is late or silent, and the person may miss a dose.
- **Use case:** alarm. If the list does not have it, choose "other" and use the text above.

### Demo video

The foreground service form asks for a link to a video, such as an unlisted one on YouTube. One video can also serve if
Google asks about the alarm permissions. Record it with invented medicines:

1. Add a medicine with a time two minutes ahead, and save it.
2. Lock the phone and wait: the alarm rings and its screen opens over the lock screen.
3. Snooze it, and show it ringing again.
4. Tap **Take**: the sound stops, and the dose is in History.

## Licenses

The code, icon and drawings are MIT. The libraries, mostly Apache 2.0, are listed in the app under **Settings > About >
Licenses**; the `oss-licenses` plugin collects them for every release build.
