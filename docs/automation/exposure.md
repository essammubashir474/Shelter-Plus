# Who can see in: automation commands

Commands of the **Who can see in** page (`plus/FeatExposure.java`). They work like every other Shelter Plus command (see [../AUTOMATION.md](../AUTOMATION.md)): send the activity intent `net.typeblog.shelter.api.COMMAND` to `net.typeblog.shelter/.ui.CommandActivity` with the extra `command`, and read the answer from the `net.typeblog.shelter.api.RESULT` broadcast.

- `plus.*` commands run in the **work profile**; `main.*` commands are answered by the **personal side** itself.
- **Access** says what has to be allowed in Shelter (Automation, section Other apps):
  - **normal**: "Let other apps control Shelter" is enough.
  - **delete/expose**: also needs "Allow commands that can delete or expose data". The commands that switch a protection on or off are in this group, even when you only want to switch it on. One exception: [`plus.bankingApps`](#plusbankingapps) is normal access, so any app allowed to control Shelter can empty or change the list of apps [`plus.freezeBanking`](#plusfreezebanking) freezes (it switches nothing off by itself). [`main.exposureCheckNow`](#mainexposurechecknow) is normal access too, but it cannot silence the alert: a check from another app that posts no notification only looks and marks nothing as known.
- Answers (`net.typeblog.shelter.api.RESULT`) and events (`net.typeblog.shelter.api.EVENT`) are broadcasts that other apps on the phone can receive as well, so the answer of [`main.exposure`](#mainexposure) can be read by more than the app that asked. The alert's own events name nothing unless you switch that on with [`main.exposureEvents`](#mainexposureevents).
- Switches (`on`, `done`, `autofill`, the AI keys…) take `true` / `false` (also `1`/`0`, `yes`/`no`, `on`/`off`). A missing required switch is refused with *Missing argument: on (true or false)*; nothing is ever read as "false" by accident.
- Package lists may be a JSON array in `args`, a string array extra (`--esa`) or one text with commas.
- Lists of objects (for example the apps in `main.exposure`) are only in the result's `json` extra.

## At a glance

| Command | Side | What it does | Access |
|---|---|---|---|
| [`plus.exposure`](#plusexposure) | work | Everything the work profile lets through, and the state of every switch on the page | normal |
| [`plus.scamShield`](#plusscamshield) | work | Scam shield on or off | delete/expose |
| [`plus.bankingApps`](#plusbankingapps) | work | Read or set the list of banking apps | normal |
| [`plus.freezeBanking`](#plusfreezebanking) | work | Freeze the banking apps now | normal |
| [`plus.keyboards`](#pluskeyboards) | work | The keyboards of the work profile | normal |
| [`plus.keyboardGuard`](#pluskeyboardguard) | work | Only allowed keyboards in the work profile | delete/expose |
| [`plus.accessibilityLock`](#plusaccessibilitylock) | work | No new accessibility services on the whole phone | delete/expose |
| [`plus.aiShield`](#plusaishield) | work | Assistants, smart features, streaming and AI agents | delete/expose |
| [`plus.passwords`](#pluspasswords) | work | Password managers and passkey providers of the work profile | normal |
| [`plus.passwordPolicy`](#pluspasswordpolicy) | work | Autofill on or off, which passkey providers | delete/expose |
| [`plus.localNetwork`](#pluslocalnetwork) | work | Keep work apps off the home network (Android 17) | delete/expose |
| [`plus.bluetoothContacts`](#plusbluetoothcontacts) | work | Work contacts for the car | delete/expose |
| [`plus.calendarHide`](#pluscalendarhide) | work | Hide the work calendar from personal apps | normal |
| [`main.exposure`](#mainexposure) | personal | Apps on the personal side that can see in | normal |
| [`main.exposureWatch`](#mainexposurewatch) | personal | Spyware and remote-access alert on or off | delete/expose |
| [`main.exposureCheckNow`](#mainexposurechecknow) | personal | Look for anything new now | normal |
| [`main.exposureEvents`](#mainexposureevents) | personal | Events may name what was found, or not | delete/expose |
| [`main.stalkerwareCheck`](#mainstalkerwarecheck) | personal | Fetch the public stalkerware list and check every app | normal |
| [`main.leakCheck`](#mainleakcheck) | personal | Where Shelter gives itself away on the personal side | normal |
| [`main.safetyPlan`](#mainsafetyplan) | personal | The safety plan's state | normal |
| [`main.safetyStep`](#mainsafetystep) | personal | Tick a safety plan step off (or back) | normal |
| [`main.workContactsSearch`](#mainworkcontactssearch) | personal | Personal apps may search work contacts, or not | delete/expose |

None of these commands wakes (unfreezes) apps, so none asks for the app lock.

---

## Work profile

### `plus.exposure`

One report for the whole page: what the work profile lets through to the personal side, and the state of every switch.

**Arguments:** none.

**Returns:**

| Key | Type | Meaning |
|---|---|---|
| `sdk` | whole number | Android API level. |
| `screenCaptureBlocked` | boolean | Screen sharing, recording and screenshots see black over work apps. |
| `listenersAll` | boolean | Every personal app with notification access may read work notifications. |
| `listenersAllowed` | text list | When `listenersAll` is false: the personal apps that still may. |
| `listenersBlocked` | boolean | Shelter's "Keep work notifications from personal apps" switch. |
| `widgets` | text list | Work apps whose widgets may be placed on the personal home screen. |
| `calendar` | text | `all`, `some` or `none`: personal apps that may show the work calendar. |
| `calendarPackages` | text list | When `some`: which. |
| `contactsSearch` | text | `all`, `some` or `none`: personal apps that may search work contacts. |
| `callerIdBlocked` | boolean | Incoming calls do not show names of work contacts. |
| `bluetoothContactsBlocked` | boolean | Car kits and other Bluetooth devices cannot read work contacts. |
| `connectedApps` | text list | Android 11+: apps the work profile allows to connect across profiles. |
| `keyboard`, `keyboardLabel` | text | The work profile's current keyboard (`""` if none). |
| `keyboardInternet`, `keyboardSystem` | boolean | It can reach the internet / it is part of the system. |
| `keyboardGuard` | boolean | The keyboard guard is on. |
| `accessibilityLock`, `accessibilityAllowed` | boolean, text list | The accessibility lock and the services it lets through. |
| `assistContentAvailable` / `assistContentBlocked` | boolean | See [`plus.aiShield`](#plusaishield); the same pair exists for `contentCapture`, `contentSuggestions`, `notificationStreaming`, `appStreaming` and `appFunctions`. |
| `autofillAvailable`, `autofillBlocked` | boolean | Autofill in the work profile. |
| `passkeysAvailable`, `passkeyMode`, `passkeyPackages` | boolean, text, text list | See [`plus.passwords`](#pluspasswords). |
| `scamShield` | boolean | The scam shield is on. |
| `bankingApps` | text list | The banking apps. |
| `unknownSourcesBlocked` | boolean | Installs from outside an app store are blocked in the work profile. |
| `contentProtection` | whole number | Android 15's scan for deceptive apps in the work profile: `-1` unknown, `0` left to the user, `1` off (Android's default for work profiles), `2` on. |
| `localNetworkAvailable`, `localNetwork`, `localNetworkDenied` | boolean, boolean, whole number | The local network switch: available (Android 17), on, apps refused so far. |
| `lockscreenHidden` | boolean | Work notification content is hidden on the lock screen. |
| `relay` | boolean | Shelter copies work notifications into the personal side. |
| `backup` | boolean | Android's backup of the work profile is on. |
| `clipboardBlocked` | boolean | Copying from work apps to personal apps is blocked. |
| `visibleApps` | whole number | Work apps that are not frozen (they show in the app drawer and search). |
| `unifiedLock` | boolean | Android 9+: the work profile uses the phone's lock instead of its own. |

**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.exposure
```

### `plus.scamShield`

Switch the scam shield on or off. On: work apps show black to screen sharing and recording (and screenshots of them are blocked), installs from outside an app store are blocked in the work profile, and, if asked, the accessibility lock is set and Android 15's scan for deceptive apps is allowed in the work profile. Off: undoes only what the shield itself switched on; switches you had set yourself stay.

The alarm for screen-sharing apps runs on the personal side: switch it on with [`main.exposureWatch`](#mainexposurewatch) `on=true shield=true`, and off again together with the shield with `on=false shield=true` (that switches the alert off only if the shield had switched it on). Shelter's page does both for you.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` on, `false` off. |
| `unknownSources` | boolean | no | Also block installs from outside an app store. Default `true`. |
| `accessibility` | boolean | no | Also set the [accessibility lock](#plusaccessibilitylock). Default `false`. |
| `keep` | package list | no | With `accessibility=true`: accessibility services to keep allowed besides the ones that are on now. |
| `contentProtection` | boolean | no | Android 15+: allow Android's scan for deceptive apps in the work profile (only does something where the phone offers it). Default `true`. |

**Returns:** `on`, `screenCaptureBlocked`, `unknownSourcesBlocked`, `accessibilityLock` (booleans), `contentProtection` (whole number, as in `plus.exposure`), `problems` (text list: parts that did not work; the shield is on anyway).
**Access:** delete/expose (it can switch screen-capture protection off).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.scamShield --ez on true --ez accessibility false
```

### `plus.bankingApps`

Read or replace the list of banking apps (work apps that [`plus.freezeBanking`](#plusfreezebanking) freezes).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `packages` | package list | no | The new list (replaces the old one; an empty list clears it). Without it, the list is only read. |

**Returns:** `packages` (text list).
**Access:** normal, also for changing or emptying the list. Any app allowed to control Shelter can therefore change which apps `plus.freezeBanking` freezes, or leave it nothing to freeze.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.bankingApps --es packages com.example.bank,com.example.pay
```

### `plus.freezeBanking`

Freeze every banking app now, for example when a call from an unknown number starts.

**Arguments:** none.
**Returns:** `count` (whole number) and `packages` (text list): the apps that were frozen now. Refused with *No banking apps chosen yet.* if the list is empty. Sends `apps_frozen` (see the main guide).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.freezeBanking
```

### `plus.keyboards`

The keyboards installed in the work profile.

**Arguments:** none.
**Returns:** `packages`, `labels` (text lists, sorted by name) with, at the same positions, `system`, `enabled`, `internet` (boolean lists: part of the system, switched on in the work profile, can reach the internet); `guard` (boolean) and `allowed` (text list) for the keyboard guard; `keyboard`, `keyboardLabel`, `keyboardInternet`, `keyboardSystem` for the current keyboard.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.keyboards
```

### `plus.keyboardGuard`

Only the keyboards you allow can be used inside the work profile. The phone's own (system) keyboards always can; Android does not let anyone block those. Android refuses the list while a keyboard that is switched on in the work profile is missing from it.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` sets the guard, `false` lifts it. |
| `packages` | package list | no | With `on=true`: the keyboards (besides the system's) that stay allowed. Without it: exactly the ones switched on now. An empty list allows only the system's keyboards. |

**Returns:** the same keys as [`plus.keyboards`](#pluskeyboards). When Android refuses: `ok=false`, an `error` naming the keyboards, and `mustAllow` (text list): the switched-on keyboards that were left out.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.keyboardGuard --ez on true --es packages org.example.offlinekeyboard
```

### `plus.accessibilityLock`

No new accessibility service can be switched on anywhere on the phone (the system's own still can). Set by the owner of a work profile, Android applies this to the personal side too. Services that are on now stay allowed: Android refuses the lock otherwise.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` sets the lock, `false` lifts it. |
| `packages` | package list | no | With `on=true`: apps that may still get accessibility later, besides the ones that are on now. |

**Returns:** `on` (boolean), `allowed` (text list). Refused with *Android refused the lock…* if a service that is on could not be named.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.accessibilityLock --ez on true
```

### `plus.aiShield`

Keep assistants, the system's smart features, streaming to nearby devices and AI agents away from work apps. Give at least one key; keys you leave out are not changed. `true` blocks, `false` hands the choice back to Android and the user.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `assistContent` | boolean | no | Android 15+: Circle to Search and assistants cannot read work screens (screenshots still work). |
| `contentCapture` | boolean | no | Android 10+: the system's on-device intelligence receives no content from work apps (this also stops Android's scam scan there). |
| `contentSuggestions` | boolean | no | Android 10+: no suggestions built from work screens. |
| `notificationStreaming` | boolean | no | Android 12+: work notifications are not streamed to a linked laptop or Chromebook. |
| `appStreaming` | boolean | no | Android 12+: work apps are not streamed to a linked laptop or Chromebook. |
| `appFunctions` | boolean | no | Android 16+: agents on the personal side cannot use the actions work apps offer to AI agents. |

**Returns:** `unavailable` (text list: keys this phone's Android does not have; they are skipped), and for each key `<key>Available` / `<key>Blocked` (booleans). If a change failed, `ok=false` with the failures in `error` (the state keys are still there).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.aiShield --ez assistContent true --ez notificationStreaming true
```

### `plus.passwords`

Password managers and passkey providers installed in the work profile, and what is allowed.

**Arguments:** none.
**Returns:** `autofillPackages`, `autofillLabels` (text lists) and `autofillSystem` (boolean list): autofill services; Android 14+: `providerPackages`, `providerLabels`, `providerSystem`: credential (passkey) providers; `autofillAvailable`, `autofillBlocked`, `passkeysAvailable` (booleans); `passkeyMode` (text: `any`, `only` or `block`); `passkeyPackages` (text list: the providers named by the policy).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.passwords
```

### `plus.passwordPolicy`

Switch autofill in the work profile on or off, and choose which passkey and password providers may be used there. Give `autofill`, `mode` or both.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `autofill` | boolean | one of the two | Android 8+: `false` keeps every autofill service out of the work profile. |
| `mode` | text | one of the two | Android 14+: `any` (no limit), `only` (the listed providers and the phone's own), `block` (every provider except the listed ones). |
| `packages` | package list | with `mode=block` | The providers to allow (`only`) or block (`block`). `only` with no packages allows only the phone's own provider. |

**Returns:** the same keys as [`plus.passwords`](#pluspasswords). Refused with *Needs Android 14 or later* (or 8) when the phone is older.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.passwordPolicy --es mode only --es packages com.example.passwords
```

### `plus.localNetwork`

Android 17: refuse work apps the permission to find and talk to devices on the home network (cameras, TVs, printers). Applies to every app you put in the work profile that asks for Android 17's local network permission, and to apps installed or updated later (Shelter's watcher looks for them every half minute while this is on). The system's own apps, Google Play services and WebView are left alone: other apps need them to cast and to find nearby devices. Off gives back only what this switch took.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` refuses, `false` gives back. |

**Returns:** `on` (boolean), `denied` (whole number: apps refused). Refused with *Needs Android 17 or later* on older phones.
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.localNetwork --ez on true
```

### `plus.bluetoothContacts`

Whether car kits and other Bluetooth devices may read work contacts.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: they may. `false`: they may not (Android's default for a work profile). |

**Returns:** `on` (boolean).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.bluetoothContacts --ez on false
```

### `plus.calendarHide`

Android 10+: no personal app may show events of the work calendar any more. (To allow single apps again, use `setCalendarAllowed` from the main guide.)

**Arguments:** none.
**Returns:** nothing besides `ok`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.calendarHide
```

---

## Personal side

### `main.exposure`

The apps on the personal side that can see into work apps.

**Arguments:** none.

**Returns:** six lists of objects (in `json`): `accessibility` (accessibility services that are on), `listeners` (apps with notification access), `admins` (device admin apps), `keyboards` (keyboards that are switched on), `remote` (screen-sharing and remote-access apps that are installed: AnyDesk, TeamViewer QuickSupport and Host, RustDesk, AirDroid, Zoho Assist) and `stalkerware` (installed apps found on the public stalkerware list by the last check). Each object has:

| Key | Type | Meaning |
|---|---|---|
| `kind` | text | `accessibility`, `listener`, `admin`, `keyboard`, `remote` or `stalkerware`. |
| `package`, `label` | text | The app. |
| `system` | boolean | Part of the phone's system. |
| `visible` | boolean | Shelter may see the app at all (an app without any screen is hidden from other apps). |
| `noIcon` | boolean | It has no icon on the home screen. |
| `suspicious` | boolean | Not a system app, and no icon or hidden: how spyware hides. |
| `note` | text | Stalkerware only: the name on the list and how it matched (`package` or `certificate`). |

Also: `keyboard`, `keyboardLabel` (text), `keyboardInternet` (boolean): the personal keyboard; `watch` (boolean): the alert is on; `events` (boolean): events may name what was found (see [`main.exposureEvents`](#mainexposureevents)); `lastCheck`, `listUpdated` (times in ms, `0` = never); `listSize` (whole number: packages on the fetched list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposure
```

### `main.exposureWatch`

Switch the spyware and remote-access alert on or off. While it is on, Shelter looks within seconds of a change to accessibility services, notification access or keyboards, and every half hour for device admins and new apps, and posts a notification (channel "Safety alerts") for anything new that is not part of the system, a screen-sharing app, or an app on the stalkerware list (once the list was fetched). What is there when you switch it on counts as known. Sending `on=true` while the alert is already on loses nothing: anything new that was not reported yet is reported right away.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true` on, `false` off. |
| `shield` | boolean | no | `true`: the call is the [scam shield](#plusscamshield)'s alarm. With `on=true` Shelter remembers that the shield switched the alert on (only if it was off). With `on=false` the alert is switched off only if the shield had switched it on; otherwise it stays on. Default `false`. |

**Returns:** `on` (boolean: whether the alert is on now).
**Access:** delete/expose (switching it off stops the alarms). On Android 13+ the notifications also need Shelter's notification permission on the personal side.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposureWatch --ez on true
```

### `main.exposureCheckNow`

Look now for anything new since the last time the alert (or Shelter's page) looked. From an automation app this answers at once with `started=true` and sends the event `exposure_checked` when done.

With a notification (`alert=true`, the default while the alert is on), the finds count as known afterwards, as with the alert's own checks. Without one (`alert=false`), the check only looks: nothing is marked as known, so the alert still reports the finds later. This way no other app can silence the alert.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `alert` | boolean | no | Post a notification for each new find. Default: only while the alert is on. |

**Returns:** `started` (boolean). The event `exposure_checked` carries `ok`, `error` (if the check failed) and `newCount` (whole number). Only while [`main.exposureEvents`](#mainexposureevents) is on does it also carry `labels` (text: the new apps, comma-joined) and `new` (list of objects as in `main.exposure`, in `json`). To find out which apps they are without that, ask [`main.exposure`](#mainexposure).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposureCheckNow --ez alert true
```

### `main.exposureEvents`

Whether the events of this page may name what was found. Events are broadcasts that every app on the phone can receive, spyware included: an app the alert finds could learn that Shelter found it and warn whoever installed it. So this is off unless you switch it on.

- Off (the default): no `exposure_alert` events; `exposure_checked` and `stalkerware_checked` carry only counts.
- On: `exposure_alert` for each new find, and the names and lists in `exposure_checked` and `stalkerware_checked` (see [Events](#events)).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: events name the finds. `false`: they do not. |

**Returns:** `on` (boolean).
**Access:** delete/expose (switching it on exposes what the alert finds to every app).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.exposureEvents --ez on false
```

### `main.stalkerwareCheck`

Download the public stalkerware list of the Echap association from github.com (`AssoEchap/stalkerware-indicators`, file `ioc.yaml`) and compare it with every app on the personal side, by package name and by signing certificate. Nothing about the phone is sent. The list is kept, so the alert can use it later offline. This is the only command of the group that uses the internet, and only when called.

**Arguments:** none.
**Returns:** `started=true` at once. The event `stalkerware_checked` follows with `ok`, `error` (if the list could not be fetched), `listSize` (whole number) and `count` (whole number: matches). Only while [`main.exposureEvents`](#mainexposureevents) is on does it also carry `labels` (text: the matching apps, comma-joined) and `matches` (list of objects as in `main.exposure`, in `json`); without that, the matches are in the `stalkerware` list of [`main.exposure`](#mainexposure).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.stalkerwareCheck
```

### `main.leakCheck`

Where Shelter gives itself away on the personal side. (The work half is in [`plus.exposure`](#plusexposure): `lockscreenHidden`, `relay`, `visibleApps`, `calendar`, `callerIdBlocked`, `contactsSearch`.)

**Arguments:** none.
**Returns:** `disguised` (boolean: Shelter's icon is disguised), `shelterLocked` (boolean: Shelter asks for the unlock), `widgets` (whole number: Shelter widgets on the home screen), `shortcuts` (whole number: Shelter's pinned shortcuts), `screenshotSync` (boolean: work screenshots are copied to the personal gallery), `notifications` (boolean: Shelter may post notifications), `contactsSearchBlocked` (boolean: the "Block contacts searching" setting).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.leakCheck
```

### `main.safetyPlan`

The safety plan's state on the personal side.

**Arguments:** none.
**Returns:** everything [`main.leakCheck`](#mainleakcheck) returns, and `steps` (text list: the steps only you can tick off: `accounts`, `cloud`, `location`, `support`, `hide`), `done` (text list: the ones ticked off), `watching` (whole number: apps outside the system that can see in from the personal side), `watch` (boolean: the alert is on). The steps Shelter checks itself come from [`plus.exposure`](#plusexposure) (`unifiedLock`, `lockscreenHidden`, `listenersBlocked`).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.safetyPlan
```

### `main.safetyStep`

Tick a step of the safety plan off, or back.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `step` | text | yes | `accounts`, `cloud`, `location`, `support` or `hide`. |
| `done` | boolean | yes | `true` done, `false` not yet. |

**Returns:** `done` (text list).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.safetyStep --es step accounts --ez done true
```

### `main.workContactsSearch`

Whether personal apps (the dialer, messages) may search contacts stored in the work profile. This is Shelter's "Block contacts searching" setting. It is applied in the work profile right away, by Shelter's screens and by this command alike: Shelter opens itself in the work profile for a moment to do it. If the work profile is paused, Android may first ask whether to switch work apps on.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | `true`: they may. `false`: they may not. |

**Returns:** `on` (boolean).
**Access:** delete/expose.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.workContactsSearch --ez on false
```

---

## Events

Sent as `net.typeblog.shelter.api.EVENT` broadcasts while "Let other apps control Shelter" and "Tell automation apps what happens" are on. All three start on the personal side, so they do **not** need the link (Sync Work Screenshots).

These broadcasts reach every app on the phone that listens for them, not only your automation app. That is why the names of finds are only sent while [`main.exposureEvents`](#mainexposureevents) is on (it is off by default; Shelter's page has the same switch, "Tell automation apps what was found").

| `event` | When | Extras |
|---|---|---|
| `exposure_alert` | Only while `main.exposureEvents` is on: the alert ([`main.exposureWatch`](#mainexposurewatch)) found something new; one event per find, together with its notification. Also sent by `main.exposureCheckNow` with `alert=true`. | `kind` (text: `accessibility`, `listener`, `admin`, `keyboard`, `remote` or `stalkerware`), `package`, `label` (text), `suspicious` (boolean) |
| `exposure_checked` | A `main.exposureCheckNow` sent by an automation app finished. | `ok`, `error`, `newCount`; while `main.exposureEvents` is on also `labels`, and `new` in `json` |
| `stalkerware_checked` | A `main.stalkerwareCheck` sent by an automation app finished. | `ok`, `error`, `listSize`, `count`; while `main.exposureEvents` is on also `labels`, and `matches` in `json` |

## Recipe: a scam call

MacroDroid: trigger **Incoming call** from a number not in your contacts → action **Send intent** (activity) `net.typeblog.shelter.api.COMMAND`, package `net.typeblog.shelter`, class `net.typeblog.shelter.ui.CommandActivity`, extra `command` = `plus.freezeBanking`. Your banking apps stay frozen until you open them through Shelter.
