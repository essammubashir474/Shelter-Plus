# App care: automation commands

The commands of **Plus → Apps → Updates, clean-up and battery** (feature group `FeatAppCare`,
`app/src/main/java/net/typeblog/shelter/plus/FeatAppCare.java`). They work like every other
command in [AUTOMATION.md](../AUTOMATION.md): send the activity intent
`net.typeblog.shelter.api.COMMAND` to `net.typeblog.shelter/.ui.CommandActivity` with the extra
`command`, and read the answer from the broadcast `net.typeblog.shelter.api.RESULT`. Argument
types (text, boolean, whole number, package list, text list, minute of day) are the ones listed
under *Argument types* there.

Commands named `plus.…` run inside the work profile; commands named `main.…` run on the personal
side.

## Commands that need Shizuku

`main.moveIntoProfile`, `main.moveBack`, `main.googleOnlyInProfile`, `main.googleBack`,
`main.background`, `main.standbyBucket`, `main.stopWorkApps`, `main.wakeLocks` and
`main.personalCopy` run through Shizuku, because a profile owner has no say over the personal side
or over another app's battery settings.

* Shizuku must be running, and must have allowed Shelter already (open **App care** in Shelter once
  and allow it when Shizuku asks). If not, the command fails at once with an error.
* The ones that act on work apps (`main.moveIntoProfile`, `main.googleOnlyInProfile`,
  `main.background`, `main.standbyBucket`, `main.stopWorkApps`, `main.wakeLocks`) also need the
  shell to be let into the work profile. For a command that is so only while **Settings › Copy
  apps with Shizuku** is on; otherwise Shizuku reports that it may not access the work profile.
  (Shelter's own page lets the shell in for each action and closes the work profile again
  afterwards. Up to 2.1.1 it stayed open after the first one, so that these commands then worked
  without the setting too.)
* If the command ends before it reaches Shizuku (a check failed: the app is not there, Shelter
  does not switch it off, no work profile, nothing to do), the answer is final: an error, or
  `ok=true` without `pending`. No event follows.
* Otherwise the answer is `ok=true`, `pending=true`, `event=appcare_done`, and the outcome follows
  later as the event **`appcare_done`** (see *Events* below). So wait for the event only after an
  answer with `pending=true`.

---

## Updates for frozen apps

App stores skip frozen (hidden) apps, so frozen apps never get updates. The update window wakes
them at night for a while, then freezes them again. When an app is actually updated is up to the
store.

#### `plus.updateWindow`

The update window's settings and state.

**Arguments:** none.
**Returns:** `on` (boolean), `start` (minute of day), `minutes` (whole number: length),
`wifi`, `charging`, `quiet` (booleans), `skipPackages` (package list), `open` (boolean: open right
now), `until` (time: when it closes, 0 if closed), `awake` (whole number: apps it woke),
`last` (text: `opened`, `closed`, `skipped_wifi`, `skipped_charging`, `nothing_frozen`,
`skipped_restart` (the phone restarted while it waited for Wi-Fi or charging, and the 3 hours
were over) or empty),
`lastAt` (time), `frozenNow` (whole number: frozen apps it would wake), `nextAt` (time of the next
nightly window, 0 if off).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.updateWindow
```

#### `plus.updateWindowSet`

Change the update window. Only the arguments given are changed; the answer is the same as
`plus.updateWindow`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | The nightly window. |
| `start` | minute of day, or text `HH:MM` | no | When it opens (default 03:00). |
| `minutes` | whole number | no | How long it stays open: 15 to 360 (default 120). |
| `wifi` | boolean | no | Only on Wi-Fi or another unmetered network (default true). |
| `charging` | boolean | no | Only while charging (default true). |
| `quiet` | boolean | no | Pause the woken apps while they are awake: they cannot be opened and stay silent (default false). Some stores may not update paused apps. |
| `skipPackages` | package list | no | Apps that are never woken for updates (replaces the list). |

If Wi-Fi or charging is missing when the window should open, Shelter looks again every 15
minutes for 3 hours, then skips that night. If the phone restarts in those 3 hours, Shelter looks
again a minute after the restart.

**Access:** these settings decide when, for how long and which frozen apps are woken, so a change
that can wake apps is behind Shelter's app lock (it asks first when the lock is on): `on` other
than `false`, any `start`, `minutes` or `skipPackages`, and `wifi`, `charging` or `quiet` other
than `true`. Without arguments (a read), and for changes that only make the window stricter
(`on=false`, `wifi=true`, `charging=true`, `quiet=true`), it is normal. Send the switches as `true`
or `false`: any other value (`1`, `yes`) counts as a change that wakes apps.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.updateWindowSet --ez on true --es start 02:30 --ei minutes 180
```

