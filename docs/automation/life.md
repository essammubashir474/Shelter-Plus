# Life helpers: automation commands

Commands of the **Life helpers** page (feature group **FeatLife**, `plus/FeatLife.java`; formerly "Second phone life"): contacts for work apps, busy
times, Quick Share, bank and UPI apps, driver set-up, games, the small-team kit, opens per day,
"Ask for more time", personal-app limits and bedtime, and the assisted space. They work like every
other command of the automation API (see [../AUTOMATION.md](../AUTOMATION.md)): send the activity
intent `net.typeblog.shelter.api.COMMAND` with the extra `command`, and read the broadcast
`net.typeblog.shelter.api.RESULT`. Every result has `ok` (and `error` when `ok` is false).

**Access** column:

- **normal**: needs "Let other apps control Shelter".
- **delete or expose data**: also needs "Allow commands that can delete or expose data".
- **app lock**: wakes (unfreezes, unpauses) apps, so Shelter asks for the fingerprint or screen
  lock first when "Lock work apps opened through Shelter" is on.
- **main side**: answered by the Shelter of the personal profile (names start with `main.`).

Lists can be sent as a JSON array inside the `args` extra (`--es args '{"keys":["a","b"]}'`) or,
for arguments ending in `packages`, as one text with commas. JSON data (`contacts`, `blocks`,
`kit`) is sent as one text extra.

Text arguments: `contacts`, `blocks`, `kit`, `keys` and `number` always stay text; Shelter never
turns them into numbers or true/false. `groups` is not one of them (another command reads it as a
switch), so a single label id sent as text may arrive as a number: this group takes it as the id
all the same.

All adb examples start with:

    adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity

shortened below to `am start ...`.

---

## Contacts for work apps (contact bridge)

Personal contacts you pick are copied into a plain address book inside the work profile, so a
second WhatsApp shows names without seeing your whole address book. Shelter only ever changes or
removes the copies it made itself.

With "Keep them up to date" on (Life helpers page), Shelter copies the chosen contacts again
when its main screen or that page opens and the last copy is older than 12 hours. This also
applies to busy times. A background job in the work profile writes the copy, as for
`main.contactsSync`.

### main.contactsChoice

Reads, or replaces, which personal contacts are copied.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `keys` | list of text | no | Lookup keys of the people to copy (replaces the list) |
| `groups` | list of text | no | Ids of contact labels (groups) whose members are copied (replaces the list) |

Returns: `keys` (list), `groups` (list), `last` (ms, when they were last sent), `canRead` (Shelter
may read contacts). Access: main side. Reading (no `keys`, no `groups`) is normal. With `keys` or
`groups` it is delete or expose data: choosing more people hands them to every work app that may
read contacts, and any change counts, also one that chooses fewer.

    am start ... --es command main.contactsChoice

### main.contactsSync

Reads the chosen contacts in the personal profile and hands them to the work profile, where a
background job writes them (the answer does not wait for the writing). Run it once a day to keep
the copies up to date. Needs the contacts permission, given once on the Life helpers page.
It only ever copies the people and labels chosen on the page (or with `main.contactsChoice`).

No arguments. Returns: `count` (contacts sent), `queued` (true). `ok` means the copy was handed
over; `plus.contactsInfo` tells when it was written (`last`), whether it is still running
(`pending`) and what went wrong if it failed (`lastError`). Access: main side, normal.

    am start ... --es command main.contactsSync

### plus.contactsWrite

Writes contacts into the work profile's address book. Used by `main.contactsSync` and by Shelter's
own page.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `contacts` | text (JSON array) | yes | `[{"key":"k1","name":"Ana","phones":[["+15550100",2,""]],"emails":[["a@example.com",1,""]],"org":"Shop"}]`; phone and e-mail types are Android's (2 = mobile) |
| `replace` | boolean | no (true) | Remove the copies of anyone not in the list |
| `background` | boolean | no (false) | Answer at once; a background job writes afterwards |

Returns: `added`, `updated`, `removed`, `count`; with `background`, only `queued` (true).
Access: delete or expose data (it can delete every copy or change what a copy says).

    am start ... --es command plus.contactsWrite --es contacts '[{"key":"test1","name":"Test Person","phones":[["+15550100",2,""]]}]' --ez replace false

### plus.contactsInfo

No arguments. Returns: `count` (copies in the work profile), `last` (ms, last time a copy was
written), `pending` (a background copy is waiting or running), `lastError` (empty if the last
background copy went fine). Access: normal.

    am start ... --es command plus.contactsInfo

### plus.contactsClear

Deletes every copy Shelter made in the work profile. Personal contacts are not touched.
No arguments. Returns: `removed`. Access: delete or expose data.

    am start ... --es command plus.contactsClear

---

## Busy times for work calendars

