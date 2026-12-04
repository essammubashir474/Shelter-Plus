# Notifications and calls (feature group FeatNotify)

Commands of the Notifications page that came with ideas 31-37 of list 3: replies from the watch and the car, who may break through, the notification digest, the after-hours answer, the incoming call check, a work sound and work media controls. The older notification commands (`plus.notifications`, `plus.notificationsSet`, `plus.mute`, `plus.notificationsClear`, `plus.notificationCounts`) are in [AUTOMATION.md](../AUTOMATION.md#notifications).

How to send a command, read the answer and receive events is explained in [AUTOMATION.md](../AUTOMATION.md). Every answer has `ok` (boolean) and, when it failed, `error` (text).

**Access** means:

- **normal**: allowed while "Let other apps control Shelter" is on.
- **delete/expose**: also needs "Allow commands that can delete or expose data".
- **app lock**: may unfreeze or resume a work app, so it asks for Shelter's app lock first when that lock is set for opening work apps.
- **main side**: answered by Shelter in the personal profile.

What needs what:

- Everything except the call check and the work sound needs **notification access for Shelter inside the work profile** (Notifications page, "Give Shelter notification access in the work profile").
- Replies from the watch, the media controls and all events also need the **link** between the profiles (Settings, "Sync Work Screenshots").
- The digest needs **Android 8** or later.

## Commands at a glance

| Command | What it does | Access |
|---|---|---|
| `plus.notifyStatus` | All settings of this group and what the digest holds | normal |
| `plus.watchReplies` | Reply button on the copies for watches and Android Auto | normal |
| `plus.breakThrough` | Read or set the break-through list | normal |
| `plus.digest` | Switch and set up the notification digest | normal |
| `plus.digestApp` | Add or remove one app from the digest | normal |
| `plus.away` | Switch and set up the after-hours answer | normal |
| `plus.awayApp` | Add or remove one app from the after-hours answer | normal |
| `plus.workHours` | Set the work hours | normal |
| `plus.awayLog` | The last chats that were answered | delete/expose |
| `plus.callCheck` | Check why a work app's calls may not ring | normal |
| `plus.callFix` | Fix one problem the call check found (work side) | delete/expose, app lock |
| `main.callFix` | Fix background or overlay through Shizuku (personal side) | delete/expose, main side |
| `plus.workSound` | The work profile's notification sound and ringtone | normal |
| `plus.workSounds` | The sounds on offer | normal |
| `plus.setWorkSound` | Set the work notification sound or ringtone | normal |
| `plus.playWorkSound` | Play a sound for 4 seconds | normal |
| `plus.workMedia` | Show work media in the personal profile's players | normal |

---

## Status

### `plus.notifyStatus`

Everything this group's part of the Notifications page shows.

**Arguments:** none.

**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `access` | boolean | Shelter has notification access in the work profile. |
| `link` | boolean | The link to the personal side is up right now. |
| `relay` | boolean | Work notifications are shown in the personal profile. |
| `watchReplies` | boolean | The copies get a Reply button. |
| `words` | text list | The break-through list. |
| `digestSupported` | boolean | Android 8 or later. |
| `digestOn` | boolean | The digest is on. |
| `digestAll` | boolean | All work apps are in the digest. |
| `digestApps` | text list | The apps in the digest (when not all). |
| `digestTimes` | text list | Delivery times, `HH:MM`, sorted. |
| `digestMinutes` | number list | The same as minutes of the day. |
| `digestNext` | long number | The next delivery time (time in milliseconds). |
| `digestHeld` | whole number | How many notifications wait right now. |
| `digestHeldApps` | object | App name → how many of its notifications wait. |
| `awayOn` | boolean | The after-hours answer is on. |
| `awayText` | text | The answer. |
| `awayWhen` | text | `hours` (outside work hours) or `always` (away). |
| `awayGroups` | boolean | Group chats are answered too. |
| `awayAll` | boolean | All work apps answer. |
| `awayApps` | text list | The apps that answer (when not all). |
| `workDays` | whole number | Work days: 1 = Monday, 2 = Tuesday, 4, 8, 16, 32, 64 = Sunday, added up (31 = Monday to Friday). |
| `workFrom`, `workTo` | text | Work hours, `HH:MM`. `workTo` before `workFrom` means a night shift. |
| `inWorkHours` | boolean | Now is within work hours. |
| `awayToday` | whole number | Answers sent today. |
| `media` | boolean | Work media controls are on. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.notifyStatus
```

---

## Replies from the watch and the car

### `plus.watchReplies`

Copies of work chats in the personal profile (see `plus.notificationsSet key=relay`) get a **Reply** and a **Mark as read** button and are shown as conversations, so smartwatches and Android Auto can read them out and answer. The answer is sent by the work app's own Reply button. Only notifications that have a Reply button get one. Needs the relay and the link.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** the same keys as `plus.notifyStatus`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.watchReplies --ez on true
```

Android Auto only shows messages of apps installed from the Play Store, unless "Unknown sources" is switched on in Android Auto's developer settings.

---

## Who may break through

### `plus.breakThrough`

Names and words that let a notification through while its app is muted (`plus.mute`) or waits for the digest. A notification matches when the name or word appears as a whole word (any case) in its title, text, chat name, sub-text or the senders and texts of its messages.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `words` | text or text list | no | The new list, separated by commas, semicolons or new lines. Replaces the old list; an empty text clears it. Without it the list is only read. At most 100 entries of up to 60 characters. |

**Returns:** `words` (text list). **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.breakThrough --es words "Anna,urgent"
```

---

## Notification digest

Notifications of the chosen work apps are snoozed by Android (kept untouched, with their buttons) until the next delivery time; then they all come back and Shelter adds one quiet summary in the work profile. Calls, alarms, reminders, events, navigation, progress and ongoing notifications never wait, nor does anything that matches the break-through list. A notification that is already waiting comes back at the delivery time that was set when it arrived, even if the times change or the digest is switched off.

### `plus.digest`

Every argument is optional; the ones given are changed.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | Switch the digest on or off. Error on Android 7. |
| `all` | boolean | no | All work apps (true) or only `packages` (false). |
| `packages` | text list | no | The apps, comma-separated. Replaces the list. |
| `times` | text list | no | Delivery times, e.g. `12:00,17:00` (1 to 6 times). A plain number is a full hour (`9`). |

**Returns:** the same keys as `plus.notifyStatus`. Errors: *Not a time of day*, *At most 6 delivery times*, *The digest needs Android 8 or later*. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.digest --ez on true --es packages com.slack,com.microsoft.teams --es times "12:00,17:00"
```

### `plus.digestApp`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `on` | boolean | yes | Add (true) or remove (false). |

**Returns:** the same keys as `plus.notifyStatus`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.digestApp --es package com.slack --ez on true
```

---

## After-hours answer

Outside work hours (or all the time, while away), a chat message in a chosen work app is answered once with your text through the app's own Reply button. Each chat gets the answer at most once every 12 hours. Group chats are skipped unless allowed. Only apps whose notifications have a Reply button can answer. Nothing is sent during work hours (when `when` is `hours`).

### `plus.away`

Every argument is optional; the ones given are changed.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | Switch the answer on or off. |
| `text` | text | no | The answer (up to 500 characters). An empty text means the default answer. |
| `when` | text | no | `hours`: outside work hours. `always`: at any time (away). |
| `groups` | boolean | no | Answer group chats too. |
| `all` | boolean | no | All work apps (true) or only `packages`. |
| `packages` | text list | no | The apps, comma-separated. Replaces the list. |

**Returns:** the same keys as `plus.notifyStatus`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.away --ez on true --es when always --es text "On holiday until Monday" --es packages com.whatsapp
```

### `plus.awayApp`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `on` | boolean | yes | Add (true) or remove (false). |

**Returns:** the same keys as `plus.notifyStatus`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.awayApp --es package org.telegram.messenger --ez on true
```

### `plus.workHours`

Every argument is optional.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `days` | whole number or text | no | 1 = Monday ... 64 = Sunday, added up (31 = Monday to Friday), or names like `mon,tue,wed,thu,fri`. |
| `from` | text or whole number | no | Start, `09:00` (a plain number is a full hour). |
| `to` | text or whole number | no | End, `17:00`. Earlier than `from` means the hours run past midnight. |

**Returns:** the same keys as `plus.notifyStatus`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.workHours --es days mon,tue,wed,thu,fri --es from 08:30 --es to 17:30
```

### `plus.awayLog`

The last 30 answers sent.

**Arguments:** none.
**Returns:** `items` (text: a JSON array, newest first, each `{"l": app name, "c": chat name, "w": time}`).
**Access:** delete/expose (names of chats).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.awayLog
```

---

## Incoming call check

### `plus.callCheck`

Looks at a messenger or calling app in the work profile for what stops its calls from ringing or from showing a call screen. Only reads.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** `package`, `label` (text), `problems` (whole number: checks that answered `bad`), and four text lists of the same length:

- `checks`: what was checked: `frozen`, `paused`, `muted` (by Shelter), `digest`, `notifications` (Android 13 permission), `full_screen` (Android 14 "full-screen notifications"), `call_channel` (how its last call notification arrived), `background` (background restricted), `battery` (battery optimisation), `overlay` (display over other apps), `ringer`, `dnd` (Do Not Disturb), `maker` (the phone maker's own battery rules).
- `states`: `ok`, `warn`, `bad` or `info`.
- `fixes`: what fixes it, or empty: `unfreeze`, `unpause`, `unmute`, `notifications` (all four: `plus.callFix`), `background`, `overlay` (both: `main.callFix`), `open_notifications`, `open_battery`, `open_sound`, `open_dnd`, `guide` (screens the Notifications page opens).
- `details`: extra facts: for `call_channel` `channel name|importance|time` or `never`; for `full_screen` `not_asked` when the app does not ask for it; for `ringer` `vibrate` or `silent`; for `maker` the maker's name.

Shelter learns how calls arrive by watching the app's call notifications, so `call_channel` says `never` until a call came in while Shelter had notification access.

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.callCheck --es package ru.oneme.app
```

### `plus.callFix`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `fix` | text | yes | `unfreeze`, `unpause`, `unmute` (remove from Shelter's muted apps) or `notifications` (allow notifications; the user can still change it later). |

**Returns:** nothing extra. **Access:** delete/expose (grants a permission), app lock (wakes the app).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.callFix --es package ru.oneme.app --es fix notifications
```

### `main.callFix`

Lifts "background restricted" or allows "display over other apps" for a work app, through Shizuku (`appops set`). Shizuku must be running and already allowed for Shelter. Runs in the background; check again with `plus.callCheck`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |
| `fix` | text | yes | `background` or `overlay`. |

**Returns:** `started` (boolean). Error when Shizuku is not ready. **Access:** delete/expose, main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.callFix --es package ru.oneme.app --es fix background
```

---

## A work sound

The work profile can have its own notification sound and ringtone. Changing them needs **"Modify system settings" for the Shelter of the work profile** (Notifications page, "Work notification sound", which opens the right screen). Setting a sound ends "Use personal profile sounds" for the work profile; the other sounds keep sounding as before.

### `plus.workSound`

**Arguments:** none.
**Returns:** `canWrite` (boolean: Shelter may change them), `notification`, `ringtone` (text: the sound's address, empty = silent), `notificationTitle`, `ringtoneTitle` (text: their names), `followsPersonal` (boolean, only on phones that tell: the work profile still uses the personal sounds).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.workSound
```

### `plus.workSounds`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `type` | text | yes | `notification` or `ringtone`. |

**Returns:** `titles`, `uris` (text lists of the same length). **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.workSounds --es type notification
```

### `plus.setWorkSound`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `type` | text | yes | `notification` or `ringtone`. |
| `uri` | text | yes | A sound address from `plus.workSounds`; empty = silent. |

**Returns:** `title` (text). Error when "Modify system settings" is missing. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.setWorkSound --es type notification --es uri "content://media/internal/audio/media/42"
```

### `plus.playWorkSound`

Plays a sound for 4 seconds in the work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `uri` | text | no | The sound. Without it, the current sound of `type`. |
| `type` | text | no | `notification` (default) or `ringtone`. |

**Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.playWorkSound --es type ringtone
```

---

## Work media controls

### `plus.workMedia`

Music, podcasts and videos playing in work apps appear as a media session of the personal profile, so launchers' media widgets and other players there show them, with play, pause, skip and seek. Needs the link.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** the same keys as `plus.notifyStatus`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.workMedia --ez on true
```

---

## Events

All three start in the work profile and need the link.

| `event` | When | Extras |
|---|---|---|
| `notify_digest` | A delivery time came and held notifications came back. | `count` (whole number), `apps` (text: app names, comma-joined) |
| `notify_auto_replied` | The after-hours answer was sent to a chat. | `package` (text), `label` (text: the app's name) |
| `notify_break_through` | A notification of a muted app, or of an app in the digest, came through because of the break-through list. | `package`, `label` |