#### `plus.updateWindowOpen`

Open the window now: wake every frozen app (except the skipped ones) for a while.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `minutes` | whole number | no | 5 to 360; default: the length set above. |

**Returns:** `count` (whole number: apps awake), `until` (time). Error *No frozen apps to wake.*
**Access:** wakes apps: behind Shelter's app lock (it asks first when the lock is on).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.updateWindowOpen --ei minutes 60
```

#### `plus.updateWindowClose`

Freeze again what the window woke. An app that is on screen is left awake and frozen 10 minutes
later, unless `force` is true.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `force` | boolean | no | Freeze apps that are in use too. |

**Returns:** `count` (whole number: apps frozen), `stillAwake` (whole number).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.updateWindowClose
```

---

## Clean up the profile

Android copies some of the phone maker's and Google's apps into a new work profile. These
commands hide them there (the same as freezing; nothing is deleted). Apps the profile needs
(settings, installers, permission controllers, keyboards, Play services, the file picker and the
like) are never listed and never hidden.

#### `plus.preinstalled`

The preinstalled apps of the work profile worth a look: the ones with an icon, known extras
without one (Meta's preinstall services, Xiaomi's ad service), and whatever Shelter hid.

**Arguments:** none.
**Returns:** `brand` (text: the phone maker), and lists of the same length: `packages`, `labels`,
`recommended` (boolean list, *json only*: suggested for hiding), `hidden` (boolean list, *json
only*: hidden now), `hiddenByShelter` (boolean list, *json only*). Suggestions come first.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.preinstalled
```

#### `plus.preinstalledHide`

Hide preinstalled apps in the work profile. Only preinstalled (system) apps; apps the profile
needs are refused.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The apps. |

**Returns:** `hidden`, `refused` (package lists).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.preinstalledHide --es packages com.google.android.youtube,com.facebook.services
```

#### `plus.preinstalledShow`

Show hidden preinstalled apps again.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no* | The apps. |
| `all` | boolean | no* | Everything Shelter hid with `plus.preinstalledHide`. |

\* One of the two.

**Returns:** `shown`, `refused` (package lists).
**Access:** wakes apps: behind Shelter's app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.preinstalledShow --ez all true
```

---

## Preinstalled apps on the personal side (Shizuku)

#### `main.personalPreinstalled`

Preinstalled apps of the personal side that could run only in the work profile: system apps with
an icon, plus apps people often want out (MAX, RuStore, Facebook and its services, and others).
Calls, messages, keyboards, launchers and the like are never listed, nor are emergency alerts and
the SIM toolkit (they only work on the personal side). `main.moveIntoProfile` refuses them too.

**Arguments:** none.
**Returns:** lists of the same length: `packages`, `labels`, `enabled` (boolean list, *json only*:
on, on the personal side), `moved` (boolean list, *json only*: moved by Shelter), `suggested`
(boolean list, *json only*); and `googleOff`
(package list: what `main.googleOnlyInProfile` switched off).
**Access:** main side. It reads every app of the personal side, so it runs on a thread of its own
and the answer can take a moment; the screen does not block taps meanwhile.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.personalPreinstalled
```

#### `main.moveIntoProfile`