Start and end times of personal calendar events are copied into a calendar of Shelter's own
inside the work profile ("Personal (busy)", events titled "Busy"). Titles, places and people never
cross. The calendar stays on the phone.

### main.busySync

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `days` | number | no (page setting, 14) | How many days ahead, 1 to 60 |
| `allDay` | boolean | no (page setting, false) | Include all-day events |

Returns: `count` (busy blocks sent), `queued` (true; a background job writes them, and
`plus.busyInfo` tells how it went). Access: main side, normal.

    am start ... --es command main.busySync --ei days 14

### plus.busyWrite

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `blocks` | text (JSON array) | yes | `[[startMs, endMs], ...]`, at most 1000; replaces every block written before |
| `background` | boolean | no (false) | Answer at once; a background job writes afterwards |

Returns: `count`; with `background`, only `queued` (true). Access: delete or expose data (it
replaces every busy block, an empty list removes them all).

    am start ... --es command plus.busyWrite --es blocks '[[1767254400000,1767258000000]]'

### plus.busyInfo

No arguments. Returns: `on` (the calendar exists), `count` (busy blocks), `last` (ms), `pending`
(a background copy is waiting or running), `lastError` (empty if the last background copy went
fine). Access: normal.

    am start ... --es command plus.busyInfo

### plus.busyClear

Removes Shelter's busy calendar from the work profile. No arguments. Access: delete or expose data.

    am start ... --es command plus.busyClear

---

## Quick Share from work apps

### plus.quickShare

