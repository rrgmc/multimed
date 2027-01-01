"""Writes invented medicines and their history as a MultiMed backup, for the Google Play screenshots.

Import the file in the app (Settings > Import backup). Times count from <now>, the phone's clock in
seconds since 1970; <time zone> is the phone's, such as America/New_York:
python3 play/demo.py <en-US or pt-BR> <file> <now> <time zone>
"""

import json
import os
import sys
import time

MINUTE, DAY = 60_000, 86_400_000
RED, BLUE, GREEN, ORANGE = 0xFFE53935, 0xFF3F51B5, 0xFF43A047, 0xFFFB8C00

# The names are made up on purpose, so that no picture suggests how to take a real medicine.
TEXTS = {
    "en-US": {
        "capsule": ("Fictacillin", "1 capsule", "After a meal"),
        "drops": ("Examplol drops", "2 drops", ""),
        "tablet": ("Demovit", "1 tablet", "With breakfast"),
        "syrup": ("Sampletol", "10 ml", ""),
    },
    "pt-BR": {
        "capsule": ("Ficticilina", "1 cápsula", "Depois de comer"),
        "drops": ("Exemplol gotas", "2 gotas", ""),
        "tablet": ("Demovit", "1 comprimido", "No café da manhã"),
        "syrup": ("Amostratol", "10 ml", ""),
    },
}


def main(language, file, now, zone):
    os.environ["TZ"] = zone
    time.tzset()
    now = int(now) * 1000
    today = time.localtime(now // 1000)

    def at(days_ago, clock):
        hour, minute = map(int, clock.split(":"))
        day = time.struct_time((today.tm_year, today.tm_mon, today.tm_mday - days_ago, hour, minute, 0, 0, 0, -1))
        return int(time.mktime(day)) * 1000

    def rule(id, kind, days=None, **more):
        every_day = {"kind": "EVERY_DAY", "weekdays": [], "everyNDays": 1}
        return {"id": id, "kind": kind, "times": [], "days": days or every_day, **more}

    weekdays = {"kind": "WEEKDAYS", "weekdays": ["MONDAY", "WEDNESDAY", "FRIDAY"], "everyNDays": 1}
    plan = [
        ("capsule", RED, rule(1, "TIMES_OF_DAY", times=["08:00", "16:00", "23:30"]), {"totalDoses": 21}),
        ("drops", GREEN, rule(2, "TIMES_OF_DAY", times=["07:00", "12:30", "19:00"]), {}),
        ("tablet", ORANGE, rule(3, "TIMES_OF_DAY", days=weekdays, times=["08:00"]), {}),
        ("syrup", BLUE, rule(4, "AFTER_DOSE", intervalMinutes=360), {}),
    ]
    medicines, doses = [], []

    def dose(medicine, status, due=None, taken=None, **more):
        doses.append({
            "id": len(doses) + 1, "medicineId": medicine, "status": status, "dueAt": due, "takenAt": taken,
            "startsSession": False, "shiftMinutes": 0, **more,
        })

    for id, (key, color, schedule, more) in enumerate(plan, 1):
        name, amount, notes = TEXTS[language][key]
        medicines.append({
            "id": id, "name": name, "doseText": amount, "notes": notes, "color": color - (1 << 32), "active": True,
            "activeSince": at(3, "00:00"), "showInWidget": True, "memo": "", "followsDose": False,
            "variableDose": False, "rules": [schedule], **more,
        })
        for days_ago in (3, 2, 1, 0):
            weekday = time.localtime(at(days_ago, "12:00") // 1000).tm_wday
            if schedule["days"]["kind"] == "WEEKDAYS" and weekday not in (0, 2, 4):
                continue
            for n, clock in enumerate(schedule["times"]):
                due = at(days_ago, clock)
                if due >= now:
                    continue
                if (id, days_ago, n) == (2, 1, 1):
                    dose(id, "SKIPPED", due)
                else:
                    dose(id, "TAKEN", due, due + (2 + 3 * (id + days_ago + n) % 11) * MINUTE)
    first, second = at(1, "15:10"), at(0, "09:15")
    dose(4, "TAKEN", None, first, intervalMinutes=360, nextDueAt=first + 360 * MINUTE, startsSession=True)
    dose(4, "TAKEN", None, second, intervalMinutes=360, nextDueAt=second + 360 * MINUTE, startsSession=True)
    # History shows the newest entry first, whatever its medicine.
    doses.sort(key=lambda d: d["takenAt"] or d["dueAt"])
    for id, entry in enumerate(doses, 1):
        entry["id"] = id
    backup = {
        "format": "multimed-backup", "version": 1, "exportedAt": now, "settings": {"alarmSound": None},
        "medicines": medicines, "doses": doses, "recentIntervals": [{"medicineId": 4, "minutes": [360, 480]}],
    }
    with open(file, "w", encoding="utf-8") as out:
        json.dump(backup, out, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    if len(sys.argv) != 5 or sys.argv[1] not in TEXTS:
        sys.exit(__doc__)
    main(*sys.argv[1:])