Turn a preinstalled app on in the work profile (`pm install-existing`), then switch the personal
one off (`pm disable-user`). Its personal data stays. If it cannot be turned on in the profile,
nothing is switched off.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** `pending=true`; then the event `appcare_done`. Errors at once: Shizuku not running or
not allowed, the app is not on the personal side, Shelter does not switch this app off, no work
profile.
**Access:** main side, Shizuku; needs **Allow commands that can delete or expose data** (it
switches off apps on the personal side).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.moveIntoProfile --es package ru.oneme.app
```

#### `main.moveBack`

Switch a moved app on again on the personal side. The copy in the work profile stays.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** `pending=true`; then the event `appcare_done`.
**Access:** main side, Shizuku.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.moveBack --es package ru.oneme.app
```

#### `main.googleOnlyInProfile`

Google only in the profile: makes sure the Play Store, Play services and the Google services
framework work in the work profile, then switches them off on the personal side, together with
Meta's hidden preinstall services (`com.facebook.appmanager`, `com.facebook.services`,
`com.facebook.system`). If Google cannot be turned on in the profile, nothing is switched off.
On the personal side this stops notifications of many apps, signing in with Google, Google Pay,
Play Store updates and Find My Device.

Before anything goes off, Shelter checks that each of the three is installed, not frozen and
switched on in the work profile. The shell cannot unfreeze apps of the profile, so if one of
them is frozen there, the command fails with an error (in the event) and nothing is switched
off: run `plus.fixSystemApps` with `kind=play` first. Shelter's own page does that by itself.

**Arguments:** none.
**Returns:** `pending=true`; then the event `appcare_done`. Errors at once: Shizuku not running or
not allowed, no work profile, neither Google Play nor Meta's services on the phone.
**Access:** main side, Shizuku; needs **Allow commands that can delete or expose data**.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.googleOnlyInProfile
```

#### `main.googleBack`

Switch on again what `main.googleOnlyInProfile` switched off (and any of the Play Store, Play
services and the services framework that is off on the personal side).

**Arguments:** none.
**Returns:** `pending=true`; then the event `appcare_done`. When nothing is off, `ok=true` at once
without `pending`.
**Access:** main side, Shizuku.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.googleBack
```

---

## Keep alive

#### `plus.keepAlive`

The keep-alive list.

**Arguments:** none.
**Returns:** `packages` (package list), `supported` (boolean: Android 11 or later),
`systemProtection` (boolean: Android holds the list now).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.keepAlive
```

#### `plus.keepAliveSet`

Replace the keep-alive list: work apps that must never be stopped. Android 11 and later refuse
to force-stop them or clear their data and keep them out of the standby buckets
(`setUserControlDisabledPackages`; some Android versions allow this only on company phones, then
`problem` says so). Shelter's own automation never freezes them (their Auto Freeze rule becomes
"never" unless they had a rule of their own; taking them off the list undoes that), and
`main.stopWorkApps` never stops them.

`main.stopWorkApps` runs on the personal side, which keeps its own copy of this list. The copy is
updated at once when the link that **Copy work screenshots** keeps open is there, and otherwise the
next time Shelter's **App care** page is opened. For no battery limits at all, set the apps to
`unrestricted` with `main.background`.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | yes | The whole list; an empty text clears it. |

**Returns:** as `plus.keepAlive`, plus `problem` (text: why Android refused, or empty).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.keepAliveSet --es packages com.example.driver
```

---

## Battery and background (Shizuku)

#### `main.background`

Set a work app's battery setting, as on its battery page in Settings:

* `restricted`: Android's *Restricted* (app-ops `RUN_ANY_IN_BACKGROUND` and `RUN_IN_BACKGROUND` set
  to `ignore`): the app only runs while you use it.
* `default`: *Optimized*, Android's normal setting (both app-ops set to `allow`, Android's own
  default for them). It undoes *Restricted*, whoever set it.
* `unrestricted`: *Unrestricted*, no battery optimization at all: both app-ops set to `allow`, and
  the app is put on Android's battery optimization exemption list (`cmd deviceidle whitelist`).
  Android keeps that list for both profiles together, so a personal copy of the same app becomes
  unrestricted too.