Shows or hides "Quick Share (via personal)" in the share menu of work apps. Without `on` it only
reports. The share entry always asks before it copies anything, and it only passes on files the
sharing app handed over itself (never file paths, Shelter's own files, or contacts and calendars
that only Shelter's own permissions open).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | Show (true) or hide (false) the share entry |

Returns: `on`, `target` (the Quick Share package found on this phone, empty if none). Refused with
*on must be true or false* for any other value of `on`. Access: reading (no `on`) and hiding
(`on` false) are normal; showing it (`on` true) is delete or expose data, because it opens a way
for work files into the personal profile.

    am start ... --es command plus.quickShare --ez on true

---

## Bank and UPI apps that check the SIM

### plus.simCheck

Lists the work apps that ask to send SMS, and known UPI, wallet and bank apps that bind the account
to the SIM by SMS. No arguments.

Returns: `packages`, `labels` (lists), `known`, `requestsSms`, `smsAllowed`, `phoneAllowed`
(true/false per app, same order), `smsBlocked` (Android does not let this work profile send SMS),
`telephony`. Access: normal.

    am start ... --es command plus.simCheck

### plus.simAllowSms

Gives one work app the SMS and phone-state permissions it asks for (only those). Android may still
refuse some.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app |

Returns: `allowed`, `refused` (lists of permission names). Access: delete or expose data.

    am start ... --es command plus.simAllowSms --es package com.phonepe.app

---

## Driver set-up

### plus.driverCheck

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app |

Returns: `label`, `frozen`, `paused`, `autoFreeze` (Shelter's automation may freeze it), `limited`
(has a daily limit), `internetOnlyOpen`, `location`, `wantsBackgroundLocation`,
`backgroundLocation`, `wantsNotifications` (the app asks for notifications; always true before
Android 13), `notifications` (allowed; also true when `wantsNotifications` is false, because
there is nothing to allow), `batteryUnrestricted`. Access: normal.

    am start ... --es command plus.driverCheck --es package com.ubercab.driver

### plus.driverSetup

Does what the profile owner can for a driver app: unfreezes and unpauses it, sets "never freeze
automatically", lifts Shelter's daily limits on it, gives it background internet and allows its
notifications (if it asks for them). Location "all the time" stays the user's to switch on. The battery exemption needs
Shizuku: `main.driverBattery` (Shelter's page does both when Shizuku is running).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app |

Returns: the same keys as `plus.driverCheck`, after the changes. Access: delete or expose data
(it lifts the "internet only while open" block and the limits, and grants a permission), and app
lock.

    am start ... --es command plus.driverSetup --es package com.ubercab.driver

### main.driverBattery

Takes a work app off battery optimisation ("Unrestricted"), or puts it back, through Shizuku.
Android keeps one list for both profiles, so this reaches the work copy of the app (and a personal
copy of the same app, if there is one). Shizuku must be running and must allow Shelter.

- Only for apps installed in the work profile (on Android 7, also not frozen). Any other app is
  refused.
- `on=false` only takes away an exemption Shelter gave itself (with this command, or on Shelter's
  driver page). An exemption the user chose in Settings stays: it may be meant for the personal
  copy of the app. If App care also keeps the app unrestricted, use `main.background` with
  `mode=default` instead.
- An app that is exempt already is left as it is (`on=true` then changes nothing, and the
  exemption does not become Shelter's).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app |
| `on` | boolean | no (true) | true: no battery optimisation; false: optimised again |

The answer comes once Shizuku has done it (a few seconds at most). Returns: `batteryUnrestricted`
(the app is off battery optimisation now). Refused when the app is not in the work profile, when
`on=false` would take away an exemption Shelter did not give, when Shizuku is not ready, or with
what Shizuku said if it failed. Access: main side, delete or expose data (it changes a list for the
whole phone without the dialog Android would show, and taking an exemption away can stop an app
working in the background).

    am start ... --es command main.driverBattery --es package com.ubercab.driver

---

## Games in both spaces

### plus.games

Lists the games in the work profile. No arguments. Returns: `packages`, `labels`. Access: normal.

    am start ... --es command plus.games

---

## Small-team set-up kit

A kit is a small JSON text:

    {"kind":"shelter-team-kit","version":1,"name":"Corner Shop",
     "apps":["com.whatsapp.w4b"],"policies":["block_screenshots","block_clipboard_out"]}

`policies` may only name `block_screenshots`, `block_clipboard_out`, `block_unknown_sources`,
`block_printing` and `hide_lockscreen_notifications`; a kit can only switch restrictions on.

### plus.kitApply

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `kit` | text (JSON object) | yes | The kit |

Switches the kit's restrictions on and remembers the kit (it replaces a kit in use). Installing
the apps is left to the user (Shelter's page copies them from the personal profile or opens their
store page). Apps of the kit that are in the work profile already are the user's own: leaving the
job keeps them.
Returns: the keys of `plus.kitInfo`, and `warning` if a restriction could not be set. Access:
delete or expose data (the kit names the apps that `plus.kitLeave` removes with their data).

    am start ... --es command plus.kitApply --es kit '{"kind":"shelter-team-kit","version":1,"name":"Shop","apps":["com.whatsapp.w4b"],"policies":["block_screenshots"]}'

### plus.kitInfo

No arguments. Returns: `active`, `name`, `apps` (list), `missing` (not installed in the work
profile yet), `remove` (what leaving would remove), `kept` (installed before the kit, kept when
leaving), `policies` (list). Access: normal.

    am start ... --es command plus.kitInfo

### plus.kitLeave

Leaving the job: removes the apps that came with the kit from the work profile (their data goes
with them; if Android wants a confirmation, the app is emptied and frozen and a notification
asks), and lifts only the restrictions the kit switched on (not those the assisted space also
wants). No arguments. Returns: `count` (apps being removed), `kept` (apps of the kit that were
there before it and stay). Access: delete or expose data.

    am start ... --es command plus.kitLeave

---

## Opens per day and "Ask for more time" (work apps)

The result of `plus.focus` also carries `openLimits` (package -> opens a day), `opensToday`,
`bonusMinutes` and `bonusOpens` (extra minutes and opens granted for today).

Opens are counted when a limited app comes on screen: while any opens-per-day limit is set, the
work profile's watcher follows which app is on screen. That needs usage access for Shelter in the
work profile; without it no open is counted.

### plus.openLimit

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app |
| `opens` | number | yes | Opens allowed a day, 1 or more (`plus.openLimitRemove` lifts the limit) |

Returns: `ok`. Access: normal.

    am start ... --es command plus.openLimit --es package com.instagram.android --ei opens 5

### plus.openLimitRemove

Lifts the opens-per-day limit of a work app; if the limit had paused it, it is back right away.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app |

Returns: `ok`. Access: app lock.

    am start ... --es command plus.openLimitRemove --es package com.instagram.android

### plus.moreTime

Extra minutes and/or opens for today; an app paused by its limit is back right away.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app |
| `minutes` | number | one of the two | Extra minutes for today (up to 1440) |
| `opens` | number | one of the two | Extra opens for today (up to 100) |

Returns: `unpaused`, `bonusMinutes`, `bonusOpens`. Access: app lock.

    am start ... --es command plus.moreTime --es package com.instagram.android --ei minutes 15

---

## Personal apps: limits and bedtime (needs Shizuku)

Personal apps are paused through Shizuku. Shizuku must be running and must allow Shelter; time is
counted from the personal profile's usage access. Shelter's own alarms (the next look, midnight,
bedtime, giving apps back) wait up to 30 seconds for Shizuku's answer before they let Android stop
Shelter again; if Shizuku does not answer, the next alarm tries again.

### main.personalLimits

No arguments. Returns: `limits` (package -> minutes), `limitedToday` (list), `bedtimeApps` (list),
`bedtimeFrom`, `bedtimeTo` (minute of the day, -1 = off), `bedtimeNow`, `givingBack` (apps Shelter
means to unpause but could not yet, for example while Shizuku was not running; it tries again every
15 minutes), `usageAccess`, `shizuku`, `shizukuAllowed`, `usageToday` (package -> ms). Access: main
side, normal.

    am start ... --es command main.personalLimits

### main.personalLimit

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A personal app (Shelter, Shizuku, Settings, the phone, messages and home screen apps are refused) |
| `minutes` | number | yes | Minutes a day, 1 or more (`main.personalLimitRemove` lifts the limit) |

Returns: `ok`. Access: main side, normal.

    am start ... --es command main.personalLimit --es package com.google.android.youtube --ei minutes 60

### main.personalLimitRemove

Lifts the daily limit of a personal app; if the limit had paused it, it is back right away.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A personal app |

Returns: `ok`. Access: main side, app lock.

    am start ... --es command main.personalLimitRemove --es package com.google.android.youtube

### main.personalBedtime

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | list of text | no (keeps the list) | Personal apps paused at bedtime (Shelter, Shizuku, Settings, the phone, messages and home screen apps are left out; `main.personalLimits` shows the list as kept) |
| `from` | number | yes | Minute of the day bedtime starts; -1 turns bedtime off |
| `to` | number | yes unless `from` is -1 | Minute of the day it ends |

Returns: `ok`, `leftOut` (text list: apps given in `packages` that are never paused and were
left out; empty when none). When every app in `packages` is one that is never paused, nothing is
changed and the answer is `ok=false` with *None of these apps can be paused at bedtime…* and
`leftOut`. Access: main side, app lock (turning bedtime off, or changing its apps or times while
it holds apps, gives them back right away).

    am start ... --es command main.personalBedtime --es packages com.google.android.youtube,com.instagram.android --ei from 1320 --ei to 420

### main.personalMoreTime

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A personal app |
| `minutes` | number | yes | Extra minutes for today |

Returns: `ok`. Access: main side, app lock.

    am start ... --es command main.personalMoreTime --es package com.google.android.youtube --ei minutes 15

### main.personalReleaseAll

Gives back every personal app Shelter paused, ends today's limits and the rest of tonight's
bedtime. No arguments. Returns: `count`. Access: main side, app lock.

    am start ... --es command main.personalReleaseAll

### main.personalCheck

Looks at the time used right now and pauses what reached its limit. No arguments. Returns the keys
of `main.personalLimits`. Access: main side, normal.

    am start ... --es command main.personalCheck

---

## Assisted space for older relatives

The assisted space blocks apps from unknown sources and screenshots or screen sharing of work apps.
Installing and updating from the Play Store stays allowed, because Android's "no installing" also
stops every update, and banking apps that cannot update stop working.

Set up from the Life helpers page, it also switches on big icons and simple view on Shelter's own
screens (those that were off). Turning it off on the Life helpers page switches those two back off;
ones that were already on before the set-up stay on. After `plus.assistedOff` this happens the next
time the Life helpers page is opened. `plus.assistedOn` and `plus.assistedOff` themselves do not change Shelter's look.

### plus.assisted

No arguments. Returns: `on` (the assisted space is set up), `missing` (its restrictions that are
off right now, for example switched off on the Lock and security page; `plus.assistedOn` switches them on
again). Access: normal.

    am start ... --es command plus.assisted

### plus.assistedOn

Switches the two restrictions on in the work profile. No arguments. Returns: `on`, `missing`.
Access: normal.

    am start ... --es command plus.assistedOn

### plus.assistedOff

Lifts the restrictions the assisted space switched on itself. A restriction that was on before
(the user's) stays on, and so does one the team kit asks for (it is lifted when the job is left).
No arguments. Returns: `on`, `missing`. Access: delete or expose data.

    am start ... --es command plus.assistedOff

### main.helperShortcut

Asks the home screen to add a "Call <name>" button that opens the phone app with the number typed
in (the person still presses call).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `name` | text | no ("my helper") | Who is called |
| `number` | text | yes | The phone number, sent as text |

Send `number` as text: a text extra (`--es number 07700900123`) or a JSON string in `args`
(`{"number":"07700900123"}`) stays exactly as sent, leading 0 included. Sent as a number (`--ei`,
`--el`, or any JSON number such as `{"number":7700900123}`) it may have lost a leading 0, so it is
refused rather than put on a button that calls the wrong person.

Returns: `ok`. Access: main side, normal.

    am start ... --es command main.helperShortcut --es name Sara --es number +15550100

---

## Events

Sent as the broadcast `net.typeblog.shelter.api.EVENT` (work-profile events need "Sync Work
Screenshots" on, like every work event):

| Event | From | Extras |
|---|---|---|
| `limit_reached` | work | `package`, `label`, `kind` (`minutes` or `opens`) |
| `more_time` | work | `package`, `minutes`, `opens` |
| `personal_limit_reached` | personal | `package`, `label` |
