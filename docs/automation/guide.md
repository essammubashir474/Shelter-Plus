# Set-up guide: commands for automation apps

The commands of the **Set-up guide** page (feature group `FeatGuide`, `plus/FeatGuide.java`; formerly "Regions, set-up and trust"): country and trip packs, the inspection tile, set-up by goal, the Android 17 check, the work profile's own settings screens, app reports, the overnight test, the sharing keeper and what Shelter itself does.

How to send a command, read the answer and listen to events is explained in [the automation guide](../AUTOMATION.md). The argument types (text, boolean, whole number, package, package list) are the ones described there. Every command answers with `ok` (boolean) and, when it fails, `error` (text).

Commands named `plus.guide.*` run in the work profile; `main.guide.*` run on the personal side.

These arguments always stay text, even when they look like a number or like true/false: `pack`, `goal`, `step`, `screen` and `result` (this group), and `package`, `country`, `home` and `note` (every command).

| Access | Meaning |
|---|---|
| normal | Needs "Let other apps control Shelter". |
| delete/expose | Also needs "Allow commands that can delete or expose data". |
| app lock | Shows the phone's unlock prompt first if "Lock work apps opened through Shelter" is on. |
| screen | Opens a screen in the work profile. Works when sent by an automation app (Shelter's command screen runs it in front); it does nothing useful from the background. |

Some commands need more access only with some arguments: `plus.guide.tripAuto` and `plus.guide.packAdd` (app lock), `plus.guide.keeper` (delete/expose). Their sections say when.

## At a glance

| Command | What it does | Access |
|---|---|---|
| `plus.guide.packs` | Every pack, how many of its apps are in the work profile | normal |
| `plus.guide.pack` | One pack in detail, with its checks | normal |
| `plus.guide.packApply` | Set up a pack's apps | normal |
| `plus.guide.packUndo` | Give back what a pack changed | delete/expose |
| `plus.guide.packAdd` | Add an app to a pack, or take it out | normal; app lock when adding to a trip pack |
| `plus.guide.inspect` | Unfreeze an app for a few minutes and open it | normal, app lock |
| `plus.guide.inspectApp` | Choose the app of the inspection tile | normal |
| `plus.guide.tripStart` | Wake a trip pack's apps | normal, app lock |
| `plus.guide.tripEnd` | Freeze a trip pack's apps | normal |
| `plus.guide.tripAuto` | Switch a trip by the network's country | normal; app lock unless `on=false` |
| `plus.guide.goalSet` | Choose what the profile is for | normal |
| `plus.guide.goal` | The goal and the state of its steps | normal |
| `plus.guide.goalStep` | Mark a step as done, or put it back | normal |
| `plus.guide.android17` | What Android 17 changed, for this profile | normal |
| `plus.guide.openSettings` | Open one of the work profile's settings screens | normal, screen |
| `plus.guide.openStore` | Open an app's page in the work profile's app store | normal, screen |
| `plus.guide.reportUrl` | A ready GitHub issue about how an app behaves | normal |
| `plus.guide.keeper` | Read or switch the sharing keeper | normal |
| `plus.guide.keeperRemember` | Keep sharing as it is now | normal |
| `plus.guide.keeperCheck` | Put back dropped sharing settings now | delete/expose |
| `plus.guide.self` | Shelter's permissions and data use in the work profile | normal |
| `plus.guide.history` | Record when Shelter goes online (work profile) | normal |
| `plus.guide.killTestStart` | Start the overnight test in the work profile | normal |
| `plus.guide.killTestStop` | Stop it | normal |
| `plus.guide.killTestResult` | Its results | normal |
| `main.guide.self` | Shelter's permissions, data use and update checks on the personal side | normal |
| `main.guide.history` | Record when Shelter goes online (personal side) | normal |
| `main.guide.killTestStart` | Start the overnight test on the personal side | normal |
| `main.guide.killTestStop` | Stop it | normal |
| `main.guide.killTestResult` | Its results | normal |

Pack ids: `ru` (Russia), `cn` (China), `ir` (Iran), `vn` (Vietnam: VNeID), `gulf` (UAE and Saudi Arabia), `trip_cn` (trip to China), `trip` (your own trip).

---

## Country and trip packs

#### `plus.guide.packs`

Every pack in one look.

No arguments.

**Returns:** `packs` (text list: pack ids), `found` (whole numbers: apps of each pack found in the work profile), `applied` (booleans), `tripActive` (booleans), `inspectApp` (text: the inspection tile's app, or empty).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.packs
```

#### `plus.guide.pack`

One pack: its apps in the work profile, their state, and the pack's checks. An app is found by its known package names first, then by the name it shows.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `pack` | text | yes | A pack id. |

**Returns:** `packages` (text list, one per app of the pack, empty text if not found), `frozen` (booleans), `refused` (whole numbers: permission groups refused), `freezeRules` (whole numbers: -1 default, -2 never, else minutes after leaving), `extras` (package list: apps you added), `extraLabels` (text list), `applied` (boolean), `appliedAt` (time), `usageAccess` (boolean), `inspectApp` (text).
Packs with a VPN check (`ru`, `ir`) also return `alwaysOnVpn` (package or empty), `alwaysOnVpnLabel`, `filterOn` (Shelter's filter, which apps see as a VPN), `vpnActive` (a VPN is up in the work profile right now; Shelter's own filter or internet block counts, since apps that refuse a VPN see it as one).
The `vn` pack also returns `hasNfc`, `nfcOn`, `cameraBlocked` (camera blocked in the whole work profile), `cameraRefused` (camera refused to the app).
Trip packs also return `tripActive`, `tripAuto`, `tripCountry`, `homeCountry`, `networkCountry` (two-letter codes).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.pack --es pack ru
```

#### `plus.guide.packApply`

Set up the pack's apps that are in the work profile (and the apps you added). Each app is treated by its role: messengers keep calls and notifications but lose contacts and location; service apps, stores and ID apps lose most permissions and are frozen 5 minutes after you leave them; the anti-fraud app of the `cn` pack is treated as untrusted, frozen and, if none is chosen yet, becomes the inspection tile's app; trip apps keep location and stay frozen until the trip starts. Nothing is installed or removed. Running it again after adding apps is fine.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `pack` | text | yes | A pack id. |
| `refuse` | boolean | no | Refuse the role's permissions. Default `true`. |
| `freeze` | boolean | no | Freeze service apps after use. Default `true`. Needs usage access in the work profile. |
| `trackers` | boolean | no | `ru` only: add the analytics services of VK's app kits to the filter's block list (effective while the filter is on). Default `false`. |

**Returns:** `applied` (package list), `count` (whole number), `usageAccess` (boolean: without it, "freeze after use" cannot notice that an app was left).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.packApply --es pack cn --ez refuse true --ez freeze true
```

#### `plus.guide.packUndo`

Give back what the pack changed: permissions back to the apps' own asking (other Shelter rules such as the untrusted list, profile-wide switches or another applied pack still apply), the freeze rules they had, off the untrusted list the pack put them on, the domains it added. Permissions that were refused before the pack (by you, or by strict start when the app was new) stay refused.

While a pack is applied, Shelter's other permission switches (the untrusted list, the profile-wide switches) never give back what the pack refuses.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `pack` | text | yes | A pack id. |

**Returns:** `undone` (package list), `count`. Error *This pack was not applied*.
**Access:** delete/expose (it gives permissions back).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.packUndo --es pack cn
```

#### `plus.guide.packAdd`

Add a work app to a pack (it gets the pack's role for added apps), or take it out. Taking it out changes nothing about the app.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `pack` | text | yes | A pack id. |
| `package` | text | yes | A work app. |
| `on` | boolean | yes | `true` adds, `false` takes out. |

**Returns:** nothing extra. Error *Not in the work profile: …* when adding an app that is not there.
**Access:** normal. Adding an app to a trip pack (`trip_cn`, `trip`, or a pack id Shelter does not know) also asks for the app lock, because the app wakes with the trip later. Taking an app out, or adding one to a country pack, does not.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.packAdd --es pack trip --es package com.example.metro --ez on true
```

#### `plus.guide.inspect`

The inspection tile's action: unfreeze an app for some minutes and open it. Shelter's timer freezes it again.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | no | The app. Default: the inspection tile's app. |
| `minutes` | whole number | no | 1 to 120. Default 10. |

**Returns:** `package`, `minutes`, `opened` (boolean: the app was opened).
**Access:** normal, app lock.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.inspect --ei minutes 10
```

#### `plus.guide.inspectApp`

Choose the app the inspection tile shows. An empty `package` clears it.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app, or empty. |

**Returns:** `label` (the app's name).
**Access:** normal. (The tile's subtitle is only updated when the app is chosen in Shelter.)

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.inspectApp --es package com.hicorenational.antifraud
```

#### `plus.guide.tripStart` / `plus.guide.tripEnd`

Wake (unfreeze) or freeze the apps of a trip pack.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `pack` | text | no | `trip_cn` (default) or `trip`. |

**Returns:** `count` (apps whose state changed), `packages` (the trip's apps).
**Access:** `tripStart` normal, app lock; `tripEnd` normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.tripStart --es pack trip_cn
```

#### `plus.guide.tripAuto`

Let Shelter start the trip when the mobile network is in the trip's country and end it when the network is home again. It looks every few hours, and about a minute after the phone restarts, Shelter is updated, or the clock or time zone changes. Home is taken from the network when this is switched on, unless given.

Home and the trip's country must be different. A refused command changes nothing.

Switching it on (from off) forgets a trip you started or ended by hand and looks at the country at once, so the trip's apps may wake right away. Sending a new `country` or `home` while it is already on only changes the countries: a trip switched by hand stays as it is, and the next regular look decides.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | Switch on or off. |
| `pack` | text | no | `trip_cn` (default) or `trip`. |
| `country` | text | no | Two-letter code of the trip's country (`trip` has none until you give one). |
| `home` | text | no | Two-letter code of home. |

**Returns:** `tripActive`, `tripAuto`, `tripCountry`, `homeCountry`, `networkCountry`.
**Access:** normal, app lock (it can wake the trip's apps, at once or at a later look). With `on=false` no lock is asked for: switching it off wakes nothing.

The home country counts as private: `plus.export` sent by another app leaves it out. Shelter's own backup keeps it.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.tripAuto --es pack trip --ez on true --es country jp --es home de
```

## Set-up by goal

#### `plus.guide.goalSet`

Say what the profile is for. For `untrusted` and `privacy` this also switches on "strict start" (new apps start with camera, microphone, location and contacts refused) if it was off and you have not marked that step as done yourself. Changing the goal undoes nothing.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `goal` | text | yes | `second`, `untrusted`, `kids`, `work`, `privacy`, `explore` (just looking around) or `none` (no steps and no reminders; from 2.1.2). |

**Returns:** everything `plus.guide.goal` returns, and `applied` (text list; `strictStart` if it was switched on).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.goalSet --es goal untrusted
```

#### `plus.guide.goal`

The goal and what its steps depend on.

No arguments.

**Returns:** `goal` (text, empty if none was chosen), `ticked` (text list: steps marked as done by hand; from 2.1.2), `apps` (work apps), `frozen` (how many of them are frozen), `keyboard` (package of the work profile's keyboard, or empty), `keyboardLabel`, `passwords` (package of the work profile's password manager, or empty), `strictStart`, `quarantined`, `deniedGroups`, `usageAccess`, `relay`, `muted`, `listener`, `link` (the link to the personal side is up right now; from 2.1.1), `filter`, `modes`, `kidsMode`, `limits`, `autoFreeze`, `separateLock` (1 a work lock of its own, 0 the screen lock, -1 unknown).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.goal
```

#### `plus.guide.goalStep`

Mark a step of the set-up guide as done (or skip it), or put it back on the list. Nothing else changes. It counts for every goal that has this step. A step whose setting is really on stays done. From 2.1.2.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `step` | text | yes | `dual`, `codes`, `keyboard`, `passwords`, `notify`, `battery`, `apps`, `quarantine`, `strict`, `usage`, `kids`, `limits`, `lock`, `modes`, `filter`, `permissions` or `freeze`. |
| `done` | boolean | no | `true` (the default) marks it as done, `false` puts it back. |

**Returns:** everything `plus.guide.goal` returns.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.goalStep --es step keyboard
```

## Checks and screens

#### `plus.guide.android17`

What the work profile looks like for Android 17's changes.

No arguments.

**Returns:** `sdk`, `localNetworkApps` (package list: work apps that ask for the local network permission), `localNetworkLabels`, `localNetworkMissing` (package list: of those, the unfrozen ones that do not have it), `appsTargeting17` (whole number), `caCerts` (certificates added to the work profile).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.android17
```

#### `plus.guide.openSettings`

Open the work profile's own copy of a settings screen. If the phone has no such screen, the work profile's main settings open instead. Many phones show some of these screens in the personal Settings app with a Personal and a Work tab; Shelter asks for the Work tab, but some pages (such as the list of all apps on Android 14 and later) open on the Personal tab anyway. On stock Android, `notificationAccess` closes again at once, because work profiles have no list of notification readers there.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `screen` | text | yes | `accounts`, `keyboard`, `passwords`, `notifications`, `defaults`, `storage`, `apps`, `location`, `google`, `lock`, `privacy`, `usage`, `notificationAccess`, `battery`, `connected`, `workProfile`, `home`. |
| `package` | text | no | For `apps`, `notifications` and `connected`: that app's page. |

**Returns:** `opened` (the screen that opened).
**Access:** normal, screen.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.openSettings --es screen accounts
```

#### `plus.guide.openStore`

Open an app's page in the work profile's app store (or, without one, in a work browser).

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | The app to install. |

**Returns:** nothing extra.
**Access:** normal, screen.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.openStore --es package com.tencent.mm
```

#### `plus.guide.reportUrl`

A ready GitHub issue saying how a work app behaves in the work profile, with the app's name, package, version, where it was installed from, the Android version and the phone model. Shelter itself sends nothing. Note that `url` carries the whole text in the link: opening it sends the text to GitHub and leaves it in the browser's history, even if the issue is never submitted (it is only published when submitted). For the private way, put `text` on the clipboard and open `formUrl`, the empty form. In Shelter, the same report is in the Set-up guide, and on each work app's own page ("Report how this app behaves", with the app already chosen); both show the text before anything opens.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `package` | text | yes | A work app. |
| `result` | text | yes | `works`, `fails` or `fix`. |
| `note` | text | no | What happens, or the fix. |

**Returns:** `url` (the form with the text in the link), `formUrl` (the empty form), `text` (title, a blank line, then the body), `title`, `body`, `label`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.reportUrl --es package com.example.bank --es result fix --es note "Needs the camera permission given by hand"
```

## Sharing that keeps working

#### `plus.guide.keeper`

Without `on`: the keeper's state. With `on=true`: remember what is shared now (calendar sharing, connected apps, widgets of work apps) and check it once a day at night, putting back what the system dropped. With `on=false`: stop and forget what was kept.

While it is on, a change you make with Shelter's own sharing switches (calendar access of an app, connected apps, widgets of a work app, and hiding the work calendar with `plus.calendarHide` or its button on the "Who can see in" page) becomes part of what is kept, so it is not undone at night. Switching it on can share nothing new: it keeps what is shared at that moment.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | no | Switch the keeper on or off. |

**Returns:** `on`, `calendarAll`, `calendar`, `connected`, `widgets` (what is kept), `calendarAllNow`, `calendarNow`, `connectedNow`, `widgetsNow` (what is shared now), `calendarSwitch` (the user's "show work calendar events" switch: 1 on, 0 off, -1 unknown), `notConnected` (connected apps whose consent is gone; only the user can give it again), `lastCheck` (time), `logTimes` and `logTexts` (what was put back, newest first).
**Access:** normal: reading, `on=true` and `on=false`. An `on` that is not true or false counts as delete/expose (and is refused with *on must be true or false*).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.keeper --ez on true
```

#### `plus.guide.keeperRemember`

Keep sharing exactly as it is now (after you changed it on purpose).

No arguments. **Returns:** as `plus.guide.keeper`. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.keeperRemember
```

#### `plus.guide.keeperCheck`

Check now and put back what is missing. Error *The sharing keeper is off* when it is off.

No arguments. **Returns:** as `plus.guide.keeper`, and `restored` (text list), `count`. **Access:** delete/expose (putting sharing back lets personal apps see more of the work profile).

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.keeperCheck
```

## What Shelter itself does

#### `plus.guide.self` / `main.guide.self`

Shelter's permissions in that profile, the data it sent and received since the phone started (Android's own count for Shelter), and the history if it is being recorded.

No arguments.

**Returns:** `work` (boolean), `permissions` (text list), `granted` (booleans), `sent`, `received` (bytes; -1 if the phone does not count), `since` (time of the last start), `historyOn`, `historyFrom`, `historyTo`, `historySent`, `historyReceived` (one entry each per period in which Shelter's counters grew), `historyWhy` (text list: `update`, `filter`, both or empty).
The work side also returns `filterOn`, `filterRunning`, `filterForwarded`, `filterBlocked` (lookups since the filter started). The personal side also returns `lastUpdateCheck` (time), `autoUpdate`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.guide.self
```

#### `plus.guide.history` / `main.guide.history`

Record, every few hours, whether Shelter's data counters grew in that profile. Switching it off deletes the history.

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `on` | boolean | yes | Record or not. |

**Returns:** `on`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.history --ez on true
```

## The overnight test

The test sets a small timed check every `interval` minutes for `hours` hours and notes when each one really ran. Start it on both sides to compare work and personal apps. Checks that fell into a restart of the phone do not count, up to the first unlock after it (Shelter cannot run before that).

#### `plus.guide.killTestStart` / `main.guide.killTestStart`

| Argument | Type | Required | Meaning |
|---|---|---|---|
| `hours` | whole number | no | 1 to 12. Default 8. |
| `interval` | whole number | no | Minutes, 15 to 120. Default 30. |

**Returns:** `count` (checks), `until` (time of the last one).
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.killTestStart --ei hours 8 --ei interval 30
```

#### `plus.guide.killTestStop` / `main.guide.killTestStop`

Stop the test; the results so far stay.

No arguments. **Returns:** nothing extra. **Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command main.guide.killTestStop
```

#### `plus.guide.killTestResult` / `main.guide.killTestResult`

No arguments.

**Returns:** `started`; once started also `start` (time), `interval`, `count`, `planned` and `ran` (times; 0 = has not run), `exact` (Shelter may use exact alarms), `stopped` (time or 0), `running`, `due` (checks whose time has come), `ranCount`, `late` (more than 5 minutes late, or 20 without exact alarms), `missed` (never ran, 10 minutes after their time), `phoneOff` (due while the phone was off or not yet unlocked after a restart), `maxLateMinutes`, `averageLateMinutes`.
**Access:** normal.

```sh
adb shell am start -a net.typeblog.shelter.api.COMMAND -n net.typeblog.shelter/.ui.CommandActivity --es command plus.guide.killTestResult
```

## Events

Events from the work profile need the link (Settings, Copy work screenshots), like every work-profile event.

| Event | When | Extras |
|---|---|---|
| `guide_pack_applied` | A pack was set up | `pack`, `packages` |
| `guide_inspect` | An app was unfrozen for inspection | `package`, `minutes` |
| `guide_trip` | A trip started or ended (by hand or by country) | `pack`, `state` (`started` / `ended`), `packages` |
| `guide_sharing_restored` | The keeper put sharing settings back | `restored` (text list), `count` |
| `guide_killtest_done` | The last check of the personal side's overnight test ran | `missed`, `late` (personal side) |