`default` and `restricted` take the app off the exemption list only if Shelter put it there
(`unrestricted`). An exemption chosen in Settings stays, because it may be meant for the personal
copy, and it comes first: an app that is exempt is not held back by `restricted`. Set it to
*Optimized* on its battery page first.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | no* | One app. |
| `packages` | package list | no* | Several apps. |
| `mode` | text | yes | `default`, `restricted` or `unrestricted`. |

\* At least one of the two.

**Returns:** `pending=true`; then the event `appcare_done`. Errors at once: Shizuku not running or
not allowed, no work profile. If only part of `unrestricted` worked (the app-ops but not the
exemption), the app counts as `default` and the event names it.
**Access:** main side, Shizuku. `mode=unrestricted` (or any mode other than `default` and
`restricted`) also needs **Allow commands that can delete or expose data**: it puts the app on the battery exemption list of
the whole phone without the dialog Android would show, and a personal copy of the app gets it too.
`default` and `restricted` are normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.background --es packages com.example.a,com.example.b --es mode restricted
```

#### `main.backgroundList`

What Shelter set with `main.background`, `main.wakeLocks` and `main.standbyBucket` (Android does
not tell other apps an app's current setting).

**Arguments:** none.
**Returns:** `modes` (object, *json only*: `{ "<package>": "restricted" }` or `"unrestricted"`;
apps set back to `default` are not listed),
`wakeLocksOff` (package list),
`buckets` (object, *json only*: `{ "<package>": "rare" }`, the standby group Shelter last set;
Android changes it again as the app is used).
**Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.backgroundList
```

#### `main.standbyBucket`

Put work apps into one of Android's standby groups (`am set-standby-bucket`), which decide how
often an app may run jobs and alarms and use the network in the background. Android moves an app
up again when it is used, and down over time, so this lasts until then. Android 9 or later. Apps on
the keep-alive list (`plus.keepAliveSet`) stay in Android's exempt group, so they are left out: no
group is set or stored for them, and the answer names them in `keptAlive`. When every app asked
for is on that list, the answer comes at once (`ok=true`, no `pending`).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | no* | One app. |
| `packages` | package list | no* | Several apps. |
| `bucket` | text | yes | From the most freedom to the least: `active`, `working_set`, `frequent`, `rare`, `restricted` (Android 11 or later). |

\* At least one of the two.

**Returns:** `pending=true` and `keptAlive` (package list: the apps left out because they are on
the keep-alive list); then the event `appcare_done`. Errors at once: Shizuku not running or not
allowed, unknown `bucket`, Android too old, no work profile.
**Access:** main side, Shizuku.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.standbyBucket --es package com.example.game --es bucket rare
```

#### `main.stopWorkApps`

Stop work apps at once (`am force-stop`, like **Force stop** in Settings). A stopped app stays
stopped until it is opened again: until then it gets no messages and does nothing in the
background. Without `package` or `packages` it stops every work app with an icon that was
installed or cloned into the profile (not the preinstalled ones, Play services or the Play
Store). Frozen apps do not run and are not listed. Apps on the keep-alive list (see
`plus.keepAliveSet`, as the personal side last heard it) and Shelter itself are never stopped.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | no | One app to stop instead of all. |
| `packages` | package list | no | Several apps to stop instead of all. |
| `skipPackages` | package list | no | Apps to leave running as well. |

**Returns:** `packages` (package list: the apps it stops), `count` (whole number). Then, if
`count` is not 0, `pending=true` and the event `appcare_done`. With nothing to stop: `ok=true`,
`count=0`, no event. Errors at once: Shizuku not running or not allowed, no work profile.
**Access:** main side, Shizuku. Normal: stopping wakes nothing and deletes nothing.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.stopWorkApps --es skipPackages com.example.music
```

#### `main.wakeLocks`

Allow or block a work app's wake locks (app-op `WAKE_LOCK`), so it cannot keep the phone awake.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |
| `on` | boolean | yes | `true`: allowed (app-op set to `allow`, Android's default); `false`: blocked. |

**Returns:** `pending=true`; then the event `appcare_done`. Errors at once: Shizuku not running or
not allowed, no work profile.
**Access:** main side, Shizuku.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.wakeLocks --es package com.example.app --ez on false
```

---

## Template for new apps

Every app newly installed into the work profile gets the template's settings at once. While the
template is on, Shelter's watcher keeps Shelter running in the work profile (with its
notification), and Shelter hears of a new app the moment Android installs it, before it is first
opened. Usage access is not needed. If Android stopped Shelter in between, apps installed in the
meantime get the template as soon as Shelter runs again in the work profile (for any reason: a
command, a reboot, an update, or a check every 15 minutes while the phone is in use, which also
starts the watcher again).

The template can also put new apps into one of the app groups of Shelter's main app list
(`appGroup`). Those groups are kept on the personal side, so the apps are handed over through the
link that **Copy work screenshots** keeps open. While there is no link, Shelter keeps the apps in
a waiting list (`appGroupWaiting`) and hands them over once it is open.

#### `plus.template`

**Arguments:** none.
**Returns:** `on` (boolean), `groups` (text list: permission groups refused), `fgNet`,
`quarantine`, `mute` (booleans), `freezeAfter` (whole number: -1 no rule, -2 never freeze,
otherwise minutes after leaving), `appGroup` (text: the app group new apps join, empty for none),
`appGroupWaiting` (whole number: apps waiting for the link to join it), `strictStart` (boolean:
the Untrusted apps page's strict start is on too), `last` (package list: the app it was last applied
to).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.template
```

#### `plus.templateSet`

Change the template. Only the arguments given are changed; the answer is the same as
`plus.template`. Switching it on does not touch the apps already in the profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | Use the template. |
| `groups` | text list, or text with commas | no | Permission groups to refuse: `camera`, `microphone`, `location`, `contacts`, `phone`, `sms`, `nearby`, `sensors`, `activity`, `calendar`, `media`, `notifications`. Empty: none. They stay refused like your own refusals: switching a profile-wide permission off or taking the app off the untrusted list does not give them back. |
| `fgNet` | boolean | no | Internet only while the app is open. |
| `quarantine` | boolean | no | Treat the app as untrusted (see `plus.quarantineSet`). |
| `freezeAfter` | whole number | no | Auto Freeze rule: -1 none, -2 never, or minutes after leaving (0 = at once). |
| `mute` | boolean | no | Put the app on the muted list (as `plus.mute`): its notifications are removed the moment they appear. |
| `appGroup` | text | no | The app group of Shelter's main list that new apps join (at most 60 characters; if no group has that name yet, it is made when the first app arrives). Empty: none. Always text, even when it looks like a number. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.templateSet --ez on true --es groups camera,microphone,location --ei freezeAfter 15
```

#### `plus.templateApply`

Apply the template to an app that is already in the work profile.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** `applied` (text list: `permissions`, `quarantine`, `fgNet`, `freezeAfter`, `mute`,
`appGroup`; `appGroup` means it was handed over, or is waiting for the link).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.templateApply --es package com.example.app
```

---

## Fix-ups for stubborn apps

#### `plus.fixups`

What the fix-ups would do on this phone.

**Arguments:** none.
**Returns:** `camera`, `gallery`, `browser`, `dialer` (text each: `inside` = an app inside the
profile handles it, `personal` = handed over to the personal side, `none` = no app at all);
`playInside` (boolean: Play Store and Play services are on in the profile), `playOnPhone`
(boolean), `textActionPresent` (boolean: Xiaomi's text toolbar helper is in the profile),
`textFixOn` (boolean).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.fixups
```

#### `plus.fixSystemApps`

Turn on, inside the work profile, the phone's own app for one kind of request (Android's
`enableSystemApp`), and show it again if it was hidden.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `kind` | text | yes | `camera` (taking photos and videos), `gallery` (picking photos), `browser` (opening links), `dialer` (calling a number), `play` (Play Store, Play services, services framework). |

**Returns:** `count` (whole number: what Android turned on or showed again; for `camera`, `gallery`,
`browser` and `dialer` one app counts once for each kind of request it handles, so the camera app
may count 2), `fixed` (boolean), `state` (text, as in
`plus.fixups`; not for `play`), `failed` (package list: still frozen or not in the profile; only
for `play`).
**Access:** wakes apps: behind Shelter's app lock (it can unfreeze apps of the profile).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.fixSystemApps --es kind camera
```

#### `plus.fixTextSelection`

Xiaomi HyperOS and MIUI 14: selecting text in a work app crashes it, because Xiaomi's text
toolbar helper (`com.miuix.editor`) reaches into the personal profile. This hides the helper in
the work profile (`on=true`) or shows it again.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: the fix is on (helper hidden). |

**Returns:** `on` (boolean). Error when the phone has no such helper.
**Access:** normal. `on=false` shows the helper again, but it has no icon and holds none of your
data, so it is not behind the app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.fixTextSelection --ez on true
```

#### `main.personalCopy`

Some banking apps only start in the work profile if a copy exists on the personal side, even a
switched-off one. This installs the work app on the personal side (`pm install-existing`) and
switches it off at once (`pm disable-user`). To remove it later, uninstall it in the personal
Settings, under Apps.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The work app. |

**Returns:** `pending=true`; then the event `appcare_done`. Errors at once: Shizuku not running or
not allowed, the app is already on, on the personal side.
**Access:** main side, Shizuku.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.personalCopy --es package com.example.bank
```

#### `main.paymentStub`

Read or set Shelter's payment stub (the same switch as **Settings › Tap to pay with a work app**): a
placeholder payment service on the personal side, so that Android lets you choose a wallet of the
work profile under Contactless payments.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | Leave out to read the state. |

**Returns:** `on` (boolean).
**Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.paymentStub --ez on true
```

---

## Before copying

"Before copying" on the page (the commands keep the older word, clone).

#### `main.cloneAdvice`

Does an app hold a second account by itself (WhatsApp, Telegram, Instagram, Facebook,
Messenger, X, TikTok, Discord, Reddit, Gmail, Outlook, Slack, Teams, Threads)?

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app. |

**Returns:** `twoAccounts` (boolean), `how` (text: where to add the second account, or empty),
`adviceOn` (boolean: Shelter says so before copying the app).
**Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.cloneAdvice --es package com.whatsapp
```

#### `main.cloneAdviceSet`

Switch the "Do you need a copy?" question on or off. Shelter asks it before copying apps into the work profile from the Plus pages and from the main app list (one app or several, with Shizuku or Android's installer). The question's **Copy, do not ask again** button switches it off too, and then says where to switch it back on.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | |

**Returns:** `on` (boolean).
**Access:** main side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.cloneAdviceSet --ez on false
```

---

## Events

Broadcast `net.typeblog.shelter.api.EVENT` with the extra `event`. Events from the work profile
(`plus.…` side) need the link that **Copy work screenshots** keeps open; without it they are
dropped.

| Event | From | Extras |
|---|---|---|
| `update_window_opened` | work profile | `count` (apps awake), `until` (time), `manual` (boolean: opened by hand or by a command) |
| `update_window_closed` | work profile | `count` (apps frozen again), `stillAwake` (apps in use, frozen 10 minutes later) |
| `template_applied` | work profile | `package`, `applied` (list: `permissions`, `quarantine`, `fgNet`, `freezeAfter`, `mute`, `appGroup`) |
| `appcare_done` | personal side | `command` (the Shizuku command), `ok` (boolean), `error` (text, empty on success), `package` (the app or apps, comma separated, when the command had one) |

The update window also freezes and wakes apps through Shelter's usual path, so `apps_unfrozen` and
`apps_frozen` (see AUTOMATION.md) arrive with it.
